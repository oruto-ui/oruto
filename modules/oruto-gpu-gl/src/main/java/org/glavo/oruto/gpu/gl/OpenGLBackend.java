package org.glavo.oruto.gpu.gl;

import org.glavo.oruto.gpu.gl.internal.GLDevice;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java FFM OpenGL 3.3 Core / OpenGL ES 3.0 factory. Construction does not touch native libraries.
@NotNullByDefault
public final class OpenGLBackend implements GPUBackend {
    /// Selected OpenGL API profile.
    private final GLProfile api;

    /// Creates a lazy device factory for the specified API profile.
    public OpenGLBackend(GLProfile api) {
        this.api = api;
    }

    /// Returns the selected API dialect.
    public GLProfile api() {
        return api;
    }

    /// Probes whether the requested OpenGL API can create a live context on this host.
    public static boolean isAvailable(GLProfile api) {
        return GLDevice.probe(api);
    }

    /// Opens a new logical device with a hidden/surfaceless context.
    @Override public GPUDevice createDevice() {
        return GLDevice.open(api);
    }

    /// EGL contexts must use the same native display as their presentation surface.
    @Override public GPUDevice createDevice(Surface target) {
        @Nullable var handles = target.queryCapability(NativeHandleCapability.class);
        if (handles == null) return createDevice();
        return switch (handles.nativeSurfaceKind()) {
            case ANDROID_NATIVE_WINDOW, GBM_SURFACE, XCB_WINDOW, WAYLAND_SURFACE -> GLDevice.open(api, handles);
            default -> createDevice();
        };
    }

    /// Stable identifier matching the corresponding provider.
    @Override public String backendId() {
        return api == GLProfile.OPENGL_3_3 ? "opengl" : "gles";
    }
}
