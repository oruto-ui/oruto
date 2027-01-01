package org.glavo.oruto.platform.android.internal;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.android.AndroidActivityState;
import org.glavo.oruto.platform.android.AndroidAppEntryPoint;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.platform.android.AndroidPlatformHost;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages active [AndroidPlatformHost] sessions across Android Activity destroy/recreate cycles
/// inside a single reused GraalVM Isolate process.
@NotNullByDefault
public final class AndroidNativeSessionManager {
    /// IME event code matching `ORUTO_ANDROID_IME_COMMIT_TEXT`.
    public static final int IME_COMMIT_TEXT = 1;
    /// IME event code matching `ORUTO_ANDROID_IME_SET_COMPOSING_TEXT`.
    public static final int IME_SET_COMPOSING_TEXT = 2;
    /// IME event code matching `ORUTO_ANDROID_IME_DELETE_SURROUNDING`.
    public static final int IME_DELETE_SURROUNDING = 3;
    /// IME event code matching `ORUTO_ANDROID_IME_FINISH_COMPOSING`.
    public static final int IME_FINISH_COMPOSING = 4;

    /// Bounded wait when joining a terminating `Oruto-Android-UI` thread during Activity destruction.
    private static final long DESTROY_JOIN_TIMEOUT_MILLIS = 3_000L;
    /// Monotonic session handle allocator.
    private static final AtomicLong NEXT_HANDLE = new AtomicLong(1L);
    /// Active sessions indexed by opaque native handle.
    private static final ConcurrentHashMap<Long, ActiveSession> SESSIONS = new ConcurrentHashMap<>();

    /// Live host, bridge, and dedicated UI thread tuple.
    @NotNullByDefault
    private record ActiveSession(AndroidPlatformHost host, AndroidHostBridge bridge,
                                 @Nullable NativeBridgeCallbacks callbacks, Thread uiThread) {}

    /// Static session registry only.
    private AndroidNativeSessionManager() {}

    /// Starts a new session using [ServiceLoader] discovery for [AndroidAppEntryPoint].
    public static long start(AndroidHostBridge bridge, String[] args) {
        var entry = ServiceLoader.load(AndroidAppEntryPoint.class)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No AndroidAppEntryPoint registered via ServiceLoader"));
        return start(bridge, args, entry);
    }

    /// Starts a new session invoking [entryPoint] on a dedicated `Oruto-Android-UI` thread.
    public static long start(AndroidHostBridge bridge, String[] args, AndroidAppEntryPoint entryPoint) {
        Objects.requireNonNull(bridge);
        Objects.requireNonNull(args);
        Objects.requireNonNull(entryPoint);
        String[] frozenArgs = args.clone();
        AndroidPlatformHost.attachBridge(bridge);
        var host = new AndroidPlatformHost(bridge);
        @Nullable var callbacks = bridge instanceof NativeBridgeCallbacks nativeBridge ? nativeBridge : null;
        long handle = NEXT_HANDLE.getAndIncrement();
        var uiThread = host.startUIThread(() -> {
            try {
                entryPoint.launch(host, List.of(frozenArgs).toArray(String[]::new));
            } catch (Throwable failure) {
                AndroidNDK.logWrite(AndroidNDK.ANDROID_LOG_ERROR, "OrutoAndroid",
                        "AndroidAppEntryPoint failed: " + failure);
            } finally {
                host.close();
            }
        });
        SESSIONS.put(handle, new ActiveSession(host, bridge, callbacks, uiThread));
        return handle;
    }

    /// Returns the number of live sessions (useful for lifecycle leak assertions).
    public static int activeSessionCount() {
        return SESSIONS.size();
    }

