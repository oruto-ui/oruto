package org.glavo.oruto.gpu.gl;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

/// Discovers OpenGL ES 3.0 via EGL on Android and Linux/BSD (and desktop hosts when explicitly enabled).
@NotNullByDefault
public final class GLESBackendProvider implements GPUBackendProvider {
    /// Service loader entry point.
    public GLESBackendProvider() {}

    /// Stable command-line identifier.
    @Override public String id() { return "gles"; }

    /// Reported backend family.
    @Override public GPUBackendKind kind() { return GPUBackendKind.GLES3; }

    /// Ranks below Vulkan and ahead of desktop OpenGL 3.3 on Linux/BSD.
    @Override public int priority() { return HostEnvironmentInfo.isAndroidEnvironment() ? 80 : 60; }

    /// Probes OpenGL ES 3.0 availability lazily.
    @Override public boolean isAvailable() { return Probe.AVAILABLE; }

    /// Creates a lazy OpenGL ES 3.0 factory.
    @Override public GPUBackend create() { return new OpenGLBackend(GLProfile.GLES_3_0); }

    /// Cached one-time availability probe.
    @NotNullByDefault
    private static final class Probe {
        /// Whether an EGL OpenGL ES 3.0 context could be bootstrapped.
        static final boolean AVAILABLE = probe();

        /// Disabled on Windows/macOS unless `-Doruto.gles.allowDesktop=true` is set.
        private static boolean probe() {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            boolean supportedHost = HostEnvironmentInfo.isAndroidEnvironment() || os.contains("linux") || os.contains("bsd")
                    || Boolean.getBoolean("oruto.gles.allowDesktop");
            if (!supportedHost) return false;
            try {
                return OpenGLBackend.isAvailable(GLProfile.GLES_3_0);
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
