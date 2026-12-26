package org.glavo.oruto.output.spout;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;

/// Optional Windows Spout2 output.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Spout2OutputProvider implements SharedTextureOutputProvider {
    /// Does not load native libraries.
    public Spout2OutputProvider() {}
    /// Protocol name.
    @Override public String id() { return "spout2"; }
    /// Requires 64-bit Windows with shared Direct3D texture support.
    @Override public boolean isAvailable() {
        return ValueLayout.ADDRESS.byteSize() == 8 && System.getProperty("os.name", "").startsWith("Windows")
                && Probe.AVAILABLE;
    }

    /// Checks system libraries without initializing a graphics device.
    @NotNullByDefault
    private static final class Probe {
        /// Whether the system supplies both Direct3D and DXGI.
        static final boolean AVAILABLE = available();

        /// XP x64 has the pointer width but lacks DXGI.
        private static boolean available() {
            @Nullable String root = System.getenv("SystemRoot");
            var system = Path.of(root == null || root.isBlank() ? "C:\\Windows" : root, "System32");
            return Files.isRegularFile(system.resolve("dxgi.dll")) && Files.isRegularFile(system.resolve("d3d11.dll"));
        }
    }
    /// Legacy DXGI texture handle.
    @Override public SharedTextureHandleKind handleKind() { return SharedTextureHandleKind.DXGI_SHARED_HANDLE; }
    /// Registers a new sender.
    @Override public SharedTextureSender createSender(String name) { return new Spout2Sender(name); }
}
