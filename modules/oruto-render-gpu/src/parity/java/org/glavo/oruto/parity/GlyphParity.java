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
    public static void compare(GPUDevice device) {
        var fixture = new GlyphScene();
        byte[] cpu = fixture.cpu(), actual = new byte[cpu.length];
        var resources = new GPURenderResources(id -> new SceneImageView(fixture.pixels, 1, 1, 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB), fixture::outline, fixture::color);
        int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var target = device.createTexture(new GPUTextureDescriptor(W,H,GPUTextureFormat.RGBA8_UNORM,usage,"Fonts"));
             var renderer = new GPURenderer(device)) {
            renderer.renderToTexture(fixture.scene,target,resources,null);
            Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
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
