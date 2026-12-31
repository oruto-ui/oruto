package org.glavo.oruto.platform.android.internal.bridge;

import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.platform.android.internal.AndroidNativeSessionManager;
import org.glavo.oruto.platform.android.internal.NativeBridgeCallbacks;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Narrow static entry-point bridge exposing only the lifecycle and input forwarders required by
/// `org.glavo.oruto.android.entry` without exporting internal NDK implementation classes.
@NotNullByDefault
public final class AndroidNativeEntryBridge {
    /// Static bridge facade only.
    private AndroidNativeEntryBridge() {}

    /// Reads an `OrutoAndroidCallbacks` struct at {@code callbacksPtr} and binds production FFM downcall handles.
    public static AndroidHostBridge fromNativeAddress(long callbacksPtr) {
        return NativeBridgeCallbacks.fromNativeAddress(callbacksPtr);
    }

    /// Splits a newline-delimited argument payload passed across the C ABI into an array.
    public static String[] parseAppArgs(@Nullable String rawArgs) {
        return AndroidNativeSessionManager.parseAppArgs(rawArgs);
    }

    /// Starts a new session using {@link java.util.ServiceLoader} discovery for {@code AndroidAppEntryPoint}.
    public static long start(AndroidHostBridge bridge, String[] args) {
        return AndroidNativeSessionManager.start(bridge, args);
    }

    /// Forwards `surfaceCreated` to the session identified by {@code handle}.
    public static void surfaceCreated(long handle, long windowPtr, int width, int height, float scale,
                                      float insetLeft, float insetTop, float insetRight, float insetBottom) {
        AndroidNativeSessionManager.surfaceCreated(handle, windowPtr, width, height, scale,
                insetLeft, insetTop, insetRight, insetBottom);
    }

    /// Forwards `surfaceChanged` to the session identified by {@code handle}.
    public static void surfaceChanged(long handle, int width, int height, float scale,
                                      float insetLeft, float insetTop, float insetRight, float insetBottom) {
        AndroidNativeSessionManager.surfaceChanged(handle, width, height, scale,
                insetLeft, insetTop, insetRight, insetBottom);
    }

    /// Synchronously executes `surfaceDestroyed` barrier for {@code handle}.
    public static void surfaceDestroyed(long handle) {
        AndroidNativeSessionManager.surfaceDestroyed(handle);
    }

    /// Forwards updated safe area insets for {@code handle}.
    public static void safeInsetsChanged(long handle, float insetLeft, float insetTop,
                                         float insetRight, float insetBottom) {
        AndroidNativeSessionManager.safeInsetsChanged(handle, insetLeft, insetTop, insetRight, insetBottom);
    }

    /// Forwards an Activity lifecycle integer code for {@code handle}.
    public static void lifecycle(long handle, int stateCode) {
        AndroidNativeSessionManager.lifecycle(handle, stateCode);
    }

    /// Copies an `OrutoAndroidMotionBatch` struct at {@code batchPtr} and forwards it to {@code handle}.
    public static void motionBatch(long handle, long batchPtr) {
        AndroidNativeSessionManager.motionBatch(handle, batchPtr);
    }

    /// Forwards a key event for {@code handle}.
    public static void keyEvent(long handle, int action, int keyCode, int unicodeChar,
                                int metaState, int repeatCount, long eventTimeNanos) {
        AndroidNativeSessionManager.keyEvent(handle, action, keyCode, unicodeChar,
                metaState, repeatCount, eventTimeNanos);
    }

    /// Registers a connected gamepad for {@code handle}.
    public static void gamepadConnected(long handle, long controllerId, String name,
                                        int vendorId, int productId, boolean hasRumble) {
        AndroidNativeSessionManager.gamepadConnected(handle, controllerId, name, vendorId, productId, hasRumble);
    }

    /// Removes a disconnected gamepad for {@code handle}.
    public static void gamepadDisconnected(long handle, long controllerId) {
        AndroidNativeSessionManager.gamepadDisconnected(handle, controllerId);
    }

    /// Forwards a gamepad button transition for {@code handle}.
    public static void gamepadButton(long handle, long controllerId, int action, int keyCode, long eventTimeNanos) {
        AndroidNativeSessionManager.gamepadButton(handle, controllerId, action, keyCode, eventTimeNanos);
    }

    /// Forwards a gamepad motion batch for {@code handle}.
    public static void gamepadMotion(long handle, long controllerId, int[] axes, float[] values, long eventTimeNanos) {
        AndroidNativeSessionManager.gamepadMotion(handle, controllerId, axes, values, eventTimeNanos);
    }

    /// Forwards an IME event code for {@code handle}.
    public static void imeEvent(long handle, int kind, String text, int argA, int argB) {
        AndroidNativeSessionManager.imeEvent(handle, kind, text, argA, argB);
    }

    /// Forwards updated appearance preferences including optional dynamic accent ARGB (`0` = none).
    public static void appearance(long handle, int colorSchemeCode, boolean highContrast,
                                  boolean reducedMotion, int accentArgb) {
        AndroidNativeSessionManager.appearance(handle, colorSchemeCode, highContrast, reducedMotion, accentArgb);
    }

    /// Synchronously routes system Back navigation for {@code handle}.
    public static boolean backPressed(long handle) {
        return AndroidNativeSessionManager.backPressed(handle);
    }

    /// Delivers an asynchronous clipboard read reply to {@code handle}.
    public static void clipboardReply(long handle, long requestId, @Nullable String textOrNull) {
        AndroidNativeSessionManager.clipboardReply(handle, requestId, textOrNull);
    }

    /// Delivers an asynchronous file dialog reply to {@code handle}.
    public static void fileDialogReply(long handle, long requestId, String[] paths) {
        AndroidNativeSessionManager.fileDialogReply(handle, requestId, paths);
    }

    /// Delivers an asynchronous URI launch reply to {@code handle}.
    public static void openURIReply(long handle, long requestId, boolean opened) {
        AndroidNativeSessionManager.openURIReply(handle, requestId, opened);
    }

    /// Destroys the session identified by {@code handle}.
    public static void destroy(long handle) {
        AndroidNativeSessionManager.destroy(handle);
    }
}
