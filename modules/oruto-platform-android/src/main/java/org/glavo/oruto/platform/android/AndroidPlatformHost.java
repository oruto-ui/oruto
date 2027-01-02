package org.glavo.oruto.platform.android;

import java.net.URI;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.android.internal.AndroidAccessibility;
import org.glavo.oruto.platform.android.internal.AndroidAppearance;
import org.glavo.oruto.platform.android.internal.AndroidClipboard;
import org.glavo.oruto.platform.android.internal.AndroidControllers;
import org.glavo.oruto.platform.android.internal.AndroidDesktopLaunch;
import org.glavo.oruto.platform.android.internal.AndroidDisplays;
import org.glavo.oruto.platform.android.internal.AndroidEventLoop;
import org.glavo.oruto.platform.android.internal.AndroidFileDialog;
import org.glavo.oruto.platform.android.internal.AndroidStorage;
import org.glavo.oruto.platform.android.internal.AndroidHostTesting;
import org.glavo.oruto.platform.android.internal.AndroidIME;
import org.glavo.oruto.platform.android.internal.AndroidInteractionHints;
import org.glavo.oruto.platform.android.internal.AndroidNativeOps;
import org.glavo.oruto.platform.android.internal.AndroidSystemBack;
import org.glavo.oruto.platform.android.internal.AndroidSystemFontProvider;
import org.glavo.oruto.platform.android.internal.AndroidWindowSurface;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.AppActivationQueue;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.InputPaneCapability;
import org.glavo.oruto.spi.surface.InputPaneGeometry;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.SystemBarsCapability;
import org.glavo.oruto.spi.surface.SystemBarsConfig;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Native Android (API 26+) platform host driving Oruto on a dedicated `ALooper` UI thread.
@NotNullByDefault
public final class AndroidPlatformHost implements PlatformHost {
    /// Timeout protecting synchronous `onSurfaceDestroyed` teardown barriers.
    private static final long SURFACE_DESTROY_TIMEOUT_MILLIS = 5_000L;
    /// Timeout protecting synchronous `onBackPressed` queries from Android's Main thread.
    private static final long BACK_PRESS_TIMEOUT_MILLIS = 250L;
    /// Globally attached Activity bridge used by [AndroidPlatformHostProvider].
    private static final AtomicReference<@Nullable AndroidHostBridge> ATTACHED_BRIDGE = new AtomicReference<>();

    /// Outgoing asynchronous bridge to the Android Activity/JNI shell.
    private final AndroidHostBridge bridge;
    /// Native NDK operations (or fake implementation injected in desktop tests).
    private final AndroidNativeOps ops;
    /// Event loop running on the dedicated `Oruto-Android-UI` thread.
    private final AndroidEventLoop loop;
    /// Live clipboard adapter.
    private final AndroidClipboard clipboard;
    /// SAF file dialog adapter.
    private final AndroidFileDialog fileDialog;
    /// SAF handle-based storage adapter.
    private final AndroidStorage storage;
    /// External URI launcher adapter.
    private final AndroidDesktopLaunch desktopLaunch;
    /// Live appearance preference adapter.
    private final AndroidAppearance appearance;
    /// Live interaction hints adapter.
    private final AndroidInteractionHints interactionHints;
    /// System Back gesture/key adapter.
    private final AndroidSystemBack systemBack;
    /// Display topology derived from primary surface metrics.
    private final AndroidDisplays displays;
    /// Android gamepad controller hub.
    private final AndroidControllers controllers;
    /// Surface-scoped accessibility adapter.
    private final AndroidAccessibility accessibility;
    /// Surface-scoped IME adapter.
    private final AndroidIME ime;
    /// Cold-start buffered activation and deep-link queue.
    private final AppActivationQueue activation = new AppActivationQueue();
    /// Last reported foreground/background state for activation deduplication.
    private @Nullable Boolean lastForeground;
    /// Latest software-keyboard geometry derived from `WindowInsetsCompat.Type.ime()`.
    private volatile InputPaneGeometry inputPaneGeometry = InputPaneGeometry.CLOSED;
    /// Active input-pane observer registered on the platform thread.
    private @Nullable Consumer<InputPaneGeometry> inputPaneListener;
    /// Input-pane capability forwarding geometry changes and soft-keyboard show/hide requests to the bridge.
    private final InputPaneCapability inputPane = new InputPaneCapability() {
        @Override public InputPaneGeometry geometry() { return inputPaneGeometry; }
        @Override public void setListener(@Nullable Consumer<InputPaneGeometry> listener) {
            inputPaneListener = listener;
        }
        @Override public boolean requestHide() {
            bridge.hideSoftKeyboard();
            return true;
        }
    };
    /// Latest applied system-bars configuration.
    private volatile SystemBarsConfig systemBarsConfig;
    /// System-bars capability delegating to [AndroidHostBridge].
    private final SystemBarsCapability systemBars = new SystemBarsCapability() {
        @Override public void apply(SystemBarsConfig config) {
            Objects.requireNonNull(config, "config");
            systemBarsConfig = config;
            bridge.applySystemBars(config);
        }
        @Override public SystemBarsConfig current() {
            return systemBarsConfig;
        }
    };
    /// Optional lazily loaded system font provider.
    private @Nullable SystemFontProvider fonts;
    /// Primary Activity window surface (Android hosts one primary window per Activity).
    private volatile @Nullable AndroidWindowSurface window;
    /// Guards [window] creation and host closure.
    private final Object lifecycleLock = new Object();
    /// Whether [close()] has started.
    private boolean closed;

