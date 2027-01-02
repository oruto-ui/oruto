package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.GPUSampler;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// Remote browser sampler state object supporting filtering, addressing, anisotropy, and PCF depth comparison.
@NotNullByDefault
final class WebGPUSampler implements GPUSampler {
    /// Owner device generation.
    final WebGPUDevice device;
    /// Browser sampler handle identifier.
    final int id;
    /// Immutable sampler configuration.
    private final GPUSamplerDescriptor descriptor;
    /// Whether this handle has already been retired.
    private boolean closed;

    /// Emits opcode 18 (`createSampler`) immediately upon creation.
    WebGPUSampler(WebGPUDevice device, int id, GPUSamplerDescriptor descriptor) {
        this.device = device;
        this.id = id;
        this.descriptor = descriptor;
        var compare = descriptor.compareOp();
        device.commands.op(18)
                .word(id)
                .octet(descriptor.minFilter().ordinal())
                .octet(descriptor.magFilter().ordinal())
                .octet(descriptor.mipFilter().ordinal())
                .octet(descriptor.addressU().ordinal())
                .octet(descriptor.addressV().ordinal())
                .octet(descriptor.addressW().ordinal())
                .octet(compare == null ? -1 : compare.ordinal())
                .scalar(descriptor.maxAnisotropy());
    }

    /// Descriptor used to create this sampler.
    @Override
    public GPUSamplerDescriptor descriptor() {
        return descriptor;
    }

    /// Validates ownership and liveness before returning the wire handle identifier.
    int handle(WebGPUDevice owner) {
        if (closed || device != owner) {
            throw new IllegalArgumentException("Invalid sampler");
        }
        return id;
    }

    /// Idempotently emits opcode 19 (`closeSampler`) while the owning device remains live.
    @Override
    public void close() {
        if (!closed && !device.isLost()) {
            device.commands.op(19).word(id);
        }
        closed = true;
    }
}
