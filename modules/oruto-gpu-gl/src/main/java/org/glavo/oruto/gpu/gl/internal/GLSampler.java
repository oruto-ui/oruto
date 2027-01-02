package org.glavo.oruto.gpu.gl.internal;

import org.glavo.oruto.spi.gpu.GPUAddressMode;
import org.glavo.oruto.spi.gpu.GPUCompareOp;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUSampler;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.gpu.gl.internal.GLBindings.*;

/// OpenGL 3.3 Core / OpenGL ES 3.0 sampler object wrapping filtering, wrapping, anisotropy, and PCF compare state.
@NotNullByDefault
final class GLSampler implements GPUSampler {
    /// Owning logical device.
    final GLDevice device;
    /// Immutable sampler configuration.
    private final GPUSamplerDescriptor descriptor;
    /// OpenGL sampler object name.
    final int handle;
    /// Whether this sampler has been released.
    boolean closed;

    /// Allocates and configures an OpenGL sampler object from {@code descriptor}.
    GLSampler(GLDevice device, GPUSamplerDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        device.ensureCurrent();
        var gl = device.gl;
        int id = device.genSampler();
        this.handle = id;
        try {
            int minFilter = switch (descriptor.minFilter()) {
                case NEAREST -> descriptor.mipFilter() == GPUFilterMode.LINEAR
                        ? GL_NEAREST_MIPMAP_LINEAR : GL_NEAREST_MIPMAP_NEAREST;
                case LINEAR -> descriptor.mipFilter() == GPUFilterMode.LINEAR
                        ? GL_LINEAR_MIPMAP_LINEAR : GL_LINEAR_MIPMAP_NEAREST;
            };
            int magFilter = descriptor.magFilter() == GPUFilterMode.LINEAR ? GL_LINEAR : GL_NEAREST;
            gl.samplerParameteri(id, GL_TEXTURE_MIN_FILTER, minFilter);
            gl.samplerParameteri(id, GL_TEXTURE_MAG_FILTER, magFilter);
            gl.samplerParameteri(id, GL_TEXTURE_WRAP_S, addressMode(descriptor.addressU()));
            gl.samplerParameteri(id, GL_TEXTURE_WRAP_T, addressMode(descriptor.addressV()));
            gl.samplerParameteri(id, GL_TEXTURE_WRAP_R, addressMode(descriptor.addressW()));
            if (device.maxAnisotropy > 1.0f && descriptor.maxAnisotropy() > 1.0f) {
                gl.samplerParameterf(id, GL_TEXTURE_MAX_ANISOTROPY_EXT,
                        Math.min(descriptor.maxAnisotropy(), device.maxAnisotropy));
            }
            if (descriptor.compareOp() != null) {
                gl.samplerParameteri(id, GL_TEXTURE_COMPARE_MODE, GL_COMPARE_REF_TO_TEXTURE);
                gl.samplerParameteri(id, GL_TEXTURE_COMPARE_FUNC, compareFunc(descriptor.compareOp()));
            }
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            device.deleteSampler(id);
            throw failure;
        }
    }

    /// Maps a portable address mode to its OpenGL wrap constant.
    private static int addressMode(GPUAddressMode mode) {
        return switch (mode) {
            case CLAMP_TO_EDGE -> GL_CLAMP_TO_EDGE;
            case REPEAT -> GL_REPEAT;
            case MIRRORED_REPEAT -> GL_MIRRORED_REPEAT;
        };
    }

    /// Maps a portable depth comparison operator to its OpenGL compare function constant.
    static int compareFunc(GPUCompareOp op) {
        return switch (op) {
            case ALWAYS -> GL_ALWAYS;
            case LESS -> GL_LESS;
            case LESS_EQUAL -> GL_LEQUAL;
            case GREATER -> GL_GREATER;
            case GREATER_EQUAL -> GL_GEQUAL;
        };
    }

    /// Returns the immutable descriptor used to create this sampler.
    @Override public GPUSamplerDescriptor descriptor() { return descriptor; }

    /// Releases the OpenGL sampler object handle.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.live.remove(this);
        if (!device.isClosed()) {
            device.ensureCurrent();
            device.deleteSampler(handle);
        }
    }
}
