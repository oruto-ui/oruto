package org.glavo.oruto.gpu.d3d11.internal;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupEntry;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPUBufferUsage;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Direct3D 11 bind group storing device-validated buffer, texture, and sampler bindings indexed by slot.
@NotNullByDefault
final class D3D11BindGroup implements GPUBindGroup {
    /// Owning device instance.
    final D3D11Device device;
    /// Immutable descriptor containing the layout and concrete resource entries.
    private final GPUBindGroupDescriptor desc;
    /// Direct lookup from binding slot index to its validated entry.
    private final Map<Integer, GPUBindGroupEntry> entriesByBinding;
    /// Tracks whether this bind group has been closed.
    private boolean closed;

    /// Validates resource ownership and compatibility against {@code device} and registers this bind group.
    D3D11BindGroup(D3D11Device device, GPUBindGroupDescriptor desc) {
        this.device = device;
        this.desc = Objects.requireNonNull(desc, "desc");
        var layout = device.bindGroupLayout(desc.layout());
        layout.ensureOpen();
        var map = new HashMap<Integer, GPUBindGroupEntry>(desc.entries().size() * 2);
        for (var entry : desc.entries()) {
            var layoutEntry = Objects.requireNonNull(layout.descriptor().entry(entry.binding()));
            switch (entry) {
                case GPUBindGroupEntry.BufferBinding bb -> {
                    var buf = device.buffer(bb.buffer());
                    buf.ensureOpen();
                    if (layoutEntry.type() == GPUBindingType.READ_ONLY_STORAGE_BUFFER
                            || layoutEntry.type() == GPUBindingType.STORAGE_BUFFER) {
                        if ((bb.offsetBytes() & 3L) != 0L || (bb.sizeBytes() & 3L) != 0L) {
                            throw new IllegalArgumentException(
                                    layoutEntry.type() + " binding " + entry.binding()
                                            + " offset and size must be 4-byte aligned on D3D11");
                        }
                    }
                    if (layoutEntry.type() == GPUBindingType.STORAGE_BUFFER
                            && (buf.usageMask() & GPUBufferUsage.STORAGE.mask()) == 0) {
                        throw new IllegalArgumentException(
                                "STORAGE_BUFFER binding " + entry.binding() + " requires GPUBufferUsage.STORAGE");
                    }
                    if (layoutEntry.type() == GPUBindingType.READ_ONLY_STORAGE_BUFFER
                            && (buf.usageMask() & (GPUBufferUsage.STORAGE_READ.mask()
                                    | GPUBufferUsage.STORAGE.mask())) == 0) {
                        throw new IllegalArgumentException(
                                "READ_ONLY_STORAGE_BUFFER binding " + entry.binding()
                                        + " requires GPUBufferUsage.STORAGE_READ or STORAGE");
                    }
                }
                case GPUBindGroupEntry.TextureBinding tb -> {
                    var tex = device.texture(tb.texture());
                    if (layoutEntry.type() == GPUBindingType.SAMPLED_TEXTURE
                            || layoutEntry.type() == GPUBindingType.DEPTH_TEXTURE) {
                        tex.sampled();
                    } else if (layoutEntry.type() == GPUBindingType.STORAGE_TEXTURE) {
                        tex.uav();
                    }
                }
                case GPUBindGroupEntry.SamplerBinding sb -> {
                    var sampler = device.sampler(sb.sampler());
                    sampler.ptr();
                }
            }
            map.put(entry.binding(), entry);
        }
        this.entriesByBinding = map;
        device.live.add(this);
    }

    /// Rejects subsequent usage after {@link #close()}.
    void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Bind group '" + desc.label() + "' is closed");
        }
    }

    /// Returns the entry bound at {@code binding}, or {@code null} when absent.
    @Nullable
    GPUBindGroupEntry entry(int binding) {
        return entriesByBinding.get(binding);
    }

    /// Returns the immutable descriptor populating this bind group.
    @Override
    public GPUBindGroupDescriptor descriptor() {
        return desc;
    }

    /// Marks this bind group closed and removes it from device tracking.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
