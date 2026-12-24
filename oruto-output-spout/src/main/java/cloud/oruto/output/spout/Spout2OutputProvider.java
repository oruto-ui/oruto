package cloud.oruto.output.spout;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.output.*;

/// Optional Windows Spout2 output.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Spout2OutputProvider implements SharedTextureOutputProvider {
    /// Does not load native libraries.
    public Spout2OutputProvider() {}
    /// Protocol name.
    @Override public String id() { return "spout2"; }
    /// Checks only the OS and ABI.
    @Override public boolean isAvailable() {
        return System.getProperty("os.name", "").startsWith("Windows")
                && System.getProperty("os.arch", "").matches("amd64|x86_64|aarch64");
    }
    /// Legacy DXGI texture handle.
    @Override public SharedTextureHandleKind handleKind() { return SharedTextureHandleKind.DXGI_SHARED_HANDLE; }
    /// Registers a new sender.
    @Override public SharedTextureSender createSender(String name) { return new Spout2Sender(name); }
}
