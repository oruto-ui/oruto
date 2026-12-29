package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Compares root occlusion with the same draws inside a full-surface clip.
@NotNullByDefault
class OpaqueCoverageTest {
    /// Constant tiles match full per-pixel compositing on partial edges and padded rows.
    @Test
    void uniformPaintStacks() {
        int w = 75, h = 43, stride = w * 4 + 7;
        var bounds = new Rect(0, 0, w, h);
        var clear = Color.srgb(0.59f, 0.29f, 0.85f, 0.37f);
        var renderer = new CpuRenderer();
        byte[] data = new byte[stride * h], reference = new byte[data.length];
        for (boolean covered : new boolean[]{false, true}) {
            var list = DisplayList.record(c -> {
                if (covered) c.fillRect(bounds, WHITE);
                for (int i = 0; i < 5; i++) {
                    c.fillRect(bounds, Brush.solid(Color.srgb(0.07f, i / 6f, 0.39f, 0.31f)));
                }
            });
            var clipped = DisplayList.record(c -> c.withClip(bounds, v -> v.drawDisplayList(list)));
            for (var mode : SceneAlphaMode.values()) {
                for (var order : ScenePixelFormat.values()) {
                    if (!order.hasAlpha() && mode != SceneAlphaMode.OPAQUE) continue;
                    int rowStride = w * order.bytesPerPixel() + 7;
                    byte[] aBytes = new byte[rowStride * h];
                    byte[] bBytes = new byte[rowStride * h];
                    for (var space : new ColorSpace[]{ColorSpace.LINEAR_SRGB, ColorSpace.SRGB}) {
                        if (order == ScenePixelFormat.RGBA16_FLOAT && space == ColorSpace.SRGB) continue;
                        ColorSpace targetSpace = order == ScenePixelFormat.RGBA16_FLOAT
                                ? ColorSpace.EXTENDED_LINEAR_SRGB : space;
                        var a = CpuRenderTarget.of(MemorySegment.ofArray(aBytes), w, h, rowStride, order, mode, targetSpace);
                        var b = CpuRenderTarget.of(MemorySegment.ofArray(bBytes), w, h, rowStride, order, mode, targetSpace);
                        renderer.renderDisplayList(list, clear, 1, a, SceneRenderResources.EMPTY);
                        renderer.renderDisplayList(clipped, clear, 1, b, SceneRenderResources.EMPTY);
                        assertArrayEquals(bBytes, aBytes);
                        assertEquals(0, aBytes[rowStride - 1]);
                    }
                }
            }
        }
    }

    /// Full translucent overlays must preserve the order and rounding of the individual draws.
    @Test
    void planarOverlays() {
        var rect = new Rect(0, 0, 96, 96);
        var gradient = Gradient.linear(0, 0, 96, 80, Color.srgb(0.25f, 0.65f, 1, 0.3f), Color.BLACK);
        for (int n : new int[]{3, 4, 5, 11}) {
            var list = DisplayList.record(c -> {
                c.fillRect(rect, gradient);
                for (int i = 0; i < n; i++)
                    c.fillRect(rect, Brush.solid(Color.srgb(0.3f, i / 11f, 0.5f, (i + 1) / 31f)));
                c.fillRect(new Rect(9, 29, 72, 24), Brush.solid(Color.srgb(0.4f, 0.6f, 0.8f, 0.75f)));
            });
            var split = DisplayList.record(c -> {
                for (int x = 0; x < 96; x += 8) {
                    c.withClip(new Rect(x, 0, 8, 96), v -> v.drawDisplayList(list));
                }
            });
            assertArrayEquals(render(split), render(list));
        }
    }

    /// Open scopes, fractional boundaries and filters must preserve the destination they read.
    @Test
    void nestedDrawsAndPartialTiles() {
        var extent = new Rect(0, 0, 121, 75);
        var renderer = new CpuRenderer();
        byte[] data = new byte[121 * 75 * 4], expected = new byte[data.length];
        for (int i = 0; i < 9; i++) {
            int mode = i;
            var draws = DisplayList.record(c -> {
                c.fillRect(extent, Gradient.linearOklab(0, 0, 121, 75, Color.BLACK, Color.srgb(1, 0, 0)));
                c.withClip(new Rect(4, 2, 100, 60), v ->
                        v.withOpacity(0.4f, q -> q.fillRect(extent, WHITE)));
                switch (mode) {
                    case 0 -> c.fillRect(extent, WHITE);
                    case 1 -> c.fillRoundedRect(RoundedRect.of(0, 0, 121, 75, 16), WHITE);
                    case 2 -> c.withOpacity(0.7f, v -> v.fillRect(extent, WHITE));
                    case 3 -> c.withClip(new Rect(32.3f, 19, 62, 55), v -> v.fillRect(extent, WHITE));
                    case 4 -> c.fillRect(new Rect(32.25f, 0, 80, 75), WHITE);
                    case 5 -> c.fillRect(extent, Gradient.linearOklab(10, 3, 131, 75, Color.WHITE, Color.BLACK));
                    case 6 -> c.fillRoundedRect(RoundedRect.of(0, 0, 121, 75, 8),
                            Gradient.radial(61, 47, 40, Color.WHITE, Color.BLACK));
                    case 7 -> c.fillRect(extent, Gradient.linear(Point.ZERO, new Point(121, 75),
                            List.of(new ColorStop(0, Color.WHITE), new ColorStop(0.5f, Color.TRANSPARENT),
                                    new ColorStop(1, Color.BLACK)), GradientSpread.REFLECT, GradientInterpolation.SRGB));
                    default -> {
                        c.fillRect(new Rect(32, 0, 32, 75), WHITE);
                        c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(34, 0, 42, 42), 13), v -> {});
                    }
                }
                c.withLayer(new LayerSpec(0.75f, BlendMode.MULTIPLY, new Rect(23, 18, 82, 54), 0),
                        v -> v.fillRect(extent, Brush.solid(Color.srgb(0.25f, 0.6f, 0.8f))));
            });
            var wrapped = DisplayList.record(c -> c.withClip(extent, v -> v.drawDisplayList(draws)));
            renderer.renderDisplayList(wrapped, Color.TRANSPARENT, 1,
                    target(MemorySegment.ofArray(expected), 121, 75), SceneRenderResources.EMPTY);
            renderer.renderDisplayList(draws, Color.TRANSPARENT, 1,
                    target(MemorySegment.ofArray(data), 121, 75), SceneRenderResources.EMPTY);
            assertArrayEquals(expected, data, "Mode " + mode);
        }
    }
}