    /// Attaches the active Android bridge for [AndroidPlatformHostProvider] discovery.
    public static void attachBridge(AndroidHostBridge bridge) {
        ATTACHED_BRIDGE.set(Objects.requireNonNull(bridge));
    }

    /// Detaches [bridge] if it is currently registered.
    public static void detachBridge(AndroidHostBridge bridge) {
        ATTACHED_BRIDGE.compareAndSet(Objects.requireNonNull(bridge), null);
    }

    /// Clears any currently attached Android bridge.
    public static void detachBridge() {
        ATTACHED_BRIDGE.set(null);
    }

    /// Returns whether an Android host bridge is currently attached.
    public static boolean hasAttachedBridge() {
        return ATTACHED_BRIDGE.get() != null;
    }

    /// Returns the currently attached bridge, or null if absent.
    static @Nullable AndroidHostBridge attachedBridge() {
        return ATTACHED_BRIDGE.get();
    }

    /// Creates a new Android host bound to [bridge].
    public AndroidPlatformHost(AndroidHostBridge bridge) {
        this.bridge = Objects.requireNonNull(bridge);
        @Nullable var testOps = AndroidHostTesting.currentNativeOps();
        this.ops = testOps != null ? testOps : AndroidNativeOps.ndk();
        this.fonts = AndroidHostTesting.currentFontProvider();
        this.loop = new AndroidEventLoop(ops);
        this.clipboard = new AndroidClipboard(bridge);
        this.fileDialog = new AndroidFileDialog(bridge);
        this.storage = new AndroidStorage(bridge);
        this.desktopLaunch = new AndroidDesktopLaunch(bridge);
        this.appearance = new AndroidAppearance(bridge.currentAppearance());
        this.interactionHints = new AndroidInteractionHints(bridge.currentInteractionHints());
        this.systemBarsConfig = bridge.currentSystemBars();
        this.systemBack = new AndroidSystemBack();
        float scale = bridge.currentDisplayScale();
        float safeScale = Float.isFinite(scale) && scale > 0f ? scale : 1f;
        this.displays = new AndroidDisplays(bridge, new SurfaceMetrics(
                new Size(1f, 1f), new IntSize(1, 1), safeScale, Rect.EMPTY));
        this.controllers = new AndroidControllers(bridge);
        this.accessibility = new AndroidAccessibility(bridge);
        this.ime = new AndroidIME(bridge, event -> {
            @Nullable var activeWindow = window;
            if (activeWindow != null) activeWindow.dispatchRawKeyEvent(event);
        });
        this.loop.setPaintHooks(this::dispatchPaint, this::nextPaintDelayMillis);
    }

    /// Spawns the dedicated `Oruto-Android-UI` platform thread, binds `ALooper`, and invokes [entry].
    public Thread startUIThread(Runnable entry) {
        Objects.requireNonNull(entry);
        var thread = Thread.ofPlatform().name("Oruto-Android-UI").unstarted(() -> {
            loop.bindPlatformThread();
            entry.run();
        });
        thread.start();
        return thread;
    }

