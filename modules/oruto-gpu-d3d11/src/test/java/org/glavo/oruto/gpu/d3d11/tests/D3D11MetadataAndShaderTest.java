package org.glavo.oruto.gpu.d3d11.tests;

import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackendProvider;
import org.glavo.oruto.gpu.d3d11.internal.Call;
import org.glavo.oruto.gpu.d3d11.internal.DXGIAdapters;
import org.glavo.oruto.parity.AdapterChecks;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the exact native signatures, bundled SM 5.0 entries and WARP device initialization.
@NotNullByDefault
class D3D11MetadataAndShaderTest {
    /// The Win64 descriptor carries UTF-16 names, 64-bit memory sizes and independent software flags.
    @Test void adapterDescription() {
        try (var arena = Arena.ofConfined()) {
            var desc = arena.allocate(312, 8);
            desc.setString(0, "GPU Ω", StandardCharsets.UTF_16LE);
            desc.set(JAVA_INT, 256, 0x10de);
            desc.set(JAVA_INT, 260, 0xabcd);
            desc.set(JAVA_LONG, 272, 8L << 30);
            assertEquals(new GPUAdapterInfo("d3d11", GPUBackendKind.D3D11, 0, "GPU Ω", 0x10de, 0xabcd,
                    GPUAdapterKind.DISCRETE, 8L << 30, null, true), DXGIAdapters.decode(desc, 0));
            desc.set(JAVA_INT, 304, 3);
            assertTrue(DXGIAdapters.decode(desc, 1).isSoftware());
            assertFalse(DXGIAdapters.decode(desc, 1).defaultAdapter());
            desc.set(JAVA_INT, 304, 0);
            desc.set(JAVA_LONG, 272, 128L << 20);
            desc.set(JAVA_INT, 256, 0x8086);
            assertEquals(GPUAdapterKind.INTEGRATED, DXGIAdapters.decode(desc, 1).kind());
            desc.set(JAVA_INT, 256, 0);
            assertEquals(GPUAdapterKind.UNKNOWN, DXGIAdapters.decode(desc, 1).kind());
        }
    }

    /// Every DXGI index must open its own device, including a listed software adapter.
    @Test void adapters() {
        var adapters = AdapterChecks.verify(new D3D11GPUBackendProvider(), NativeSurfaceKind.WIN32_HWND);
        if (!adapters.isEmpty()) assertTrue(adapters.getFirst().defaultAdapter());
    }


    /// Reads from the published driver module.
    private static String resource(String path) throws IOException {
        try (@Nullable InputStream stream = D3D11GPUBackend.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /// Compares against the canonical JSON serialization of actual downcall layouts.
    @Test void metadata() throws IOException {
        var json = resource("META-INF/native-image/org.glavo.oruto/oruto-gpu-d3d11/reachability-metadata.json");
        assertEquals(Call.metadata(), json);
        assertFalse(json.contains("reflection"));
        assertFalse(json.contains("shaders/"));
        assertFalse(json.contains("d3dcompiler"));
        assertThrows(IllegalArgumentException.class, () -> Call.valueOf("D3DCompile"));
    }

    /// All built-in pipelines share a multi-entry IR module.
    @Test void entries() {
        assertEquals(22, OrutoUIShaders.compileBundle().entries().size());
        var entries3d = Oruto3DShaders.compileBundle().entries();
        assertTrue(entries3d.size() >= 6);
        for (var entryName : entries3d.keySet()) {
            assertTrue(Oruto3DShaders.dxbcBytes(entryName).length > 0, entryName);
        }
        for (var kind : GPUPipelineKind.values()) {
            var name = kind.name().toLowerCase(Locale.ROOT);
            assertTrue(OrutoUIShaders.dxbcBytes("vs_" + name).length > 0);
            assertTrue(OrutoUIShaders.dxbcBytes("ps_" + name).length > 0);
        }
    }

    /// WARP validates the UI shaders and instance layout during device creation.
    @Test void compileWarp() {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            assertThrows(UnsupportedOperationException.class, D3D11GPUBackend::createWarp);
            return;
        }
        try (var device = D3D11GPUBackend.createWarp()) {
            assertFalse(device.isLost());
            assertNotNull(device.queryCapability(GPUReadbackCapability.class));
        }
    }
}
