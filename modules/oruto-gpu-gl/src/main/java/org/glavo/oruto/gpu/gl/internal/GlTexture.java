package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.gpu.gl.internal.GlBindings.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// OpenGL 2D texture with lazily created framebuffer object for render-target and snapshot operations.
@NotNullByDefault
final class GlTexture implements GPUTexture {
    /// Owning logical device.
    final GlDevice device;
    /// Texture dimensions, format, and usage mask.
    private final GPUTextureDescriptor descriptor;
    /// OpenGL texture object handle.
    final int handle;
    /// Sized internal storage format (`GL_RGBA8`, `GL_SRGB8_ALPHA8`, `GL_R8`, `GL_RGBA16F`).
    final int internalFormat;
    /// Default upload/readback pixel format (`GL_RGBA`, `GL_RED`).
    final int pixelFormat;
    /// Upload/readback component type (`GL_UNSIGNED_BYTE`, `GL_HALF_FLOAT`).
    final int pixelType;
    /// Cached framebuffer handle, or `0` until first needed.
    private int fbo;
    /// Whether this texture has been released.
    boolean closed;

    /// Allocates GPU storage for the specified texture descriptor.
    GlTexture(GlDevice device, GPUTextureDescriptor descriptor) {
        this(device, descriptor, defaultInternalFormat(descriptor));
    }

