package org.glavo.oruto.gpu.d3d11.tests;

import org.glavo.oruto.gpu.d3d11.D3D11GpuHal;
import org.glavo.oruto.gpu.d3d11.internal.Call;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import java.io.IOException;
import java.io.InputStream;
import org.jetbrains.annotations.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the exact native signatures, bundled SM 5.0 entries and WARP device initialization.
@NotNullByDefault
class D3D11MetadataAndShaderTest {
    /// Reads from the published driver module.
    private static String resource(String path) throws IOException {
        try (@Nullable InputStream stream = D3D11GpuHal.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /// Compares against the canonical JSON serialization of actual downcall layouts.
    @Test void metadata() throws IOException {
        var json = resource("META-INF/native-image/org.glavo.oruto/oruto-gpu-d3d11/reachability-metadata.json");
        assertEquals(Call.metadata(), json);
        assertFalse(json.contains("reflection"));
    }

    /// All built-in pipelines share a multi-entry IR module.
    @Test void entries() {
        var shader = OrutoUiShaders.hlslSource();
        assertEquals(20, OrutoUiShaders.compileBundle().entries().size());
        for (var kind : GpuPipelineKind.values()) {
            var name = kind.name().toLowerCase(Locale.ROOT);
            assertTrue(shader.contains("vs_" + name + "("));
            assertTrue(shader.contains("ps_" + name + "("));
        }
    }

    /// Eager creation requires every shader to compile and link without warnings.
    @Test void compileWarp() {
        if (!System.getProperty("os.name").startsWith("Windows")) {
            assertThrows(UnsupportedOperationException.class, D3D11GpuHal::createWarp);
            return;
        }
        try (var device = D3D11GpuHal.createWarp()) {
            assertFalse(device.isLost());
            assertNotNull(device.queryCapability(GpuReadbackCapability.class));
        }
    }
}
