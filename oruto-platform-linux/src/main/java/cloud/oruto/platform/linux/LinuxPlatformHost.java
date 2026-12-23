package cloud.oruto.platform.linux;

import cloud.oruto.platform.linux.internal.*;
import cloud.oruto.platform.linux.internal.wayland.WaylandHost;
import cloud.oruto.platform.linux.internal.xcb.XcbHost;
import cloud.oruto.spi.clipboard.ClipboardCapability;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.surface.WindowSurface;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Platform-thread owner of one native Linux display connection.
@SuppressWarnings("exports")
@NotNullByDefault
public final class LinuxPlatformHost implements PlatformHost {
    /// Shared queue and file descriptor monitor.
    private final LinuxEventLoop loop;
    /// Selected native transport.
    private final LinuxDisplay display;
    /// Guards repeated closure.
    private boolean closed;

    /// Prefers Wayland, then X11.
    public LinuxPlatformHost() { this(LinuxDisplayBackend.AUTO); }

    /// Explicit protocols never fall back to a different window system.
    public LinuxPlatformHost(LinuxDisplayBackend backend) {
        Objects.requireNonNull(backend);
        if (!new LinuxPlatformHostProvider().isAvailable()) {
            throw new UnsupportedOperationException("Requires 64-bit Linux and WAYLAND_DISPLAY or DISPLAY");
        }
        loop = new LinuxEventLoop();
        try {
            display = connect(backend);
            loop.attach(display);
        } catch (RuntimeException | Error failure) {
            loop.close();
            throw failure;
        }
    }

    /// Preserves both startup failures when a dual session is unavailable.
    private LinuxDisplay connect(LinuxDisplayBackend backend) {
        if (backend == LinuxDisplayBackend.X11) return new XcbHost(loop);
        if (backend == LinuxDisplayBackend.WAYLAND) return new WaylandHost(loop);
        if (System.getenv().getOrDefault("WAYLAND_DISPLAY", "").isBlank()) return new XcbHost(loop);
        try {
            return new WaylandHost(loop);
        } catch (RuntimeException | LinkageError wayland) {
            if (System.getenv().getOrDefault("DISPLAY", "").isBlank()) throw wayland;
            try {
                return new XcbHost(loop);
            } catch (RuntimeException | LinkageError x11) {
                x11.addSuppressed(wayland);
                throw x11;
            }
        }
    }

    /// The connected protocol, never AUTO.
    public LinuxDisplayBackend activeBackend() {
        return display instanceof WaylandHost ? LinuxDisplayBackend.WAYLAND : LinuxDisplayBackend.X11;
    }

    /// Includes the selected window system.
    @Override public String name() { return display instanceof WaylandHost ? "linux-wayland" : "linux-x11"; }
    /// Monotonic clock.
    @Override public long nanoTime() { return System.nanoTime(); }
    /// Platform loop.
    @Override public HostEventLoop eventLoop() { return loop; }
    /// Creates a hidden window on the platform thread.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        loop.check();
        if (closed) throw new IllegalStateException("Display closed");
        return display.createWindow(descriptor);
    }

    /// Replaces the observer for failures caught at the callback boundary.
    public void setUncaughtUpcallHandler(@Nullable Consumer<Throwable> handler) {
        loop.check();
        loop.handler(handler);
    }

    /// Exposes clipboard transfer independently of the selected protocol.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == ClipboardCapability.class ? type.cast(display) : null;
    }

    /// Disconnects the display and releases the poll descriptor.
    @Override public void close() {
        loop.check();
        if (closed) return;
        closed = true;
        try { display.close(); } finally { loop.close(); }
    }
}
