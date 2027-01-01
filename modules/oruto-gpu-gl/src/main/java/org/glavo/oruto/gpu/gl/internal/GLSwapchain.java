package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.FramePacingMode;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.gl.internal.GLBindings.*;

/// Window swapchain backed by a retained top-left sRGB FBO and a single Y-flip blit on present.
@NotNullByDefault
final class GLSwapchain implements GPUSwapchain {
    /// Owning logical device.
    private final GLDevice device;
    /// Borrowed platform window surface.
    private final Surface window;
    /// Vertical-sync preference.
    private final boolean vsync;
    /// Native WGL/EGL window surface wrapper.
    private final GLPlatform.NativeSurface nativeSurface;
    /// Retained top-left sRGB render target texture.
    private GLTexture backbuffer;
    /// True between `acquireNextBackbuffer()` and `present()`.
    private boolean acquired;
    /// True after a full frame has been presented into the current backbuffer allocation.
    private boolean retained;
    /// Whether this swapchain has been closed.
    private boolean closed;

    /// Creates a window surface and allocates its initial retained top-left backbuffer FBO.
    GLSwapchain(GLDevice device, Surface window, int width, int height, FramePacingConfig pacing) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid swapchain size: " + width + "x" + height);
        }
        this.device = device;
        this.window = window;
        this.vsync = pacing.mode() != FramePacingMode.UNCAPPED;
        this.nativeSurface = device.platform.createSurface(window, width, height, pacing);
        try {
            device.ensureCurrent();
            this.backbuffer = createBackbuffer(width, height);
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            nativeSurface.close();
            throw failure;
        }
    }

    /// Allocates the retained top-left sRGB FBO matching the physical window extent.
    private GLTexture createBackbuffer(int width, int height) {
        int usage = GPUTextureUsage.RENDER_TARGET.mask()
                | GPUTextureUsage.SAMPLED.mask()
                | GPUTextureUsage.COPY_SRC.mask();
        var tex = new GLTexture(device, new GPUTextureDescriptor(width, height,
                GPUTextureFormat.RGBA8_UNORM, usage, "GL Swapchain Backbuffer"));
        device.live.remove(tex);
        return tex;
    }

    /// Physical width in pixels.
    @Override public int width() { return backbuffer.width(); }

    /// Physical height in pixels.
    @Override public int height() { return backbuffer.height(); }

    /// Backbuffer format.
    @Override public GPUTextureFormat format() { return backbuffer.format(); }

    /// The retained top-left FBO preserves the previous frame across partial repaints after its first present.
    @Override public boolean retainsPreviousFrame() { return retained; }

    /// Recreates the retained FBO and resizes the native surface when required by the platform.
    @Override public void resize(int width, int height) {
        device.ensureOpen();
        if (closed || acquired) throw new IllegalStateException("Swapchain closed or acquired");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid swapchain size");
        if (width == backbuffer.width() && height == backbuffer.height()) return;
        nativeSurface.resize(width, height);
        var replacement = createBackbuffer(width, height);
        backbuffer.close();
        backbuffer = replacement;
        retained = false;
    }

    /// Borrows the retained top-left backbuffer for rendering.
    @Override public @Nullable GPUTexture acquireNextBackbuffer() {
        device.ensureOpen();
        if (closed || acquired) throw new IllegalStateException("Invalid swapchain acquisition");
        acquired = true;
        return backbuffer;
    }

    /// Performs the single GPU-side Y-flip blit from the retained top-left FBO into default FBO 0 and swaps.
    @Override public PresentationFeedback present(long commitVersion) {
        device.ensureOpen();
        if (closed || !acquired) throw new IllegalStateException("No acquired backbuffer to present");
        acquired = false;
        nativeSurface.makeCurrent();
        var gl = device.gl;
        int w = backbuffer.width();
        int h = backbuffer.height();
        int fb = backbuffer.framebuffer();
        gl.disable(GL_SCISSOR_TEST);
        if (!device.isGLES()) {
            // Copy sRGB-encoded 8-bit bytes verbatim into the window default framebuffer.
            gl.disable(GL_FRAMEBUFFER_SRGB);
            gl.bindFramebuffer(GL_READ_FRAMEBUFFER, fb);
            gl.bindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
            gl.blitFramebuffer(0, h, w, 0, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            gl.enable(GL_FRAMEBUFFER_SRGB);
        } else {
            // Sample SRGB8_ALPHA8 (hardware sRGB -> linear) and encode linear -> sRGB into default FBO 0.
            int prog = device.pipelines.glesBlitProgram();
            gl.disable(GL_BLEND);
            gl.bindFramebuffer(GL_FRAMEBUFFER, 0);
            gl.viewport(0, 0, w, h);
            gl.bindVertexArray(device.pipelines.glesBlitVAO());
            gl.useProgram(prog);
            gl.activeTexture(GL_TEXTURE0);
            gl.bindTexture(GL_TEXTURE_2D, backbuffer.handle);
            gl.bindSampler(0, device.nearestSampler);
            gl.drawArrays(GL_TRIANGLES, 0, 3);
            gl.bindVertexArray(device.vao);
            gl.enable(GL_BLEND);
            device.invalidateTextureUnit(0);
        }
        gl.enable(GL_SCISSOR_TEST);
        device.invalidateScissor();
        nativeSurface.swapBuffers(vsync);
        retained = true;
        return new PresentationFeedback(window.surfaceGeneration(), commitVersion, System.nanoTime(), 0, 0);
    }

    /// Releases the retained FBO and native presentation surface while keeping the device context alive.
    @Override public void close() {
        if (closed) return;
        closed = true;
        acquired = false;
        device.live.remove(this);
        try {
            if (!device.isClosed()) {
                device.ensureCurrent();
                backbuffer.close();
            }
        } finally {
            nativeSurface.close();
            if (!device.isClosed()) {
                device.platform.makeDeviceContextCurrent();
            }
        }
    }
}
