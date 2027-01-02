package org.glavo.oruto.gpu.d3d11.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUAddressMode;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUSampler;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.oruto.gpu.d3d11.internal.COM.create;
import static org.glavo.oruto.gpu.d3d11.internal.Call.CreateSamplerState;

/// Reusable Direct3D 11 sampler state supporting filtering, wrapping, anisotropy, and hardware depth comparison.
@NotNullByDefault
final class D3D11Sampler implements GPUSampler {
    /// Owning device instance.
    final D3D11Device device;
    /// Immutable sampler configuration.
    private final GPUSamplerDescriptor desc;
    /// Owned {@code ID3D11SamplerState} COM reference.
    private final COM handle;

    /// Creates a Direct3D 11 sampler state matching {@code desc}.
    D3D11Sampler(D3D11Device device, GPUSamplerDescriptor desc) {
        this.device = device;
        this.desc = Objects.requireNonNull(desc, "desc");
        int filter = d3dFilter(desc);
        int maxAniso = Math.max(1, Math.min(16, Math.round(desc.maxAnisotropy())));
        // D3D11_COMPARISON_NEVER = 1 when not using a comparison sampler.
        int compareFunc = desc.compareOp() == null ? 1 : Pipelines.compareFunc(desc.compareOp());
        try (var arena = Arena.ofConfined()) {
            // D3D11_SAMPLER_DESC is 52 bytes (13 32-bit fields).
            var nativeDesc = arena.allocate(52, 4);
            nativeDesc.set(JAVA_INT, 0, filter);
            nativeDesc.set(JAVA_INT, 4, d3dAddressMode(desc.addressU()));
            nativeDesc.set(JAVA_INT, 8, d3dAddressMode(desc.addressV()));
            nativeDesc.set(JAVA_INT, 12, d3dAddressMode(desc.addressW()));
            nativeDesc.set(JAVA_FLOAT, 16, 0.0f);
            nativeDesc.set(JAVA_INT, 20, maxAniso);
            nativeDesc.set(JAVA_INT, 24, compareFunc);
            // BorderColor[0..3] remain 0.0f, MinLOD remains 0.0f.
            nativeDesc.set(JAVA_FLOAT, 48, Float.MAX_VALUE);
            handle = create(CreateSamplerState, device.ptr(), nativeDesc);
        }
        device.live.add(this);
    }

    /// Maps portable filter modes, anisotropy, and optional depth comparison onto {@code D3D11_FILTER}.
    private static int d3dFilter(GPUSamplerDescriptor desc) {
        if (desc.compareOp() != null) {
            int bits = 0x80; // Comparison filter flag.
            if (desc.minFilter() == GPUFilterMode.LINEAR) bits |= 0x10;
            if (desc.magFilter() == GPUFilterMode.LINEAR) bits |= 0x04;
            if (desc.mipFilter() == GPUFilterMode.LINEAR) bits |= 0x01;
            return bits;
        }
        if (desc.maxAnisotropy() > 1.0f) {
            return 0x55; // D3D11_FILTER_ANISOTROPIC.
        }
        int bits = 0;
        if (desc.minFilter() == GPUFilterMode.LINEAR) bits |= 0x10;
        if (desc.magFilter() == GPUFilterMode.LINEAR) bits |= 0x04;
        if (desc.mipFilter() == GPUFilterMode.LINEAR) bits |= 0x01;
        return bits;
    }

    /// Maps portable address mode onto {@code D3D11_TEXTURE_ADDRESS_MODE}.
    private static int d3dAddressMode(GPUAddressMode mode) {
        return switch (mode) {
            case REPEAT -> 1;
            case MIRRORED_REPEAT -> 2;
            case CLAMP_TO_EDGE -> 3;
        };
    }

    /// Borrowed native {@code ID3D11SamplerState} pointer; throws after {@link #close()}.
    MemorySegment ptr() {
        return handle.ptr();
    }

    /// Returns the immutable descriptor used to construct this sampler.
    @Override
    public GPUSamplerDescriptor descriptor() {
        return desc;
    }

    /// Releases the underlying {@code ID3D11SamplerState} once.
    @Override
    public void close() {
        handle.close();
        device.live.remove(this);
    }
}
