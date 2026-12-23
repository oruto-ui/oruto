package cloud.oruto.gpu.d3d11.tests;

import static cloud.oruto.parity.GlyphScene.*;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.gpu.d3d11.D3D11GpuHal;
import cloud.oruto.parity.GlyphScene;
import cloud.oruto.render.gpu.*;
import cloud.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;

/// Compares every mixed glyph pixel on D3D11 WARP and the CPU.
@NotNullByDefault
class ColorGlyphAndStemDarkeningTest {
    /// Checks all channels after sRGB conversion.
    @Test void parity() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var fixture = new GlyphScene();
        byte[] cpu = fixture.cpu(), actual = new byte[cpu.length];
        var resources = new GpuRenderResources(id -> new GpuImageData(fixture.pixels,1,1,4,
                GpuTextureFormat.RGBA8_UNORM,false),fixture::outline,fixture::color);
        int usage = GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.COPY_SRC.mask();
        try (var device = D3D11GpuHal.createWarp();
             var target = device.createTexture(new GpuTextureDescriptor(W,H,GpuTextureFormat.RGBA8_UNORM,usage,"Fonts"));
             var renderer = new GpuRenderer(device)) {
            renderer.renderToTexture(fixture.scene,target,resources,null);
            Objects.requireNonNull(device.queryCapability(GpuReadbackCapability.class))
                    .readback(target,MemorySegment.ofArray(actual),W*4);
        }
        int max = 0;
        long sum = 0;
        for (int i = 0; i < actual.length; i++) {
            int error = Math.abs((actual[i]&255)-(cpu[i]&255));
            max = Math.max(max,error);
            sum += error*error;
        }
        double mse = (double) sum / actual.length;
        System.out.println("Color glyphs max=" + max + " MSE=" + mse);
        assertTrue(max <= 3 && mse < 0.1);
    }
}
