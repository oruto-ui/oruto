package cloud.oruto.platform.win32;

import cloud.oruto.platform.win32.internal.Win32EventLoop;
import cloud.oruto.platform.win32.internal.Win32SystemFonts;
import cloud.oruto.spi.clipboard.ClipboardCapability;
import cloud.oruto.spi.font.SystemFontProvider;
import cloud.oruto.spi.host.SystemAppearanceCapability;
import cloud.oruto.spi.dialog.FileDialogCapability;
import cloud.oruto.spi.host.HostEventLoop;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.surface.WindowSurface;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Owns a Win64 message pump and its windows on the creating platform thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Win32PlatformHost implements PlatformHost {
    /// Stateless shell adapter.
    private final cloud.oruto.platform.win32.internal.Win32DesktopLaunch desktop =
            new cloud.oruto.platform.win32.internal.Win32DesktopLaunch();

    /// Owns the native class, callback and message-only window.
    private final Win32EventLoop loop;

    /// Font discovery incurs no cost until requested.
    private @Nullable SystemFontProvider fonts;

    /// Requires a 64-bit Windows platform thread and native access for this module.
    public Win32PlatformHost() {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            throw new UnsupportedOperationException("The Win32 backend requires Windows");
        }
        if (Thread.currentThread().isVirtual()) {
            throw new IllegalStateException("A native message pump requires a platform thread");
        }
        loop = new Win32EventLoop();
    }

    /// Installs the observer for exceptions caught at the native callback boundary.
    public void setUncaughtUpcallHandler(Consumer<Throwable> handler) {
        loop.setUncaughtUpcallHandler(handler);
    }

    /// Returns optional desktop services on the platform thread.
    @Override
    public <C> @Nullable C queryCapability(Class<C> capabilityType) {
        if (capabilityType == SystemFontProvider.class) {
            if (fonts == null) fonts = Win32SystemFonts.discover();
            return capabilityType.cast(fonts);
        }
        if (capabilityType == cloud.oruto.spi.tray.TrayCapability.class) return capabilityType.cast(loop.tray());
        if (capabilityType == cloud.oruto.spi.shortcut.GlobalShortcutCapability.class) return capabilityType.cast(loop.shortcuts());
        if (capabilityType == cloud.oruto.spi.host.DisplayTopologyCapability.class) return capabilityType.cast(loop.displays());
        if (capabilityType == cloud.oruto.spi.capture.ScreenCaptureCapability.class) return capabilityType.cast(loop.capture());
        if (capabilityType == cloud.oruto.spi.host.DesktopLaunchCapability.class) return capabilityType.cast(desktop);
        if (capabilityType == cloud.oruto.spi.controller.ControllerCapability.class) return capabilityType.cast(loop.controllers());
        if (capabilityType == cloud.oruto.spi.host.SystemPowerCapability.class) return capabilityType.cast(loop.power());
        if (capabilityType == SystemAppearanceCapability.class) return capabilityType.cast(loop.appearance());
        if (capabilityType == FileDialogCapability.class) return capabilityType.cast(loop.dialogs());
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
        return "Win32";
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

    /// Retires owned windows before releasing the native callback.
    @Override
    public void close() {
        loop.close();
    }
}