    /// Installs a handler invoked for throwables caught at the native `AChoreographer` boundary.
    public void setUncaughtUpcallHandler(Consumer<Throwable> handler) {
        loop.setUncaughtUpcallHandler(handler);
    }

    /// Stable backend identifier.
    @Override
    public String name() {
        return "android";
    }

    /// Shared Android `ALooper` + `AChoreographer` event loop.
    @Override
    public HostEventLoop eventLoop() {
        return loop;
    }

    /// Creates the single primary window surface associated with this host Activity.
    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        Objects.requireNonNull(descriptor);
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("Android platform host is closed");
            if (window != null) throw new IllegalStateException("Android supports one primary window per host");
            var created = new AndroidWindowSurface(ops, loop, bridge, displays, ime, accessibility, inputPane, systemBars, descriptor);
            window = created;
            return created;
        }
    }

    /// Monotonic clock in nanoseconds.
    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    /// Immutable Android platform behavior capability.
    private static final org.glavo.oruto.spi.host.PlatformBehaviorCapability BEHAVIOR =
            new org.glavo.oruto.spi.host.PlatformBehaviorCapability() {
                @Override public org.glavo.oruto.spi.host.PlatformBehavior currentBehavior() {
                    return org.glavo.oruto.spi.host.PlatformBehavior.ANDROID;
                }
                @Override public void setListener(@Nullable Consumer<org.glavo.oruto.spi.host.PlatformBehavior> listener) {}
            };

    /// Queries host-scoped capabilities backed by [AndroidHostBridge] and Android system fonts.
    @Override
    public <C> @Nullable C queryCapability(Class<C> capabilityType) {
        if (capabilityType == org.glavo.oruto.spi.host.PlatformBehaviorCapability.class) return capabilityType.cast(BEHAVIOR);
        if (capabilityType == SystemFontProvider.class) {
            if (fonts == null) fonts = AndroidSystemFontProvider.systemDefault();
            return capabilityType.cast(fonts);
        }
        if (capabilityType == ClipboardCapability.class) return capabilityType.cast(clipboard);
        if (capabilityType == FileDialogCapability.class) return capabilityType.cast(fileDialog);
        if (capabilityType == org.glavo.oruto.spi.storage.StorageCapability.class) return capabilityType.cast(storage);
        if (capabilityType == DesktopLaunchCapability.class) return capabilityType.cast(desktopLaunch);
        if (capabilityType == SystemAppearanceCapability.class) return capabilityType.cast(appearance);
        if (capabilityType == InteractionHintsCapability.class) return capabilityType.cast(interactionHints);
        if (capabilityType == SystemBackCapability.class) return capabilityType.cast(systemBack);
        if (capabilityType == AppActivationCapability.class) return capabilityType.cast(activation);
        if (capabilityType == InputPaneCapability.class) return capabilityType.cast(inputPane);
        if (capabilityType == SystemBarsCapability.class) return capabilityType.cast(systemBars);
        if (capabilityType == DisplayTopologyCapability.class) return capabilityType.cast(displays);
        if (capabilityType == ControllerCapability.class) return capabilityType.cast(controllers);
        return null;
    }

    /// Pre-acquires the `ANativeWindow*` synchronously before posting creation onto the UI thread so JNI
    /// can safely release its temporary local reference immediately after returning.
    public void onSurfaceCreated(long nativeWindowPtr, int physicalWidth, int physicalHeight,
                                 float scaleFactor, Rect safeInsets) {
        Objects.requireNonNull(safeInsets);
        if (nativeWindowPtr == 0) throw new IllegalArgumentException("Null ANativeWindow pointer");
        synchronized (lifecycleLock) {
            if (closed) return;
        }
        ops.nativeWindowAcquire(nativeWindowPtr);
        runOrPost(() -> {
            @Nullable var active = window;
            if (active != null) {
                active.surfaceCreatedPreAcquired(nativeWindowPtr, physicalWidth, physicalHeight, scaleFactor, safeInsets);
            } else {
                ops.nativeWindowRelease(nativeWindowPtr);
            }
        });
    }

    /// Notifies the host that the active surface changed dimensions, density scale, or safe area insets.
    public void onSurfaceChanged(int physicalWidth, int physicalHeight, float scaleFactor, Rect safeInsets) {
        Objects.requireNonNull(safeInsets);
        runOrPost(() -> {
            @Nullable var active = window;
            if (active != null) {
                active.surfaceChanged(physicalWidth, physicalHeight, scaleFactor, safeInsets);
            }
        });
    }

    /// Synchronously hibernates rendering and releases the `ANativeWindow*` before returning to Android's Main thread.
    public void onSurfaceDestroyed() {
        boolean ran = loop.runOnPlatformThreadSync(() -> {
            @Nullable var active = window;
            if (active != null) active.surfaceDestroyed();
        }, SURFACE_DESTROY_TIMEOUT_MILLIS);
        if (!ran) {
            @Nullable var active = window;
            if (active != null && !loop.isRunning()) {
                active.surfaceDestroyed();
            }
        }
    }

    /// Updates safe area insets (status bar, cutout, gesture bar, or IME occlusion).
    public void onSafeInsetsChanged(Rect safeInsets) {
        Objects.requireNonNull(safeInsets);
        runOrPost(() -> {
            @Nullable var active = window;
            if (active != null) active.safeInsetsChanged(safeInsets);
        });
    }

    /// Forwards an Android Activity lifecycle transition onto the platform thread.
    public void onActivityLifecycle(AndroidActivityState state) {
        Objects.requireNonNull(state);
        runOrPost(() -> {
            @Nullable var active = window;
            if (active != null) active.activityLifecycle(state);
            if (state == AndroidActivityState.RESUMED) {
                if (!Boolean.TRUE.equals(lastForeground)) {
                    lastForeground = Boolean.TRUE;
                    activation.emit(new AppActivationEvent.Foreground());
                }
            } else if (state == AndroidActivityState.PAUSED || state == AndroidActivityState.STOPPED) {
                if (!Boolean.FALSE.equals(lastForeground)) {
                    lastForeground = Boolean.FALSE;
                    activation.emit(new AppActivationEvent.Background());
                }
            }
        });
    }

    /// Forwards a deep-link or custom-scheme Android `Intent` URI into {@link AppActivationCapability}.
    /// Events delivered before a listener is registered are buffered for cold-start drain.
    public void onIntentURI(URI uri) {
        Objects.requireNonNull(uri, "uri");
        activation.emit(new AppActivationEvent.OpenURI(uri));
    }

    /// Forwards updated software-keyboard geometry mapped from Android `WindowInsetsCompat.Type.ime()`.
    public void onInputPaneChanged(InputPaneGeometry geometry) {
        Objects.requireNonNull(geometry, "geometry");
        inputPaneGeometry = geometry;
        runOrPost(() -> {
            @Nullable var listener = inputPaneListener;
            if (listener != null) listener.accept(geometry);
        });
    }

    /// Applies system-bar styling through [AndroidHostBridge] and updates the cached configuration.
    public void applySystemBars(SystemBarsConfig config) {
        systemBars.apply(config);
    }

    /// Defensively copies and forwards an Android `MotionEvent` batch onto the platform thread.
    public void onMotionEvent(int actionMasked, int actionIndex, int pointerCount,
                              int[] pointerIds, int[] toolTypes, float[] xs, float[] ys, float[] pressures,
                              float scrollX, float scrollY, int buttonState, int metaState, long eventTimeNanos) {
        int[] idsCopy = pointerIds.clone();
        int[] toolsCopy = toolTypes.clone();
        float[] xsCopy = xs.clone();
        float[] ysCopy = ys.clone();
        float[] pressuresCopy = pressures.clone();
        runOrPost(() -> {
            @Nullable var active = window;
            if (active != null) {
                active.dispatchMotionEvent(actionMasked, actionIndex, pointerCount,
                        idsCopy, toolsCopy, xsCopy, ysCopy, pressuresCopy,
                        scrollX, scrollY, buttonState, metaState, eventTimeNanos);
            }
        });
    }

    /// Forwards an Android key event onto the platform thread.
    public void onKeyEvent(int action, int keyCode, int unicodeChar, int metaState,
                           int repeatCount, long eventTimeNanos) {
        runOrPost(() -> {
            @Nullable var active = window;
            if (active != null) {
                active.dispatchKeyEvent(action, keyCode, unicodeChar, metaState, repeatCount, eventTimeNanos);
            }
        });
    }

    /// Registers a newly connected Android gamepad.
    public void onGamepadConnected(long controllerId, String name, int vendorId, int productId, boolean hasRumble) {
        Objects.requireNonNull(name);
        runOrPost(() -> controllers.onConnected(controllerId, name, vendorId, productId, hasRumble));
    }

    /// Removes a disconnected Android gamepad.
    public void onGamepadDisconnected(long controllerId) {
        runOrPost(() -> controllers.onDisconnected(controllerId));
    }

    /// Forwards a gamepad button transition stamped in {@link #nanoTime()} domain.
    public void onGamepadButtonEvent(long controllerId, int action, int keyCode, long eventTimeNanos) {
        long now = nanoTime();
        runOrPost(() -> controllers.onButtonEvent(controllerId, action, keyCode, now));
    }

    /// Defensively copies and forwards a gamepad axis batch stamped in {@link #nanoTime()} domain.
    public void onGamepadMotionEvent(long controllerId, int[] axes, float[] values, long eventTimeNanos) {
        int[] axesCopy = axes.clone();
        float[] valuesCopy = values.clone();
        long now = nanoTime();
        runOrPost(() -> controllers.onMotionEvent(controllerId, axesCopy, valuesCopy, now));
    }

    /// Forwards committed IME text onto the platform thread.
    public void onIMECommitText(String text) {
        Objects.requireNonNull(text);
        long now = nanoTime();
        runOrPost(() -> ime.onCommitText(text, now));
    }

    /// Forwards composing IME text and cursor offset onto the platform thread.
    public void onIMESetComposingText(String text, int cursor) {
        Objects.requireNonNull(text);
        runOrPost(() -> ime.onSetComposingText(text, cursor));
    }

    /// Forwards an IME surrounding-text deletion request onto the platform thread.
    public void onIMEDeleteSurrounding(int before, int after) {
        runOrPost(() -> ime.onDeleteSurrounding(before, after));
    }

    /// Forwards completion of active IME composition onto the platform thread.
    public void onIMEFinishComposing() {
        runOrPost(ime::onFinishComposing);
    }

    /// Forwards updated system appearance preferences onto the platform thread.
    public void onAppearanceChanged(SystemAppearance next) {
        Objects.requireNonNull(next);
        runOrPost(() -> appearance.update(next));
    }

    /// Forwards updated Android interaction hints onto the platform thread.
    public void onInteractionHintsChanged(InteractionHints next) {
        Objects.requireNonNull(next);
        runOrPost(() -> interactionHints.update(next));
    }

    /// Forwards an Android clipboard change notification onto the platform thread.
    public void onClipboardChanged() {
        runOrPost(clipboard::notifyChanged);
    }

    /// Synchronously asks Oruto whether it consumed the committed Back gesture or key press.
    public boolean onBackPressed() {
        return loop.callOnPlatformThreadSync(systemBack::dispatch, BACK_PRESS_TIMEOUT_MILLIS, false);
    }

    /// Notifies the host that an Android accessibility client attached.
    public void onAccessibilityClientAttached() {
        runOrPost(accessibility::onClientAttached);
    }

    /// Notifies the host that all Android accessibility clients detached.
    public void onAccessibilityClientDetached() {
        runOrPost(accessibility::onClientDetached);
    }

    /// Stops the event loop and disposes the primary surface after native polling exits.
    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (closed) return;
            closed = true;
        }
        if (!loop.stop(this::dispose)) {
            dispose();
        }
    }

    /// Disposes owned surface and native looper resources outside active native calls.
    private void dispose() {
        @Nullable AndroidWindowSurface active;
        synchronized (lifecycleLock) {
            active = window;
            window = null;
        }
        if (active != null) active.close();
        activation.close();
        inputPaneListener = null;
        loop.close();
    }

    /// Executes immediately on the platform thread or posts asynchronously from any other thread.
    private void runOrPost(Runnable task) {
        if (loop.isPlatformThread()) task.run();
        else loop.post(task);
    }

    /// Dispatches due paints on the primary surface.
    private void dispatchPaint() {
        @Nullable var active = window;
        if (active != null) active.dispatchPaint();
    }

    /// Returns the next paint wait delay in milliseconds or `-1` when idle.
    private int nextPaintDelayMillis() {
        @Nullable var active = window;
        return active == null ? -1 : active.nextPaintDelayMillis();
    }
}
