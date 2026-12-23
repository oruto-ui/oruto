package cloud.oruto.platform.linux.internal;

import cloud.oruto.spi.clipboard.ClipboardCapability;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;

/// One connection and its platform-thread dispatch protocol.
@NotNullByDefault
public interface LinuxDisplay extends ClipboardCapability, AutoCloseable {
    /// Creates a hidden native window.
    WindowSurface createWindow(WindowDescriptor descriptor);
    /// Display descriptor watched by poll.
    int fd();
    /// Drains buffered events, prepares a read and reports whether output needs polling.
    boolean prepare();
    /// Completes or cancels the prepared read.
    void dispatch(boolean readable, boolean writable);
    /// Retires windows before disconnecting.
    @Override void close();
}
