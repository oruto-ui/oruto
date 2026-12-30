package org.glavo.oruto.gpu.d3d11.tests;
import org.glavo.oruto.core.host.DirectorySystemFontProvider;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.color.*;
import org.glavo.oruto.core.font.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.text.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.parity.CPUParitySuite;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.jetbrains.annotations.NotNullByDefault;

/// Checks all seven scenes against the Windows software adapter.
@NotNullByDefault
class D3D11CPUParityTest extends CPUParitySuite {
    /// WARP is only available on Windows.
    @Override protected int adapterCount() {
        return System.getProperty("os.name").startsWith("Windows") ? 1 : 0;
    }

    /// Returns a new WARP device.
    @Override protected GPUDevice open(int index) {
        return D3D11GPUBackend.createWarp();
    }

    /// Exercises the rotated atlas against CPU coverage at identical quarter-pixel origins.
    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void verticalMongolian() {
        try (var manager = new FontManager(new DirectorySystemFontProvider()); var device = open(0)) {
            var face = org.glavo.oruto.font.FontFace.parse(MemorySegment.ofArray(java.nio.file.Files.readAllBytes(
                    java.nio.file.Path.of(System.getProperty("oruto.mongolianFont",
                            "../../examples/gallery/src/main/resources/org/glavo/oruto/example/gallery/fonts/NotoSansMongolian-Regular.ttf")))));
            var id = manager.registerFace(face);
            var style = TextStyle.builder(FontFallbackChain.of(new FontEntry(id, face)), 32).build();
            var layout = new TextLayoutEngine().layout(TextParagraph.of("ᠮᠣᠩᠭᠣᠯ", style),
                    new TextLayoutConstraints(220, WritingMode.VERTICAL_LR, TextDirection.LTR, TextAlign.START, 0, 64));
            var list = DisplayList.record(canvas -> {
                for (var r : layout.glyphRuns()) {
                    assertEquals(org.glavo.oruto.base.resource.GlyphOrientation.ROTATED_90_CW, r.orientation());
                    for (int i = 0; i < r.glyphCount(); i++) {
                        var single = org.glavo.oruto.base.resource.GlyphRun.of(id, 32, r.orientation(),
                                new int[]{r.glyphId(i)}, new float[]{0}, new float[]{0}, new Rect(-40, -40, 80, 80));
                        canvas.drawGlyphRun(single, Math.round(r.xOffset(i)) + 24,
                                Math.round(r.yOffset(i) * 4) * .25f + 12, Brush.solid(Color.BLACK));
                    }
                }
            });
            var scene = Scene.of(1, new Size(128, 256), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
            byte[] cpu = new byte[128 * 256 * 4], gpu = new byte[cpu.length];
            var target = CPURenderTarget.of(MemorySegment.ofArray(cpu), 128, 256, 512,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
            new CPURenderer().render(scene, target, new SceneRenderResources(key -> null, manager.outlineResolver()));
            int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask();
            try (var tex = device.createTexture(new GPUTextureDescriptor(128, 256, GPUTextureFormat.RGBA8_UNORM, usage, "Vertical"));
                 var renderer = new GPURenderer(device)) {
                renderer.renderToTexture(scene, tex, new GPURenderResources(key -> null, manager.outlineResolver()::emitOutline), null);
                Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
                        .readback(tex, MemorySegment.ofArray(gpu), 512);
            }
            int ink = 0, difference = 0;
            for (int i = 0; i < cpu.length; i += 4) {
                if ((cpu[i] & 255) < 128) ink++;
                difference = Math.max(difference, Math.abs((cpu[i] & 255) - (gpu[i] & 255)));
            }
            assertTrue(ink > 100);
            assertTrue(difference <= 1, "Maximum channel difference " + difference);
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

}
