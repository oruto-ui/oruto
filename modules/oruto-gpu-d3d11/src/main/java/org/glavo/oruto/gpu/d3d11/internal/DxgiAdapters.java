package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.GpuAdapterInfo;
import org.glavo.oruto.spi.gpu.GpuAdapterKind;
import org.glavo.oruto.spi.gpu.GpuBackendKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;

/// Win64 DXGI discovery and indexed adapter acquisition.
@NotNullByDefault
public final class DxgiAdapters {
    /// End of the factory's adapter list.
    private static final int DXGI_ERROR_NOT_FOUND = 0x887a0002;

    /// Static operations only.
    private DxgiAdapters() {}

    /// Creates an owned IDXGIFactory1.
    private static Com factory(Arena arena) {
        return Com.create(CreateDXGIFactory1, D3D11SwapchainDesc.DISCARD.factoryId(arena));
    }

    /// Transfers one adapter reference to the caller.
    static Com acquire(Arena arena, int index) {
        try (var factory = factory(arena)) {
            var out = arena.allocate(ADDRESS);
            EnumAdapters1.checked(EnumAdapters1.result(factory.ptr(), index, out));
            return new Com(out.get(ADDRESS, 0));
        }
    }

    /// Copies all descriptions while the factory snapshot is live.
    public static @Unmodifiable List<GpuAdapterInfo> enumerateAdapters() {
        var result = new ArrayList<GpuAdapterInfo>();
        try (var arena = Arena.ofConfined(); var factory = factory(arena)) {
            var out = arena.allocate(ADDRESS);
            for (int index = 0; ; index++) {
                int hr = EnumAdapters1.result(factory.ptr(), index, out);
                if (hr == DXGI_ERROR_NOT_FOUND) break;
                EnumAdapters1.checked(hr);
                try (var adapter = new Com(out.get(ADDRESS, 0))) {
                    result.add(describe(arena, adapter, index));
                }
            }
        }
        return List.copyOf(result);
    }

    /// Queries a borrowed adapter without retaining its COM reference.
    static GpuAdapterInfo describe(Arena arena, Com adapter, int index) {
        var desc = arena.allocate(312, 8);
        GetDesc1.check(adapter.ptr(), desc);
        return decode(desc, index);
    }

    /// Decodes DXGI_ADAPTER_DESC1 using the Win64 field offsets.
    public static GpuAdapterInfo decode(MemorySegment desc, int index) {
        String name = desc.asSlice(0, 256).getString(0, StandardCharsets.UTF_16LE).strip();
        int vendor = desc.get(JAVA_INT, 256);
        int device = desc.get(JAVA_INT, 260);
        long memory = desc.get(JAVA_LONG, 272);
        int flags = desc.get(JAVA_INT, 304);
        // DXGI 1.1 has no explicit unified-memory flag. Leave ambiguous adapters unclassified.
        GpuAdapterKind kind;
        if ((flags & 2) != 0) kind = GpuAdapterKind.SOFTWARE;
        else if (memory >= (512L << 20) || vendor == 0x10de && memory > 0) kind = GpuAdapterKind.DISCRETE;
        else if (vendor == 0x8086 || vendor == 0x1002 && memory == 0) kind = GpuAdapterKind.INTEGRATED;
        else kind = GpuAdapterKind.UNKNOWN;
        return new GpuAdapterInfo("d3d11", GpuBackendKind.D3D11, index,
                name.isEmpty() ? "DXGI adapter " + index : name, vendor, device, kind, memory, null, index == 0);
    }
}
