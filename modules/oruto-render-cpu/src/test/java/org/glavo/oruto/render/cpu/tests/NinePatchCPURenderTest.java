package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import java.util.Map;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.render.cpu.CPUSoftwareRendererProvider;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.NinePatchRepeatMode;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Pixel-exact verification of 9-patch rendering and premultiplied buffer export on {@link CPURenderer}.
@NotNullByDefault
final class NinePatchCPURenderTest {
    /// Builds a 6x6 texture with distinct solid colors in all 9 slices (2px borders, 2px center).
    private static SceneImageView makeTexture() {
        byte[] data = new byte[6 * 6 * 4];
        int[][] colors = {
                {0xFFFF0000, 0xFF00FF00, 0xFF0000FF},
                {0xFFFFFF00, 0xFF808080, 0xFFFF00FF},
                {0xFF00FFFF, 0xFFFFFFFF, 0xFF204060}
        };
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < 6; x++) {
                int argb = colors[y / 2][x / 2];
                int i = (y * 6 + x) * 4;
                data[i] = (byte) (argb >>> 16);
                data[i + 1] = (byte) (argb >>> 8);
                data[i + 2] = (byte) argb;
                data[i + 3] = (byte) (argb >>> 24);
            }
        }
        return new SceneImageView(MemorySegment.ofArray(data), 6, 6, 24,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
    }

    /// Reads one RGBA pixel as `0xAARRGGBB`.
    private static int pixel(byte[] rgba, int width, int x, int y) {
        int i = (y * width + x) * 4;
        return ((rgba[i + 3] & 0xFF) << 24) | ((rgba[i] & 0xFF) << 16)
                | ((rgba[i + 1] & 0xFF) << 8) | (rgba[i + 2] & 0xFF);
    }

    /// Verifies crisp 1:1 corners, single-axis edges, and bleed-free center under both sampling modes.
    @Test void stretchKeepsCornersCrispWithoutBleed() {
        var id = new ImageResourceId(1);
        var view = makeTexture();
        var resources = new SceneRenderResources(key -> key.equals(id) ? view : null, (f, g, s, sink) -> false);
        var patch = NinePatch.of(id, new Size(6, 6), 2);
        for (var sampling : new ImageSampling[]{ImageSampling.NEAREST, ImageSampling.LINEAR}) {
            int w = 18;
            int h = 14;
            var dl = DisplayList.record(c -> c.drawNinePatch(patch, new Rect(0, 0, w, h), sampling, 1f));
            var scene = Scene.of(1, new Size(w, h), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, dl));
            byte[] out = new byte[w * h * 4];
            new CPURenderer(1).render(scene, CPURenderTarget.of(MemorySegment.ofArray(out), w, h, w * 4,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB), resources);

            // Top-left corner stays exact red; center stays exact gray with zero corner bleed.
            assertEquals(0xFFFF0000, pixel(out, w, 0, 0));
            assertEquals(0xFFFF0000, pixel(out, w, 1, 1));
            assertEquals(0xFF0000FF, pixel(out, w, w - 1, 0));
            assertEquals(0xFF00FFFF, pixel(out, w, 0, h - 1));
            assertEquals(0xFF204060, pixel(out, w, w - 1, h - 1));
            assertEquals(0xFF00FF00, pixel(out, w, w / 2, 0));
            assertEquals(0xFFFFFF00, pixel(out, w, 0, h / 2));
            assertEquals(0xFFFF00FF, pixel(out, w, w - 1, h / 2));
            assertEquals(0xFFFFFFFF, pixel(out, w, w / 2, h - 1));
            assertEquals(0xFF808080, pixel(out, w, 2, 2));
            assertEquals(0xFF808080, pixel(out, w, w / 2, h / 2));
            assertEquals(0xFF808080, pixel(out, w, w - 3, h - 3));
        }
    }

    /// Verifies `TILE` mode repeats a checkerboard center pattern accurately.
    @Test void tileRepeatsCheckerboardCenter() {
        byte[] data = new byte[4 * 4 * 4];
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                boolean white = ((x + y) & 1) == 0;
                int c = white ? 255 : 0;
                int i = (y * 4 + x) * 4;
                data[i] = (byte) c;
                data[i + 1] = (byte) c;
                data[i + 2] = (byte) c;
                data[i + 3] = (byte) 255;
            }
        }
        var tex = new SceneImageView(MemorySegment.ofArray(data), 4, 4, 16,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        var id = new ImageResourceId(2);
        var resources = new SceneRenderResources(key -> key.equals(id) ? tex : null, (f, g, s, sink) -> false);
        var patch = NinePatch.of(id, new Size(4, 4), 1)
                .withRepeat(NinePatchRepeatMode.TILE, NinePatchRepeatMode.TILE);
        int w = 10;
        int h = 10;
        var dl = DisplayList.record(c -> c.drawNinePatch(patch, new Rect(0, 0, w, h), ImageSampling.NEAREST, 1f));
        var scene = Scene.of(1, new Size(w, h), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, dl));
        byte[] out = new byte[w * h * 4];
        new CPURenderer(1).render(scene, CPURenderTarget.of(MemorySegment.ofArray(out), w, h, w * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB), resources);

        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int sx = 1 + ((x - 1) % 2);
                int sy = 1 + ((y - 1) % 2);
                int want = ((sx + sy) & 1) == 0 ? 0xFFFFFFFF : 0xFF000000;
                assertEquals(want, pixel(out, w, x, y));
            }
        }
    }

    /// Verifies premultiplied buffer export preserves alpha=0 outside a rounded rectangle.
    @Test void providerRenderToBufferPreservesTransparency() {
        int w = 32;
        int h = 32;
        var dl = DisplayList.record(c -> c.fillRoundedRect(RoundedRect.of(0, 0, w, h, 10f), Brush.solid(Color.srgb(1, 0, 0))));
        var scene = Scene.of(1, new Size(w, h), 1f, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, dl));
        byte[] out = new byte[w * h * 4];
        new CPUSoftwareRendererProvider().renderToBuffer(scene, SceneRenderResources.EMPTY,
                MemorySegment.ofArray(out), w, h, w * 4, SceneAlphaMode.PREMULTIPLIED);

        assertEquals(0, (pixel(out, w, 0, 0) >>> 24) & 0xFF);
        assertEquals(0, (pixel(out, w, w - 1, 0) >>> 24) & 0xFF);
        assertEquals(0, (pixel(out, w, 0, h - 1) >>> 24) & 0xFF);
        assertEquals(255, (pixel(out, w, w / 2, h / 2) >>> 24) & 0xFF);
    }
}
