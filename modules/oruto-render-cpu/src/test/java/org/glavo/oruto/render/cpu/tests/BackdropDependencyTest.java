package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Compares tiled backdrop sampling with a padded reference and full-scene replacements.
@NotNullByDefault
class BackdropDependencyTest {
    /// Non-aligned dimensions exercise the short final column and row.
    private static final int WIDTH = 141, HEIGHT = 77;

    /// Unmasked source-over agrees with an explicit full-coverage mask, including blurred alpha.
    @Test
    void fullCoverageLayers() {
        var rect = new Rect(0, 0, 96, 96);
        var mask = Path.builder().addRect(rect).build();
        for (float radius : new float[]{0, 8}) {
            for (float opacity : new float[]{0, 0.375f, 1}) {
                var list = DisplayList.record(c -> {
                    c.fillRect(rect, Gradient.linear(0, 0, 96, 96, Color.WHITE, Color.TRANSPARENT));
                    c.withLayer(new LayerSpec(opacity, BlendMode.SRC_OVER, null, radius), v ->
                            v.withOpacity(0.75f, b -> b.fillRect(new Rect(11, 14, 72, 67), Brush.solid(Color.BLACK))));
                });
                var masked = DisplayList.record(c -> c.withClip(mask, FillRule.NON_ZERO, v -> v.drawDisplayList(list)));
                assertArrayEquals(render(masked), render(list));
            }
        }
    }

