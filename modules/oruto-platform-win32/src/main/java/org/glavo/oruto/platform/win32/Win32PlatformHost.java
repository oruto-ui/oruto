package org.glavo.oruto.platform.win32;

import org.glavo.oruto.spi.host.WakeLockCapability;
import org.glavo.oruto.spi.host.WakeLockTracker;
import org.glavo.oruto.platform.win32.internal.Win32WindowPolicy;
import org.glavo.oruto.platform.win32.internal.Win32EventLoop;
import org.glavo.oruto.platform.win32.internal.Win32SystemFonts;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.AppActivationQueue;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Owns a Win32 message pump and its windows on the creating platform thread.
@NotNullByDefault
public final class Win32PlatformHost implements PlatformHost {
    /// Stateless shell adapter.
    private final org.glavo.oruto.platform.win32.internal.Win32DesktopLaunch desktop =
            new org.glavo.oruto.platform.win32.internal.Win32DesktopLaunch();

    /// Owns the native class, callback and message-only window.
    private final Win32EventLoop loop;
    /// Cold-start buffered activation queue for foreground/background and single-instance URI handoff.
    private final AppActivationQueue activation = new AppActivationQueue();
    /// Last published foreground/background state for deduplication.
    private @Nullable Boolean lastForeground;

    /// Font discovery incurs no cost until requested.
    private @Nullable SystemFontProvider fonts;

    /// Requires a Windows platform thread and native access for this module.
    public Win32PlatformHost() {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            throw new UnsupportedOperationException("The Win32 backend requires Windows");
        }
        if (Thread.currentThread().isVirtual()) {
            throw new IllegalStateException("A native message pump requires a platform thread");
        }
        loop = new Win32EventLoop();
        wakeLocks = new WakeLockTracker(loop, Win32WindowPolicy::inhibit);
    }

    /// Installs the observer for exceptions caught at the native callback boundary.
    public void setUncaughtUpcallHandler(Consumer<Throwable> handler) {
        loop.setUncaughtUpcallHandler(handler);
    }

    /// Immutable Windows platform behavior capability.
    private static final org.glavo.oruto.spi.host.PlatformBehaviorCapability BEHAVIOR =
            new org.glavo.oruto.spi.host.PlatformBehaviorCapability() {
                @Override public org.glavo.oruto.spi.host.PlatformBehavior currentBehavior() {
                    return org.glavo.oruto.spi.host.PlatformBehavior.WINDOWS;
                }
                @Override public void setListener(@Nullable Consumer<org.glavo.oruto.spi.host.PlatformBehavior> listener) {}
            };

    /// Returns optional desktop services on the platform thread.
    @Override
    public <C> @Nullable C queryCapability(Class<C> capabilityType) {
        if (capabilityType == org.glavo.oruto.spi.host.PlatformBehaviorCapability.class) return capabilityType.cast(BEHAVIOR);
        if (capabilityType == WakeLockCapability.class) return capabilityType.cast(wakeLocks);
        if (capabilityType == AppActivationCapability.class) return capabilityType.cast(activation);
        if (capabilityType == SystemFontProvider.class) {
            if (fonts == null) fonts = Win32SystemFonts.discover();
            return capabilityType.cast(fonts);
        }
        if (capabilityType == org.glavo.oruto.spi.tray.TrayCapability.class) return capabilityType.cast(loop.tray());
        if (capabilityType == org.glavo.oruto.spi.shortcut.GlobalShortcutCapability.class) return capabilityType.cast(loop.shortcuts());
        if (capabilityType == org.glavo.oruto.spi.host.DisplayTopologyCapability.class) return capabilityType.cast(loop.displays());
        if (capabilityType == org.glavo.oruto.spi.capture.ScreenCaptureCapability.class) return capabilityType.cast(loop.capture());
        if (capabilityType == org.glavo.oruto.spi.host.DesktopLaunchCapability.class) return capabilityType.cast(desktop);
        if (capabilityType == org.glavo.oruto.spi.controller.ControllerCapability.class) return capabilityType.cast(loop.controllers());
        if (capabilityType == org.glavo.oruto.spi.host.SystemPowerCapability.class) return capabilityType.cast(loop.power());
        if (capabilityType == InteractionHintsCapability.class) return capabilityType.cast(loop.interactionHints());
        if (capabilityType == SystemAppearanceCapability.class) return capabilityType.cast(loop.appearance());
        if (capabilityType == FileDialogCapability.class) return capabilityType.cast(loop.dialogs());
        if (capabilityType == org.glavo.oruto.spi.storage.StorageCapability.class) return capabilityType.cast(loop.storage());
        return capabilityType == ClipboardCapability.class ? capabilityType.cast(loop.clipboard()) : null;
    }

    /// Sends a scalar input or accessibility message to a live application window.
    public long sendMessage(long hwnd, int message, long wParam, long lParam) {
        return loop.sendMessage(hwnd, message, wParam, lParam);
    }

    /// Posts an asynchronous message to a window owned by this host.
    public void postMessage(long hwnd, int message, long wParam, long lParam) {
        loop.postMessage(hwnd, message, wParam, lParam);
    }

    /// Returns the GraalVM foreign-call metadata required by this backend.
    public static String foreignMetadata() {
        return Win32EventLoop.foreignMetadata();
    }

    /// Stable backend name.
    @Override
    public String name() {
        return "win32";
    }

    /// The host's UI-thread dispatcher.
    @Override
    public HostEventLoop eventLoop() {
        return loop;
    }

    /// Creates an initially hidden but paintable window.
    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        return loop.createWindow(descriptor);
    }

    /// Host monotonic time.
    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    /// Emits a Win32 activation, deep-link, Open-With, or single-instance IPC relaunch event.
    /// Events emitted before a listener is attached are buffered for cold-start drain.
    public void emitActivation(AppActivationEvent event) {
        activation.emit(java.util.Objects.requireNonNull(event, "event"));
    }

    /// Reports a deduplicated application foreground/background transition (e.g., from `WM_ACTIVATEAPP`).
    public void notifyApplicationActive(boolean active) {
        if (Boolean.valueOf(active).equals(lastForeground)) return;
        lastForeground = active;
        activation.emit(active ? new AppActivationEvent.Foreground() : new AppActivationEvent.Background());
    }

    /// Retires owned windows before releasing the native callback.
    @Override
    public void close() {
        wakeLocks.releaseAll();
        activation.close();
        loop.close();
    }

    /// Thread-scoped execution requirements.
    private final WakeLockTracker wakeLocks;
}