    /// Forwards `surfaceCreated` to the session identified by [handle].
    public static void surfaceCreated(long handle, long windowPtr, int width, int height, float scale,
                                      float insetLeft, float insetTop, float insetRight, float insetBottom) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        if (session.callbacks != null) session.callbacks.updateDisplayScale(scale);
        session.host.onSurfaceCreated(windowPtr, width, height, scale,
                new Rect(insetLeft, insetTop, insetRight, insetBottom));
    }

    /// Forwards `surfaceChanged` to the session identified by [handle].
    public static void surfaceChanged(long handle, int width, int height, float scale,
                                      float insetLeft, float insetTop, float insetRight, float insetBottom) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        if (session.callbacks != null) session.callbacks.updateDisplayScale(scale);
        session.host.onSurfaceChanged(width, height, scale,
                new Rect(insetLeft, insetTop, insetRight, insetBottom));
    }

    /// Synchronously executes `surfaceDestroyed` barrier for [handle].
    public static void surfaceDestroyed(long handle) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onSurfaceDestroyed();
    }

    /// Forwards updated safe area insets for [handle].
    public static void safeInsetsChanged(long handle, float insetLeft, float insetTop,
                                         float insetRight, float insetBottom) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onSafeInsetsChanged(new Rect(insetLeft, insetTop, insetRight, insetBottom));
    }

    /// Forwards an Activity lifecycle integer code for [handle].
    public static void lifecycle(long handle, int stateCode) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        var states = AndroidActivityState.values();
        if (stateCode < 0 || stateCode >= states.length) return;
        session.host.onActivityLifecycle(states[stateCode]);
    }

    /// Copies an `OrutoAndroidMotionBatch` struct at [batchPtr] into Java arrays and forwards it to [handle].
    @SuppressWarnings("restricted")
    public static void motionBatch(long handle, long batchPtr) {
        if (batchPtr == 0L) return;
        var batch = java.lang.foreign.MemorySegment.ofAddress(batchPtr)
                .reinterpret(NativeBridgeCallbacks.ORUTO_ANDROID_MOTION_BATCH_LAYOUT.byteSize());
        int actionMasked = batch.get(java.lang.foreign.ValueLayout.JAVA_INT,
                NativeBridgeCallbacks.OFFSET_MOTION_ACTION_MASKED);
        int actionIndex = batch.get(java.lang.foreign.ValueLayout.JAVA_INT, 4L);
        int pointerCount = batch.get(java.lang.foreign.ValueLayout.JAVA_INT, 8L);
        int buttonState = batch.get(java.lang.foreign.ValueLayout.JAVA_INT, 12L);
        int metaState = batch.get(java.lang.foreign.ValueLayout.JAVA_INT, 16L);
        float scrollX = batch.get(java.lang.foreign.ValueLayout.JAVA_FLOAT, 20L);
        float scrollY = batch.get(java.lang.foreign.ValueLayout.JAVA_FLOAT, 24L);
        long eventTimeNanos = batch.get(java.lang.foreign.ValueLayout.JAVA_LONG,
                NativeBridgeCallbacks.OFFSET_MOTION_EVENT_TIME_NANOS);
        if (pointerCount < 0) return;

        int[] ids = copyInts(batch.get(java.lang.foreign.ValueLayout.ADDRESS,
                NativeBridgeCallbacks.OFFSET_MOTION_POINTER_IDS), pointerCount);
        int[] tools = copyInts(batch.get(java.lang.foreign.ValueLayout.ADDRESS,
                NativeBridgeCallbacks.OFFSET_MOTION_TOOL_TYPES), pointerCount);
        float[] xs = copyFloats(batch.get(java.lang.foreign.ValueLayout.ADDRESS,
                NativeBridgeCallbacks.OFFSET_MOTION_XS), pointerCount);
        float[] ys = copyFloats(batch.get(java.lang.foreign.ValueLayout.ADDRESS,
                NativeBridgeCallbacks.OFFSET_MOTION_YS), pointerCount);
        float[] pressures = copyFloats(batch.get(java.lang.foreign.ValueLayout.ADDRESS,
                NativeBridgeCallbacks.OFFSET_MOTION_PRESSURES), pointerCount);

        motionEvent(handle, actionMasked, actionIndex, pointerCount,
                ids, tools, xs, ys, pressures, scrollX, scrollY, buttonState, metaState, eventTimeNanos);
    }

    /// Copies a nullable native `int32_t*` array into a heap `int[]`.
    @SuppressWarnings("restricted")
    private static int[] copyInts(java.lang.foreign.MemorySegment ptr, int count) {
        if (count <= 0 || ptr.address() == 0L) return new int[0];
        var view = ptr.reinterpret(Math.multiplyExact((long) count, 4L));
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            out[i] = view.getAtIndex(java.lang.foreign.ValueLayout.JAVA_INT, i);
        }
        return out;
    }

    /// Copies a nullable native `float*` array into a heap `float[]`.
    @SuppressWarnings("restricted")
    private static float[] copyFloats(java.lang.foreign.MemorySegment ptr, int count) {
        if (count <= 0 || ptr.address() == 0L) return new float[0];
        var view = ptr.reinterpret(Math.multiplyExact((long) count, 4L));
        float[] out = new float[count];
        for (int i = 0; i < count; i++) {
            out[i] = view.getAtIndex(java.lang.foreign.ValueLayout.JAVA_FLOAT, i);
        }
        return out;
    }

    /// Forwards a motion batch for [handle].
    public static void motionEvent(long handle, int actionMasked, int actionIndex, int pointerCount,
                                   int[] pointerIds, int[] toolTypes, float[] xs, float[] ys, float[] pressures,
                                   float scrollX, float scrollY, int buttonState, int metaState, long eventTimeNanos) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onMotionEvent(actionMasked, actionIndex, pointerCount,
                pointerIds, toolTypes, xs, ys, pressures,
                scrollX, scrollY, buttonState, metaState, eventTimeNanos);
    }

    /// Forwards a key event for [handle].
    public static void keyEvent(long handle, int action, int keyCode, int unicodeChar,
                                int metaState, int repeatCount, long eventTimeNanos) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onKeyEvent(action, keyCode, unicodeChar, metaState, repeatCount, eventTimeNanos);
    }

    /// Registers a connected gamepad for [handle].
    public static void gamepadConnected(long handle, long controllerId, String name,
                                        int vendorId, int productId, boolean hasRumble) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onGamepadConnected(controllerId, name, vendorId, productId, hasRumble);
    }

    /// Removes a disconnected gamepad for [handle].
    public static void gamepadDisconnected(long handle, long controllerId) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onGamepadDisconnected(controllerId);
    }

    /// Forwards a gamepad button transition for [handle].
    public static void gamepadButton(long handle, long controllerId, int action, int keyCode, long eventTimeNanos) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onGamepadButtonEvent(controllerId, action, keyCode, eventTimeNanos);
    }

    /// Forwards a gamepad motion batch for [handle].
    public static void gamepadMotion(long handle, long controllerId, int[] axes, float[] values, long eventTimeNanos) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        session.host.onGamepadMotionEvent(controllerId, axes, values, eventTimeNanos);
    }

    /// Forwards an IME event code for [handle].
    public static void imeEvent(long handle, int kind, String text, int argA, int argB) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        switch (kind) {
            case IME_COMMIT_TEXT -> session.host.onIMECommitText(text);
            case IME_SET_COMPOSING_TEXT -> session.host.onIMESetComposingText(text, argA);
            case IME_DELETE_SURROUNDING -> session.host.onIMEDeleteSurrounding(argA, argB);
            case IME_FINISH_COMPOSING -> session.host.onIMEFinishComposing();
            default -> {}
        }
    }

    /// Forwards updated appearance preferences for [handle] without an accent override.
    public static void appearance(long handle, int colorSchemeCode, boolean highContrast, boolean reducedMotion) {
        appearance(handle, colorSchemeCode, highContrast, reducedMotion, 0);
    }

    /// Forwards updated appearance preferences including optional dynamic accent ARGB (`0` = none) for [handle].
    public static void appearance(long handle, int colorSchemeCode, boolean highContrast,
                                  boolean reducedMotion, int accentArgb) {
        appearance(handle, colorSchemeCode, highContrast, reducedMotion, accentArgb, 1.0f);
    }

    /// Forwards updated appearance preferences including optional dynamic accent ARGB (`0` = none) and font scale.
    public static void appearance(long handle, int colorSchemeCode, boolean highContrast,
                                  boolean reducedMotion, int accentArgb, float fontScale) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null) return;
        @Nullable var accent = accentArgb != 0
                ? org.glavo.oruto.base.color.Color.argb8(0xFF000000 | accentArgb) : null;
        var next = new SystemAppearance(colorSchemeCode == 1 ? ColorScheme.DARK : ColorScheme.LIGHT,
                highContrast, reducedMotion, accent, SystemAppearance.clampTextScale(fontScale), true, false);
        if (session.callbacks != null) session.callbacks.updateAppearance(next);
        session.host.onAppearanceChanged(next);
    }

    /// Synchronously routes system Back navigation for [handle].
    public static boolean backPressed(long handle) {
        @Nullable var session = SESSIONS.get(handle);
        return session != null && session.host.onBackPressed();
    }

    /// Delivers an asynchronous clipboard read reply to [handle].
    public static void clipboardReply(long handle, long requestId, @Nullable String textOrNull) {
        @Nullable var session = SESSIONS.get(handle);
        if (session != null && session.callbacks != null) {
            session.callbacks.completeClipboardRead(requestId, textOrNull);
        }
    }

    /// Delivers an asynchronous file dialog reply to [handle].
    public static void fileDialogReply(long handle, long requestId, String[] paths) {
        @Nullable var session = SESSIONS.get(handle);
        if (session == null || session.callbacks == null) return;
        var list = new ArrayList<Path>(paths.length);
        for (String path : paths) {
            if (path != null && !path.isEmpty()) list.add(Path.of(path));
        }
        session.callbacks.completeFileDialog(requestId, List.copyOf(list));
    }

    /// Delivers an asynchronous URI launch reply to [handle].
    public static void openURIReply(long handle, long requestId, boolean opened) {
        @Nullable var session = SESSIONS.get(handle);
        if (session != null && session.callbacks != null) {
            session.callbacks.completeOpenURI(requestId, opened);
        }
    }

    /// Destroys the session identified by [handle], tearing down its surface, event loop, and UI thread cleanly.
    public static void destroy(long handle) {
        @Nullable var session = SESSIONS.remove(handle);
        if (session == null) return;
        try {
            session.host.onSurfaceDestroyed();
        } finally {
            session.host.close();
            AndroidPlatformHost.detachBridge(session.bridge);
            if (session.callbacks != null) session.callbacks.close();
            if (session.uiThread != Thread.currentThread()) {
                boolean interrupted = false;
                try {
                    session.uiThread.join(DESTROY_JOIN_TIMEOUT_MILLIS);
                } catch (InterruptedException ignored) {
                    interrupted = true;
                } finally {
                    if (interrupted) Thread.currentThread().interrupt();
                }
            }
        }
    }

    /// Splits a newline-delimited argument payload passed across the C ABI into an array.
    public static String[] parseAppArgs(@Nullable String rawArgs) {
        if (rawArgs == null || rawArgs.isBlank()) return new String[0];
        var list = new ArrayList<String>();
        for (String line : rawArgs.split("\n")) {
            String trimmed = line.strip();
            if (!trimmed.isEmpty()) list.add(trimmed);
        }
        return list.toArray(String[]::new);
    }
}
