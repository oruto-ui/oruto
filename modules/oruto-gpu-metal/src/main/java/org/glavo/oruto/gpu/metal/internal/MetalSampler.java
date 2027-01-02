package org.glavo.oruto.gpu.metal.internal;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUSampler;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;

/// Owned {@code MTLSamplerState} backing a programmable {@link GPUSampler}.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalSampler implements GPUSampler {
    /// Owning device.
    final MetalDevice device;
    /// Immutable sampler configuration.
    private final GPUSamplerDescriptor descriptor;
    /// Retained native {@code MTLSamplerState} handle.
    final MemorySegment handle;
    /// Prevents use after close.
    boolean closed;

    /// Creates a native Metal sampler state matching {@code descriptor}.
    MetalSampler(MetalDevice device, GPUSamplerDescriptor descriptor) {
        this.device = device;
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        try (var ignored = pool()) {
            var desc = ptr(cls("MTLSamplerDescriptor"), "new");
            if (desc.address() == 0) {
                throw new IllegalStateException("Cannot allocate MTLSamplerDescriptor");
            }
            try {
                send(desc, "setMinFilter:", MetalProgrammableMappings.minMagFilter(descriptor.minFilter()));
                send(desc, "setMagFilter:", MetalProgrammableMappings.minMagFilter(descriptor.magFilter()));
                send(desc, "setMipFilter:", MetalProgrammableMappings.mipFilter(descriptor.mipFilter()));
                send(desc, "setSAddressMode:", MetalProgrammableMappings.addressMode(descriptor.addressU()));
                send(desc, "setTAddressMode:", MetalProgrammableMappings.addressMode(descriptor.addressV()));
                send(desc, "setRAddressMode:", MetalProgrammableMappings.addressMode(descriptor.addressW()));
                send(desc, "setMaxAnisotropy:", MetalProgrammableMappings.maxAnisotropy(descriptor.maxAnisotropy()));
                send(desc, "setCompareFunction:",
                        MetalProgrammableMappings.samplerCompareFunction(descriptor.compareOp()));
                handle = ptr(device.device, "newSamplerStateWithDescriptor:", desc);
                if (handle.address() == 0) {
                    throw new IllegalStateException("Metal sampler state creation failed");
                }
            } finally {
                release(desc);
            }
        }
        device.live.add(this);
    }

    /// Immutable sampler configuration.
    @Override
    public GPUSamplerDescriptor descriptor() {
        return descriptor;
    }

    /// Idempotently releases the native sampler state.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
        release(handle);
    }
}