    /// Allocates GPU storage using an explicit internal format (used for bit-exact snapshot copies).
    GlTexture(GlDevice device, GPUTextureDescriptor descriptor, int internalFormat) {
        this.device = device;
        this.descriptor = descriptor;
        this.internalFormat = internalFormat;
        this.pixelFormat = switch (descriptor.format()) {
            case R8_UNORM -> GL_RED;
            case DEPTH32_FLOAT -> GL_DEPTH_COMPONENT;
            case RGBA8_UNORM, BGRA8_UNORM, RGBA16_FLOAT, RGB10A2_UNORM -> GL_RGBA;
        };
        this.pixelType = switch (descriptor.format()) {
            case RGBA16_FLOAT -> GL_HALF_FLOAT;
            case RGB10A2_UNORM -> GL_UNSIGNED_INT_2_10_10_10_REV;
            case DEPTH32_FLOAT -> GL_FLOAT;
            case R8_UNORM, RGBA8_UNORM, BGRA8_UNORM -> GL_UNSIGNED_BYTE;
        };
        device.ensureCurrent();
        var gl = device.gl;
        int id = device.genTexture();
        this.handle = id;
        try {
            gl.activeTexture(GL_TEXTURE0);
            gl.bindTexture(GL_TEXTURE_2D, id);
            device.invalidateTextureUnit(0);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_BASE_LEVEL, 0);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            gl.texImage2D(GL_TEXTURE_2D, 0, internalFormat, descriptor.width(), descriptor.height(),
                    0, this.pixelFormat, this.pixelType, MemorySegment.NULL);
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            device.deleteTexture(id);
            throw failure;
        }
    }

    /// Maps logical formats to hardware sRGB for render targets and linear UNORM for sampled images.
    private static int defaultInternalFormat(GPUTextureDescriptor desc) {
        boolean target = (desc.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) != 0;
        return switch (desc.format()) {
            case RGBA8_UNORM, BGRA8_UNORM -> target ? GL_SRGB8_ALPHA8 : GL_RGBA8;
            case R8_UNORM -> GL_R8;
            case RGBA16_FLOAT -> GL_RGBA16F;
            case RGB10A2_UNORM -> GL_RGB10_A2;
            case DEPTH32_FLOAT -> GL_DEPTH_COMPONENT32F;
        };
    }

    /// Physical width in pixels.
    @Override public int width() { return descriptor.width(); }

    /// Physical height in pixels.
    @Override public int height() { return descriptor.height(); }

    /// Logical pixel format.
    @Override public GPUTextureFormat format() { return descriptor.format(); }

    /// Allowed usage flags.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Returns the cached FBO attaching this texture as `GL_COLOR_ATTACHMENT0`.
    int framebuffer() {
        device.ensureOpen();
        if (closed) throw new IllegalStateException("Closed texture");
        if (fbo != 0) return fbo;
        device.ensureCurrent();
        var gl = device.gl;
        int id = device.genFramebuffer();
        gl.bindFramebuffer(GL_FRAMEBUFFER, id);
        gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, handle, 0);
        int status = gl.checkFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            device.deleteFramebuffer(id);
            throw new IllegalStateException("Incomplete OpenGL framebuffer: 0x" + Integer.toHexString(status));
        }
        fbo = id;
        return id;
    }

    /// Validates row geometry and bounds before crossing into native GL.
    private int validate(int x, int y, int w, int h, MemorySegment bytes, int stride) {
        device.texture(this);
        long row = (long) w * format().bytesPerPixel();
        if (x < 0 || y < 0 || w <= 0 || h <= 0 || x > width() - w || y > height() - h
                || stride < row || bytes.byteSize() < (h - 1L) * stride + row) {
            throw new IllegalArgumentException("Invalid texture region or stride");
        }
        return (int) row;
    }

    /// Uploads a subrectangle of tightly or strided pixel rows, swizzling BGRA to RGBA if needed.
    @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment bytes, int stride) {
        int row = validate(x, y, w, h, bytes, stride);
        if ((usageMask() & GPUTextureUsage.COPY_DST.mask()) == 0) {
            throw new IllegalArgumentException("Texture lacks COPY_DST usage");
        }
        device.ensureCurrent();
        var gl = device.gl;
        gl.activeTexture(GL_TEXTURE0);
        gl.bindTexture(GL_TEXTURE_2D, handle);
        device.invalidateTextureUnit(0);
        gl.pixelStorei(GL_UNPACK_ALIGNMENT, 1);
        boolean bgra = format() == GPUTextureFormat.BGRA8_UNORM;
        if (bgra && !device.isGles()) {
            // Desktop OpenGL 3.3 Core supports GL_BGRA natively.
            var ptr = packNative(bytes, stride, row, h, false);
            gl.texSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, GL_BGRA, pixelType, ptr);
        } else {
            var ptr = packNative(bytes, stride, row, h, bgra);
            gl.texSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, pixelFormat, pixelType, ptr);
        }
    }

    /// Reads the full texture in top-left row order into the caller buffer.
    void readback(MemorySegment dst, int stride) {
        int row = validate(0, 0, width(), height(), dst, stride);
        device.ensureCurrent();
        var gl = device.gl;
        int fb = framebuffer();
        gl.bindFramebuffer(GL_READ_FRAMEBUFFER, fb);
        gl.pixelStorei(GL_PACK_ALIGNMENT, 1);
        boolean bgra = format() == GPUTextureFormat.BGRA8_UNORM;
        int readFormat = (bgra && !device.isGles()) ? GL_BGRA : pixelFormat;
        boolean direct = dst.isNative() && stride == row && !bgra;
        if (direct) {
            gl.readPixels(0, 0, width(), height(), readFormat, pixelType, dst);
        } else {
            long total = (long) row * height();
            var staging = device.staging(total);
            gl.readPixels(0, 0, width(), height(), readFormat, pixelType, staging.asSlice(0, total));
            boolean swizzle = bgra && device.isGles();
            for (int r = 0; r < height(); r++) {
                long srcOff = (long) r * row;
                long dstOff = (long) r * stride;
                if (swizzle) {
                    for (int c = 0; c < row; c += 4) {
                        byte b = staging.get(JAVA_BYTE, srcOff + c);
                        byte g = staging.get(JAVA_BYTE, srcOff + c + 1);
                        byte rd = staging.get(JAVA_BYTE, srcOff + c + 2);
                        byte a = staging.get(JAVA_BYTE, srcOff + c + 3);
                        dst.set(JAVA_BYTE, dstOff + c, rd);
                        dst.set(JAVA_BYTE, dstOff + c + 1, g);
                        dst.set(JAVA_BYTE, dstOff + c + 2, b);
                        dst.set(JAVA_BYTE, dstOff + c + 3, a);
                    }
                } else {
                    MemorySegment.copy(staging, srcOff, dst, dstOff, row);
                }
            }
        }
    }

    /// Returns a contiguous native segment ready for `glTexSubImage2D`, swizzling BGRA->RGBA when requested.
    private MemorySegment packNative(MemorySegment bytes, int stride, int row, int height, boolean swizzleBgra) {
        if (!swizzleBgra && bytes.isNative() && stride == row) {
            return bytes;
        }
        long total = (long) row * height;
        var staging = device.staging(total);
        for (int r = 0; r < height; r++) {
            long srcOff = (long) r * stride;
            long dstOff = (long) r * row;
            if (swizzleBgra) {
                for (int c = 0; c < row; c += 4) {
                    byte b = bytes.get(JAVA_BYTE, srcOff + c);
                    byte g = bytes.get(JAVA_BYTE, srcOff + c + 1);
                    byte rd = bytes.get(JAVA_BYTE, srcOff + c + 2);
                    byte a = bytes.get(JAVA_BYTE, srcOff + c + 3);
                    staging.set(JAVA_BYTE, dstOff + c, rd);
                    staging.set(JAVA_BYTE, dstOff + c + 1, g);
                    staging.set(JAVA_BYTE, dstOff + c + 2, b);
                    staging.set(JAVA_BYTE, dstOff + c + 3, a);
                }
            } else {
                MemorySegment.copy(bytes, srcOff, staging, dstOff, row);
            }
        }
        return staging.asSlice(0, total);
    }

    /// Destroys the cached FBO and texture object.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.live.remove(this);
        if (!device.isClosed()) {
            device.ensureCurrent();
            if (fbo != 0) {
                device.deleteFramebuffer(fbo);
                fbo = 0;
            }
            device.deleteTexture(handle);
        }
    }
}
