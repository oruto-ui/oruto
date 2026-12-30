package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.image.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises public rendering entry points against independently known pixel values.
@NotNullByDefault
class CPURendererSceneTest {
    /// Provides opaque red beside transparent black.
    static SceneRenderResources resources() {
        var view = new SceneImageView(MemorySegment.ofArray(new byte[]{-1, 0, 0, -1, 0, 0, 0, 0}),
                2, 1, 8, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        return new SceneRenderResources(id -> view, RenderFixtures::glyph);
    }

    /// Exercises the complete card composition and lossless output path.
    @Test
    void cardsPNG() {
        try (var pixels = PixelBuffer.allocateHeap(96, 48, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            new CPURenderer().render(cards(1), CPURenderTarget.of(pixels.segment(), 96, 48, pixels.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB), resources());
            var registry = ImageCodecRegistry.createDefault();
            byte[] png = registry.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
            try (var decoded = registry.decode(MemorySegment.ofArray(png))) {
                assertEquals(-1L, pixels.segment().mismatch(decoded.segment()));
                byte[] bytes = decoded.segment().toArray(ValueLayout.JAVA_BYTE);
                assertEquals(0, alpha(bytes, 95, 47));
                assertEquals(255, alpha(bytes, 8, 8));
                for (int c = 0; c < 3; c++) assertEquals(255, bytes[(8*96+8)*4+c]&255);
                assertTrue((bytes[(8*96+5)*4]&255) > (bytes[(8*96+38)*4]&255));
                assertTrue(alpha(bytes, 20, 36) > 0);
            }
        }
    }

    /// All Porter-Duff and artistic modes use linear channels.
    @Test
    void modes() {
        var rect = new Rect(0, 0, 4, 4);
        for (var mode : BlendMode.values()) {
            var bytes = render(DisplayList.record(c -> {
                c.fillRect(rect, Brush.solid(Color.linearSRGB(0.75f, 0, 0, 1)));
                c.withLayer(LayerSpec.blend(mode), v -> v.fillRect(rect, Brush.solid(Color.linearSRGB(0.25f, 0, 0, 1))));
            }));
            double expected = switch (mode) {
                case CLEAR, SRC_OUT, DST_OUT -> 0;
                case SRC_OVER, SRC, SRC_IN, SRC_ATOP, DARKEN -> 0.25;
                case DST_OVER, DST_IN, LIGHTEN -> 0.75;
                case PLUS -> 1;
                case MULTIPLY -> 0.1875;
                case SCREEN -> 0.8125;
                case OVERLAY -> 0.625;
            };
            assertEquals(expected*255, bytes[0]&255, 0.51, mode.name());
            assertEquals(expected == 0 ? 0 : 255, alpha(bytes, 0, 0), mode.name());
        }
        var nested = render(DisplayList.record(c -> c.withOpacity(0.5f, v ->
                v.withOpacity(0.5f, o -> o.fillRect(rect, WHITE)))));
        assertEquals(64, alpha(nested, 1, 1));
    }

    /// A sharp step centered on a tile boundary must blur continuously across tiles.
    @Test
    void blur() {
        var data = render(DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 32, 96), Brush.solid(Color.BLACK));
            c.fillRect(new Rect(32, 0, 64, 96), WHITE);
            c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(16, 16, 32, 32), 6), v -> {});
        }));
        int l = data[(96*24+31)*4]&255, r = data[(96*24+32)*4]&255;
        assertTrue(0 < l && l < r && r < 255);
        assertEquals(255, l+r, 1);
        assertEquals(0, data[31*4]);
        assertEquals(255, data[32*4]&255);
    }

    /// Bilinear filtering preserves straight red even beside transparent texels.
    @Test
    void imagesAndGlyphs() {
        var list = DisplayList.record(c -> {
            c.drawImage(IMAGE, new Rect(0, 0, 3, 1), null, ImageSampling.LINEAR, 1);
            c.drawImage(IMAGE, new Rect(0, 1, 3, 1), new Rect(0, 0, 1, 1), ImageSampling.NEAREST, 0.5f);
            for (var orientation : GlyphOrientation.values()) {
                var run = GlyphRun.of(FONT, 10, orientation, new int[]{1}, new float[]{1}, new float[]{1},
                        new Rect(-7, 0, 10, 7));
                c.drawGlyphRun(run, 10, 10, WHITE);
            }
        });
        try (var buffer = PixelBuffer.allocateOffHeap(96, 24, 400, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.LINEAR_SRGB)) {
            var target = CPURenderTarget.of(buffer.segment(), 96, 24, 400, ScenePixelFormat.RGBA8_UNORM,
                    SceneAlphaMode.STRAIGHT, ColorSpace.LINEAR_SRGB);
            new CPURenderer().renderDisplayList(list, Color.TRANSPARENT, 1, target, resources());
            byte[] data = buffer.segment().toArray(ValueLayout.JAVA_BYTE);
            assertEquals(255, data[4]&255);
            assertEquals(128, data[7]&255);
            assertEquals(0, data[11]);
            assertEquals(128, data[411]&255);
            assertEquals(255, data[400*16+12*4+3]&255);
            assertEquals(255, data[400*12+5*4+3]&255);
            assertEquals(0, data[400*16+5*4+3]);
            assertEquals(0, data[399]);
        }
        assertEquals(0, alpha(render(list), 0, 0));
    }

    /// Rejects invalid borrowed spans and keeps row padding unchanged.
    @Test
    void targetLayout() {
        var segment = MemorySegment.ofArray(new byte[16]);
        assertThrows(IllegalArgumentException.class, () -> target(segment.asReadOnly(), 1, 1));
        assertThrows(IllegalArgumentException.class, () -> target(segment, 3, 2));
        assertThrows(IllegalArgumentException.class, () -> target(segment, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> CPURenderTarget.of(segment, 2, 1, 7,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB));
        var dest = CPURenderTarget.of(segment, 1, 2, 8, ScenePixelFormat.BGRA8_UNORM,
                SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        var renderer = new CPURenderer();
        renderer.renderDisplayList(DisplayList.EMPTY, Color.srgb(1, 0, 0, 0.5f), 1, dest, SceneRenderResources.EMPTY);
        assertArrayEquals(new byte[]{0, 0, -128, -128, 0, 0, 0, 0, 0, 0, -128, -128, 0, 0, 0, 0},
                segment.toArray(ValueLayout.JAVA_BYTE));
        var view = new SceneImageView(segment, 1, 2, 8, ScenePixelFormat.BGRA8_UNORM,
                SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        assertTrue(view.segment().isReadOnly());
        var out = MemorySegment.ofArray(new byte[4]);
        renderer.renderDisplayList(DisplayList.record(c -> c.drawImage(IMAGE, new Rect(0, 0, 1, 1))),
                Color.TRANSPARENT, 1, target(out, 1, 1), new SceneRenderResources(id -> view, SceneRenderResources.EMPTY.glyphs()));
        assertArrayEquals(new byte[]{-1, 0, 0, -128}, out.toArray(ValueLayout.JAVA_BYTE));
    }

    /// A degenerate clip must not expose coverage retained from a previous frame.
    @Test
    void singularClipClearsNoPixels() {
        var renderer = new CPURenderer();
        var output = MemorySegment.ofArray(new byte[64 * 32 * 4]);
        var target = target(output, 64, 32);
        var prime = DisplayList.record(c -> c.withClip(new Rect(0, 0, 64, 32), v -> {}));
        var transform = new Affine(0, 0, 10.5f, 0, 1, 0);
        var layer = new LayerSpec(1, BlendMode.CLEAR, new Rect(1, 1, 10, 10), 0);
        var list = DisplayList.record(c -> {
            c.withTransform(transform, v -> v.withLayer(layer, l -> {}));
            c.fillRect(new Rect(0, 0, 1, 1), WHITE);
        });
        renderer.renderDisplayList(prime, Color.BLACK, 1, target, SceneRenderResources.EMPTY);
        renderer.renderDisplayList(list, Color.BLACK, 1, target, SceneRenderResources.EMPTY);
        assertEquals(255, output.get(ValueLayout.JAVA_BYTE, 0) & 255);
        for (long offset = 3; offset < output.byteSize(); offset += 4) {
            assertEquals(255, output.get(ValueLayout.JAVA_BYTE, offset) & 255);
        }
    }

    /// Fractional scrolling survives cancellation with large leaf offsets.
    @Test
    void scroll() {
        var leaf = new DisplayListNode(2, new Point(20_000_002, 0), DisplayList.record(c ->
                c.fillRect(new Rect(0, 0, 4, 4), WHITE)));
        var node = new ScrollNode(1, new Rect(10, 0, 10, 10), 20_000_000.5, 0, leaf);
        byte[] data = new byte[96*10*4];
        new CPURenderer().render(Scene.of(1, new Size(96, 10), 1, Color.TRANSPARENT, node),
                target(MemorySegment.ofArray(data), 96, 10));
        assertEquals(128, alpha(data, 11, 0));
        assertEquals(255, alpha(data, 12, 0));
        assertEquals(128, alpha(data, 15, 0));
    }

    /// The viewport, clipped shadow and blurred panel straddle several tiles.
    private static Scene frame(int index) {
        var box = RoundedRect.of(0, 0, 36, 28, 5);
        var card = DisplayList.record(c -> {
            c.drawShadow(box, Shadow.outer(2, 4, 3, Color.BLACK));
            c.fillRoundedRect(box, Brush.solid(index == 0 ? Color.WHITE : Color.srgb(1, 0, 0)));
        });
        var leaf = new DisplayListNode(2, new Point(20+index*13, 12), card);
        var scroll = new ScrollNode(3, new Rect(16, 4, 72, 54), index*4.5, 0, leaf);
        var panel = new LayerNode(4, new LayerSpec(1, BlendMode.SRC_OVER, new Rect(32, 0, 84, 64), 7),
                new DisplayListNode(5, Point.ZERO, DisplayList.EMPTY));
        return Scene.of(index, new Size(192, 96), 1.5f, Color.srgb(0, 0, 1), new GroupNode(1, List.of(scroll, panel)));
    }

    /// Only the changed tile region may be redrawn and its result must equal a fresh frame.
    @Test
    void partialDamage() {
        var previous = frame(0);
        var current = frame(1);
        var damage = SceneDamage.computeDamage(previous, current);
        assertTrue(!damage.isEmpty() && damage.width() < 120);
        var data = MemorySegment.ofArray(new byte[288*144*4]);
        var other = MemorySegment.ofArray(new byte[288*144*4]);
        var renderer = new CPURenderer();
        var dest = target(data, 288, 144);
        renderer.render(previous, dest);
        renderer.render(current, target(other, 288, 144));
        assertNotEquals(-1L, data.mismatch(other));
        renderer.render(current, dest, SceneRenderResources.EMPTY, damage);
        assertEquals(-1L, data.mismatch(other));
        data.set(ValueLayout.JAVA_BYTE, data.byteSize()-1,(byte) 7);
        renderer.render(current, dest, SceneRenderResources.EMPTY, damage);
        assertEquals(7, data.get(ValueLayout.JAVA_BYTE, data.byteSize()-1));
        renderer.trimScratchMemory();
        renderer.render(previous, dest, SceneRenderResources.EMPTY, Rect.EMPTY);
        assertEquals(data.byteSize()-1, data.mismatch(other));
    }

    /// Rotated analytic boxes use the same contours as explicit paths.
    @Test
    void rotated() {
        var box = RoundedRect.of(12, 12, 32, 24, 7);
        var path = Path.builder().addRoundedRect(box).build();
        var rotate = Affine.rotate(0.25f);
        assertArrayEquals(render(DisplayList.record(c -> c.withTransform(rotate, v -> v.fillRoundedRect(box, WHITE)))),
                render(DisplayList.record(c -> c.withTransform(rotate, v -> v.fillPath(path, FillRule.NON_ZERO, WHITE)))));
    }
}