    /// A background change reaches an overlapping pair of lenses through an isolated blur.
    private static Scene scene(boolean mark, boolean reference) {
        var list = DisplayList.record(c -> {
            for (int x = 0; x < WIDTH; x += 5) {
                c.fillRect(new Rect(x, 0, 2, HEIGHT), Brush.solid(Color.srgb(0.1f, 0.2f, 0.9f)));
            }
            if (mark) c.fillRect(new Rect(58, 18, 6, 33), Brush.solid(Color.srgb(1, 0, 0)));
            c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(64, 8, 44, 59), 8), v -> {
                v.drawOpticalGlass(RoundedRect.of(58, 21, 43, 32, 7),
                        OpticalGlassSpec.liquid(5, 7, 1.8f, 0.5f, Color.TRANSPARENT));
            });
            c.drawOpticalGlass(RoundedRect.of(72, 17, 53, 43, 5),
                    OpticalGlassSpec.liquid(7.5f, 3.5f, 2, 0, Color.TRANSPARENT));
            c.withClip(new Rect(12, 2, 11, 34), v ->
                    v.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, null, 5), u -> {}));
            if (reference) {
                // With an opaque destination this requests the entire framebuffer without changing it.
                c.withLayer(new LayerSpec(1, BlendMode.DST_OVER, null, WIDTH), v -> {});
            }
        });
        return Scene.of(mark ? 2 : 1, new Size(WIDTH, HEIGHT), 1, Color.WHITE,
                new DisplayListNode(1, Point.ZERO, list));
    }

    /// A fractional filter offset can round to an adjacent byte when the scratch origin changes.
    @Test
    void matchesFullBackdrop() {
        var renderer = new CpuRenderer();
        byte[] expected = new byte[WIDTH * HEIGHT * 4], actual = new byte[expected.length];
        renderer.render(scene(true, true), target(MemorySegment.ofArray(expected), WIDTH, HEIGHT));
        renderer.render(scene(true, false), target(MemorySegment.ofArray(actual), WIDTH, HEIGHT));
        for (int i = 0; i < actual.length; i++) {
            if (Math.abs((expected[i] & 255) - (actual[i] & 255)) > 1)
                fail("Backdrop mismatch at " + (i / 4 % WIDTH) + ", " + (i / 4 / WIDTH));
        }
    }

    /// Updating the background repaints later dependent tiles, including when removing the mark.
    @Test
    void propagatesPartialUpdates() {
        var renderer = new CpuRenderer();
        byte[] clean = new byte[WIDTH * HEIGHT * 4], marked = new byte[clean.length];
        renderer.render(scene(false, false), target(MemorySegment.ofArray(clean), WIDTH, HEIGHT));
        renderer.render(scene(true, false), target(MemorySegment.ofArray(marked), WIDTH, HEIGHT));
        int p = (30 * WIDTH + 65) * 4;
        assertNotEquals(clean[p], marked[p]);
        byte[] retained = clean.clone();
        var output = target(MemorySegment.ofArray(retained), WIDTH, HEIGHT);
        var damage = new Rect(58, 18, 6, 33);
        renderer.render(scene(true, false), output, SceneRenderResources.EMPTY, damage);
        assertArrayEquals(marked, retained);
        renderer.render(scene(false, false), output, SceneRenderResources.EMPTY, damage);
        assertArrayEquals(clean, retained);
    }

    /// A filter rectangle spans several shared work regions with different origins in partial frames.
    @Test
    void sharedFilterRegions() {
        int w = 307, h = 163;
        var list = DisplayList.record(c -> {
            for (int x = 0; x < w; x += 7)
                c.fillRect(new Rect(x, 0, 4, h), Brush.solid(Color.srgb((x % 41) / 41f, 0.6f, 0.8f)));
            c.withLayer(new LayerSpec(0.85f, BlendMode.SRC_OVER, new Rect(21, 16, 278, 144), 17), v -> {
                v.withClip(RoundedRect.of(61, 40, 171, 91, 6), q -> q.fillRect(new Rect(44, 83, 243, 7), WHITE));
            });
            c.drawOpticalGlass(RoundedRect.of(73, 33, 233, 124, 5),
                    OpticalGlassSpec.liquid(5, 12, 3, 0.3f, Color.TRANSPARENT));
        });
        var scene = Scene.of(1, new Size(w, h), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
        var renderer = new CpuRenderer();
        byte[] full = new byte[w * h * 4], partial = new byte[full.length];
        renderer.render(scene, target(MemorySegment.ofArray(full), w, h));
        var output = target(MemorySegment.ofArray(partial), w, h);
        for (int y = h - 1; y >= 0; y -= 32) {
            for (int x = w - 1; x >= 0; x -= 32)
                renderer.render(scene, output, SceneRenderResources.EMPTY, new Rect(x, y, 1, 1));
        }
        for (int i = 0; i < full.length; i++)
            assertEquals(full[i] & 255, partial[i] & 255, 1);
    }

    /// Many separated filters and row-sized updates must sample the same neighboring commands.
    @Test
    void disjointFilterRows() {
        int w = 319, h = 253;
        var list = DisplayList.record(c -> {
            for (int x = 0; x < w; x += 64) {
                c.fillRect(new Rect(x + 27, 0, 5, h), WHITE);
                c.fillRect(new Rect(x + 46, 0, 3, h), WHITE);
            }
            for (int y = 34; y < h; y += 64) {
                for (int x = 34; x < w; x += 64) {
                    c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(x, y, 24, 21), 8), v -> {});
                }
            }
        });
        var scene = Scene.of(1, new Size(w, h), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
        var renderer = new CpuRenderer(4);
        byte[] full = new byte[w * h * 4], rows = new byte[full.length];
        var output = target(MemorySegment.ofArray(rows), w, h);
        renderer.render(scene, target(MemorySegment.ofArray(full), w, h));
        assertNotEquals(0, full[(40 * w + 34) * 4]);
        for (int y = 0; y < h; y += 64) {
            renderer.render(scene, output, SceneRenderResources.EMPTY, new Rect(0, y, w, 64));
        }
        assertArrayEquals(full, rows);
        renderer.renderDisplayList(DisplayList.EMPTY, Color.TRANSPARENT, 1, output, SceneRenderResources.EMPTY);
        assertArrayEquals(new byte[rows.length], rows);
        renderer.render(scene, output);
        assertArrayEquals(full, rows);
    }

    /// A later lens or blur may read its predecessor outside the tile's output area.
    @Test
    void stackedFiltersPreserveSamplingMargins() {
        int w = 253, h = 155;
        var renderer = new CpuRenderer(4);
        for (int variant = 0; variant < 2; variant++) {
            boolean lens = variant == 0;
            var list = DisplayList.record(c -> {
                for (int x = 0; x < w; x += 9) c.fillRect(new Rect(x, 0, 4, h), WHITE);
                c.drawOpticalGlass(RoundedRect.of(11, 4, 221, 140, 18),
                        OpticalGlassSpec.liquid(0, 10, 2, 0.7f, Color.srgb(0, 0, 1, 0.15f)));
                if (lens) {
                    c.drawOpticalGlass(RoundedRect.of(70, 31, 131, 97, 21),
                            OpticalGlassSpec.liquid(0, 16, 3, 0.3f, Color.TRANSPARENT));
                } else {
                    c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(43, 21, 155, 110), 19), v -> {});
                }
            });
            var reference = DisplayList.record(c -> {
                c.drawDisplayList(list);
                c.withLayer(new LayerSpec(1, BlendMode.DST_OVER, null, w), v -> {});
            });
            var a = new byte[w * h * 4];
            var b = new byte[a.length];
            renderer.renderDisplayList(reference, Color.BLACK, 1, target(MemorySegment.ofArray(a), w, h),
                    SceneRenderResources.EMPTY);
            renderer.renderDisplayList(list, Color.BLACK, 1, target(MemorySegment.ofArray(b), w, h),
                    SceneRenderResources.EMPTY);
            for (int i = 0; i < a.length; i++) assertEquals(a[i] & 255, b[i] & 255, 1);
        }
    }

    /// Large kernels on a narrow render target replicate both edges, including one-pixel axes.
    @Test
    void wideKernelOnNarrowSurface() {
        for (int width : new int[]{1, 5}) {
            for (int height : new int[]{1, 3}) {
                var list = DisplayList.record(c -> {
                    c.fillRect(new Rect(0, 0, 1, 1), WHITE);
                    c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, null, 24), v -> {});
                });
                var data = new byte[width * height * 4];
                new CpuRenderer().renderDisplayList(list, Color.BLACK, 1, target(MemorySegment.ofArray(data), width, height),
                        SceneRenderResources.EMPTY);
                int radius = Math.max(width, height);
                double[] x = impulse(width, radius), y = impulse(height, radius);
                for (int j = 0; j < height; j++) {
                    for (int i = 0; i < width; i++) {
                        assertEquals(Math.round(255 * x[i] * y[j]), data[(j * width + i) * 4] & 255, 1);
                    }
                }
            }
        }
    }

    /// Direct convolution reference for a unit impulse on the first sample.
    private static double[] impulse(int n, int radius) {
        var values = new double[n];
        values[0] = 1;
        for (int pass = 0; pass < 3; pass++) {
            var next = new double[n];
            for (int i = 0; i < n; i++) {
                for (int k = -radius; k <= radius; k++) next[i] += values[Math.clamp(i + k, 0, n - 1)];
                next[i] /= 2 * radius + 1;
            }
            values = next;
        }
        return values;
    }

    /// Distant filters must not enlarge an unrelated tile or leak margins into the next frame.
    @Test
    void leavesUnrelatedTilesUntouched() {
        var renderer = new CpuRenderer();
        var list = DisplayList.record(c -> {
            c.drawOpticalGlass(RoundedRect.of(92, 5, 40, 30, 8),
                    OpticalGlassSpec.liquid(6, 14, 6, 0.4f, Color.TRANSPARENT));
            c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(102, 46, 37, 29), 20), v -> {});
        });
        byte[] data = new byte[WIDTH * HEIGHT * 4];
        var output = target(MemorySegment.ofArray(data), WIDTH, HEIGHT);
        var scene = Scene.of(1, new Size(WIDTH, HEIGHT), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
        renderer.render(scene, output, SceneRenderResources.EMPTY, new Rect(31, 31, 1, 1));
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                assertEquals(x < 32 && y < 32 ? 255 : 0, data[(y * WIDTH + x) * 4 + 3] & 255);
            }
        }
    }
}
