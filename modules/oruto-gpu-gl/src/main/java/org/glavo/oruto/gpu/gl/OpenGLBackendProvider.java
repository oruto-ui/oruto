package org.glavo.oruto.gpu.gl;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

/// Discovers Desktop OpenGL 3.3 Core via WGL on Windows or EGL on Linux/BSD.
@NotNullByDefault
public final class OpenGLBackendProvider implements GPUBackendProvider {
    /// Service loader entry point.
    public OpenGLBackendProvider() {}

    /// Stable command-line identifier.
    @Override public String id() { return "opengl"; }

    /// Reported backend family.
    @Override public GPUBackendKind kind() { return GPUBackendKind.OPENGL; }

    /// Ranks below D3D11/Vulkan on Windows and below Vulkan/GLES 3.0 on Linux/BSD.
    @Override public int priority() {
        if (HostEnvironmentInfo.isAndroidEnvironment()) return 0;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.startsWith("windows") ? 60 : os.contains("linux") || os.contains("bsd") ? 55 : 0;
    }

    /// Probes OpenGL 3.3 Core availability lazily; always false on macOS.
    @Override public boolean isAvailable() { return !HostEnvironmentInfo.isAndroidEnvironment() && Probe.AVAILABLE; }

    /// Creates a lazy OpenGL 3.3 Core factory.
    @Override public GPUBackend create() { return new OpenGLBackend(GLProfile.OPENGL_3_3); }

    /// Cached one-time availability probe.
    @NotNullByDefault
    private static final class Probe {
        /// Whether a desktop OpenGL 3.3 Core context could be bootstrapped.
        static final boolean AVAILABLE = probe();

        /// Skips macOS where Metal is the sole native graphics API.
        private static boolean probe() {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (!os.startsWith("windows") && !os.contains("linux") && !os.contains("bsd")) {
                return false;
            }
            try {
                return OpenGLBackend.isAvailable(GLProfile.OPENGL_3_3);
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
