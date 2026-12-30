package org.glavo.oruto.gpu.d3d11.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.gpu.d3d11.internal.D3D11Device;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import java.lang.foreign.MemorySegment;

@NotNullByDefault
final class DualSourceLcdRenderTest {
    private static boolean stem(FontResourceId id, int glyph, float size, PathSink sink) {
        sink.moveTo(0, -.25f);
        sink.lineTo(0, -8.25f);
        sink.lineTo(3, -8.25f);
        sink.lineTo(3, -.25f);
        sink.closePath();
        return true;
    }

    private static DisplayList tape() {
        var run = GlyphRun.of(new FontResourceId(1), 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        return DisplayList.record(c -> c.drawGlyphRun(run, 4.25f, 12, Brush.solid(Color.WHITE)));
    }

    private static byte[] render(SubpixelLayout order, GlyphHintingMode hint, float scale, Color clear) {
        var renderer = new CPURenderer();
        renderer.configureText(order, hint);
        byte[] bytes = new byte[32*32*4];
        var target = CPURenderTarget.of(MemorySegment.ofArray(bytes), 32, 32, 128,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        renderer.renderDisplayList(tape(), clear, scale, target, new SceneRenderResources(id -> null, DualSourceLcdRenderTest::stem));
        return bytes;
    }

    @Test void warpMatchesCPU() {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var scene = Scene.of(1, new Size(32, 32), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, tape()));
        int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var device = D3D11GPUBackend.createWarp();
             var target = device.createTexture(new GPUTextureDescriptor(32, 32, GPUTextureFormat.RGBA8_UNORM, usage, "LCD"));
             var renderer = new GPURenderer(device)) {
            renderer.configureText(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE);
            renderer.renderToTexture(scene, target, new GPURenderResources(id -> null, DualSourceLcdRenderTest::stem), null);
            var read = java.util.Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));
            byte[] bytes = new byte[32*32*4];
            read.readback(target, MemorySegment.ofArray(bytes), 128);
            assertArrayEquals(render(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE, 1, Color.BLACK), bytes);
            assertEquals(0, D3D11Device.runtimeCompilations());
        }
    }
}
