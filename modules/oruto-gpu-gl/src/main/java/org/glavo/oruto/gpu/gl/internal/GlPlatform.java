package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Thin platform context and surface abstraction shared by WGL (Windows) and EGL (Linux/BSD).
@NotNullByDefault
interface GlPlatform extends AutoCloseable {
    /// Represents a native window presentation target bound to the owning platform context.
    @NotNullByDefault
    interface NativeSurface extends AutoCloseable {
        /// Makes this window surface current for the device's OpenGL context.
        void makeCurrent();

        /// Resizes the native surface backing store when required by the platform (e.g., Wayland EGL).
        void resize(int width, int height);

        /// Applies the requested vertical-sync interval (cached by the implementation) and swaps buffers.
        void swapBuffers(boolean vsync);

        /// Releases the native surface without destroying the caller-owned window handle.
        @Override void close();
    }

    /// Resolves an OpenGL function pointer for the active context, returning `NULL` if unavailable.
    MemorySegment procAddress(String name);

    /// Makes the device's hidden/surfaceless context current.
    void makeDeviceContextCurrent();

    /// Creates a window presentation surface borrowing the platform window handle.
    NativeSurface createSurface(Surface window, int width, int height, FramePacingConfig pacing);

    /// Returns whether the platform API enforces sRGB encoding automatically without `GL_FRAMEBUFFER_SRGB`.
    boolean isGles();

    /// Returns the OpenGL shading language version string label for diagnostics/caching.
    default @Nullable String platformName() { return null; }

    /// Destroys the context and any helper window or display owned by this platform instance.
    @Override void close();
}
