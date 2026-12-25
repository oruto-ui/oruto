package cloud.oruto.gpu.gl;

import cloud.oruto.gpu.gl.internal.GlDevice;
import cloud.oruto.spi.gpu.GpuDevice;
import cloud.oruto.spi.gpu.GpuHal;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java FFM OpenGL 3.3 Core / OpenGL ES 3.0 factory. Construction does not touch native libraries.
@NotNullByDefault
@SuppressWarnings("exports")
public final class GlGpuHal implements GpuHal {
    /// Selected OpenGL API profile.
    private final GlApi api;

    /// Creates a lazy device factory for the specified API profile.
    public GlGpuHal(GlApi api) {
        this.api = api;
    }

    /// Returns the selected API dialect.
    public GlApi api() {
        return api;
    }

    /// Probes whether the requested OpenGL API can create a live context on this host.
    public static boolean isAvailable(GlApi api) {
        return GlDevice.probe(api);
    }

    /// Opens a new logical device with a hidden/surfaceless context.
    @Override public GpuDevice createDevice() {
        return GlDevice.open(api);
    }

    /// Stable identifier matching the corresponding provider.
    @Override public String backendId() {
        return api == GlApi.OPENGL_3_3 ? "opengl" : "gles";
    }
}
