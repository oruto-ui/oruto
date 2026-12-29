package org.glavo.oruto.parity;

import static org.glavo.oruto.parity.GlyphScene.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Compares every mixed glyph pixel on a GPU and the CPU.
@NotNullByDefault
public final class GlyphParity {
    /// No instances.
    private GlyphParity() {}

    /// Checks all channels after sRGB conversion.
    public static void compare(GpuDevice device) {
        var fixture = new GlyphScene();
        byte[] cpu = fixture.cpu(), actual = new byte[cpu.length];
        var resources = new GpuRenderResources(id -> new SceneImageView(fixture.pixels, 1, 1, 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB), fixture::outline, fixture::color);
        int usage = GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.COPY_SRC.mask();
        try (var target = device.createTexture(new GpuTextureDescriptor(W,H,GpuTextureFormat.RGBA8_UNORM,usage,"Fonts"));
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
        System.out.println(device.capabilities().adapterName() + " Color glyphs max=" + max + " MSE=" + mse);
        assertTrue(max <= 3 && mse < 0.1);
    }
}
