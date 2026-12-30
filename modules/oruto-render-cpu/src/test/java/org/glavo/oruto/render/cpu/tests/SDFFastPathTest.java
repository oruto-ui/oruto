package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Compares scalar distance coverage, strip integration and linear-light paint.
@NotNullByDefault
class SDFFastPathTest {
    /// The two AA models agree in area and differ only at boundary pixels.
    @Test
    void rounded() {
        var box = RoundedRect.of(12, 12, 64, 48, 10);
        var path = Path.builder().addRoundedRect(box).build();
        byte[] a = render(DisplayList.record(c -> c.fillRoundedRect(box, WHITE)));
        byte[] b = render(DisplayList.record(c -> c.fillPath(path, FillRule.NON_ZERO, WHITE)));
        int max = 0, sum = 0;
        for (int i = 3; i < a.length; i += 4) {
            int diff = (a[i]&255)-(b[i]&255);
            max = Math.max(max, Math.abs(diff));
            sum += diff;
        }
        assertTrue(max <= 2,"Maximum AA difference " + max + ", area delta " + sum/255.0);
        assertEquals(0, sum/255.0, 1);
        var edge = render(DisplayList.record(c -> c.strokeRoundedRect(box, 4, WHITE)));
        for (int x = 8; x < 16; x++) assertEquals(x >= 10 && x < 14 ? 255 : 0, alpha(edge, x, 30));
    }

    /// Compare analytic row spans with narrow clips that force boundary evaluation.
    @Test
    void partialTileSpans() {
        var box = new RoundedRect(new Rect(6.25f, 5.5f, 83.25f, 68.75f),
                new CornerRadii(48, 7.5f, 15.25f, 13));
        var paint = Gradient.linearOklab(4, 2, 92, 80, Color.BLACK, Color.WHITE);
        for (float scale : new float[]{1, 0.85f, -1}) {
            var list = DisplayList.record(c -> c.withTransform(
                    new Affine(scale, 0, scale < 0 ? 96 : 0, 0, Math.abs(scale), 2), v -> {
                        v.fillRoundedRect(box, paint);
                        v.strokeRoundedRect(box, 2.75f, WHITE);
                    }));
            var clipped = DisplayList.record(c -> {
                for (int x = 0; x < 96; x += 6)
                    c.withClip(new Rect(x, 0, 6, 96), v -> v.drawDisplayList(list));
            });
            assertArrayEquals(render(clipped), render(list));
        }
    }

    /// Axis-aligned ramps reuse one row or one column without changing gradient coordinates.
    @Test
    void constantGradientAxes() {
        @Unmodifiable List<ColorStop> stops = List.of(new ColorStop(0, Color.BLACK), new ColorStop(1, Color.WHITE));
        for (var spread : GradientSpread.values()) {
            for (var end : List.of(Point.ZERO, new Point(24, 0), new Point(0, -17))) {
                var paint = Gradient.linear(Point.ZERO, end, stops, spread, GradientInterpolation.OKLAB);
                var rect = new Rect(3, 5, 89, 63);
                var list = DisplayList.record(c -> c.fillRect(rect, paint));
                var reference = DisplayList.record(c -> c.fillPath(Path.builder().addRect(rect).build(),
                        FillRule.NON_ZERO, paint));
                assertArrayEquals(render(reference), render(list));
            }
        }
    }

    /// A translucent ramp must blend each row with its own destination even when samples repeat.
    @Test
    void translucentGradientAxes() {
        @Unmodifiable List<ColorStop> stops = List.of(new ColorStop(0, Color.TRANSPARENT), new ColorStop(0.5f, Color.WHITE),
                new ColorStop(1, Color.srgb(0.25f, 0.8f, 0.7f, 0.35f)));
        var area = new Rect(2, 7, 89, 86);
        var backdrop = Gradient.linear(0, 0, 96, 96, Color.BLACK, Color.TRANSPARENT);
        var reverse = new Affine(-1, 0, 96, 0, -1, 96);
        for (var spread : GradientSpread.values()) {
            for (var end : List.of(Point.ZERO, new Point(24, 0), new Point(0, -17))) {
                var paint = Gradient.linear(Point.ZERO, end, stops, spread, GradientInterpolation.OKLAB);
                var list = DisplayList.record(c -> {
                    c.fillRect(area, backdrop);
                    c.withTransform(reverse, v -> v.fillRect(area, paint));
                });
                var clipped = DisplayList.record(c -> {
                    for (int x = 0; x < 96; x += 8)
                        c.withClip(new Rect(x, 0, 8, 96), v -> v.drawDisplayList(list));
                });
                assertArrayEquals(render(clipped), render(list));
            }
        }
    }

    /// Incremental rows must resolve repeated seams and hard-stop ties like the direct projection.
    @Test
    void steppedGradientBoundaries() {
        @Unmodifiable List<ColorStop> stops = List.of(new ColorStop(0, Color.BLACK), new ColorStop(0.5f, Color.WHITE),
                new ColorStop(0.5f, Color.BLACK), new ColorStop(1, Color.WHITE));
        var rect = new Rect(0, 0, 96, 96);
        var reference = Path.builder().addRect(rect).build();
        for (var spread : GradientSpread.values()) {
            for (var end : List.of(new Point(9, 9), new Point(-8, 0), new Point(0.001f, 0.002f),
                    new Point(40, 30), new Point(1024, 0))) {
                var paint = Gradient.linear(Point.ZERO, end, stops, spread, GradientInterpolation.LINEAR_SRGB);
                var list = DisplayList.record(c -> c.fillRect(rect, paint));
                var path = DisplayList.record(c -> c.fillPath(reference, FillRule.NON_ZERO, paint));
                assertArrayEquals(render(path), render(list));
            }
        }
    }

    /// Stepped rows preserve premultiplied alpha and partial clip coverage at gradient seams.
    @Test
    void translucentGradientBoundaries() {
        @Unmodifiable List<ColorStop> stops = List.of(new ColorStop(0, Color.TRANSPARENT), new ColorStop(0.5f, Color.WHITE),
                new ColorStop(0.5f, Color.BLACK), new ColorStop(1, Color.srgb(1, 0, 0, 0.4f)));
        var area = new Rect(0, 0, 96, 96);
        var clip = RoundedRect.of(3.5f, 1.25f, 92, 86, 22);
        var path = Path.builder().addRect(area).build();
        for (var spread : GradientSpread.values()) {
            for (var end : List.of(new Point(-9, 9), new Point(1024, 1024), new Point(0.001f, 0.002f))) {
                var paint = Gradient.linear(Point.ZERO, end, stops, spread, GradientInterpolation.LINEAR_SRGB);
                var list = DisplayList.record(c -> c.withClip(clip, v -> v.fillRect(area, paint)));
                var reference = DisplayList.record(c -> c.withClip(clip, v -> v.fillPath(path, FillRule.NON_ZERO, paint)));
                assertArrayEquals(render(reference), render(list));
            }
        }
    }

    /// Thin borders retain their coverage when both edges fall inside one pixel.
    @Test
    void subpixelBorders() {
        var box = RoundedRect.of(10.5f, 5.5f, 20, 20, 3);
        for (float width : new float[]{0.125f, 0.25f, 0.5f, 1f}) {
            var direct = render(DisplayList.record(c -> c.strokeRoundedRect(box, width, WHITE)));
            var skew = render(DisplayList.record(c -> c.withTransform(Affine.skew(1e-6f, 0),
                    v -> v.strokeRoundedRect(box, width, WHITE))));
            for (byte[] data : new byte[][]{direct, skew}) {
                assertEquals(Math.round(255 * width), alpha(data, 10, 15), 1);
                assertEquals(Math.round(255 * width), alpha(data, 20, 5), 1);
                assertEquals(0, alpha(data, 20, 15));
            }
        }
    }

    /// Shadows respect the original silhouette even at partial card opacity.
    @Test
    void shadows() {
        var box = RoundedRect.of(20, 20, 40, 40, 5);
        var outer = render(DisplayList.record(c -> {
            c.drawShadow(box, Shadow.outer(0, 0, 6, Color.BLACK));
            c.fillRoundedRect(box, Brush.solid(Color.srgb(1, 1, 1, 0.5f)));
        }));
        assertEquals(128, alpha(outer, 20, 40));
        assertTrue(alpha(outer, 19, 40) > 0);
        for (int i = 1; i < 20; i++) assertTrue(alpha(outer, i, 40) >= alpha(outer, i-1, 40));
        var inner = render(DisplayList.record(c -> c.drawShadow(box, Shadow.inset(0, 0, 4, 2, Color.BLACK))));
        assertEquals(0, alpha(inner, 19, 40));
        assertTrue(alpha(inner, 20, 40) > alpha(inner, 30, 40));
        var sharp = render(DisplayList.record(c -> c.drawShadow(box, Shadow.outer(4, 0, 0, Color.BLACK))));
        assertEquals(255, alpha(sharp, 63, 40));
        assertEquals(0, alpha(sharp, 64, 40));
    }

    /// Distinguishes all interpolation spaces and spread policies at pixel centers.
    @Test
    void gradients() {
        @Unmodifiable List<ColorStop> stops = List.of(new ColorStop(0, Color.BLACK), new ColorStop(1, Color.WHITE));
        for (var mode : GradientInterpolation.values()) {
            int mid = switch (mode) {
                case SRGB -> 55;
                case LINEAR_SRGB -> 128;
                case OKLAB -> 32;
            };
            for (var spread : GradientSpread.values()) {
                for (var paint : List.<Brush>of(Gradient.linear(new Point(0.5f, 0), new Point(8.5f, 0), stops, spread, mode),
                        Gradient.radial(new Point(0.5f, 0.5f), 8, stops, spread, mode))) {
                    var data = render(DisplayList.record(c -> c.fillRect(new Rect(0, 0, 32, 1), paint)));
                    assertEquals(mid, data[16]&255, 1);
                    assertEquals(spread == GradientSpread.CLAMP ? 255 : mid, data[48]&255, 1);
                    assertEquals(spread == GradientSpread.REPEAT ? 0 : 255, data[32]&255, 1);
                }
            }
        }
    }

    /// Hard edges select the last stop at the exact offset and transparent stops contribute no tint.
    @Test
    void gradientBoundaries() {
        var red = Color.srgb(1, 0, 0);
        var blue = Color.srgb(0, 0, 1);
        @Unmodifiable List<ColorStop> stops = List.of(new ColorStop(0.25f, red), new ColorStop(0.5f, red),
                new ColorStop(0.5f, blue), new ColorStop(0.75f, Color.srgb(1, 0, 0, 0)));
        for (var mode : GradientInterpolation.values()) {
            var gradient = Gradient.linear(new Point(0.5f, 0), new Point(64.5f, 0), stops, GradientSpread.CLAMP, mode);
            var data = render(DisplayList.record(c -> c.fillRect(new Rect(0, 0, 80, 1), gradient)));
            assertEquals(255, data[0] & 255);
            assertEquals(255, data[31 * 4] & 255);
            assertEquals(255, data[32 * 4 + 2] & 255);
            assertEquals(0, data[40 * 4] & 255);
            assertEquals(255, data[40 * 4 + 2] & 255);
            assertEquals(128, alpha(data, 40, 0));
            assertEquals(0, alpha(data, 48, 0));
            assertEquals(0, alpha(data, 79, 0));
        }
    }

    /// Shared paint slots can split and rejoin across consecutive frames.
    @Test
    void reusedPaints() {
        var gradient = Gradient.linear(0, 0, 96, 0, Color.BLACK, Color.WHITE);
        var other = Gradient.linearOklab(0, 0, 96, 0, Color.WHITE, Color.srgb(1, 0, 0));
        var solid = Brush.solid(Color.srgb(0, 1, 0));
        var renderer = new CPURenderer();
        var data = new byte[96 * 96 * 4];
        var target = target(MemorySegment.ofArray(data), 96, 96);
        for (int n : new int[]{1, 2, 3, 1, 3}) {
            var list = DisplayList.record(c -> {
                for (int x = 0; x < 96; x++) {
                    Brush paint = switch (x % n) {
                        case 0 -> gradient;
                        case 1 -> solid;
                        default -> other;
                    };
                    c.fillRect(new Rect(x, 0, 1, 96), paint);
                }
            });
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, target, SceneRenderResources.EMPTY);
            assertArrayEquals(render(list), data);
        }
    }

    /// Rendering many distinct ramps in one frame must not overwrite an earlier active ramp.
    @Test
    void concurrentRamps() {
        var list = DisplayList.record(c -> {
            for (int x = 0; x < 96; x++) {
                var color = Color.linearSRGB(x / 255f, 0, 0, 1);
                @Unmodifiable List<ColorStop> stops = List.of(new ColorStop(0, color), new ColorStop(1, Color.WHITE));
                c.fillRect(new Rect(x, 0, 1, 1), Gradient.linear(new Point(x + 0.5f, 0),
                        new Point(x + 1, 0), stops, GradientSpread.CLAMP, GradientInterpolation.LINEAR_SRGB));
            }
        });
        var pixels = render(list);
        for (int x = 0; x < 96; x++) assertEquals(x, pixels[x * 4] & 255);
    }

    /// Asymmetric large radii must respect the maximum of edge and all corner-quadrant signed distances.
    @Test
    void asymmetricLargeCornerRadii() {
        var box = RoundedRect.of(new Rect(0, 0, 80, 80), new CornerRadii(75, 0, 75, 0));
        byte[] img = render(DisplayList.record(c -> c.fillRoundedRect(box, WHITE)));
        assertEquals(0, alpha(img, 12, 12));
        assertEquals(0, alpha(img, 68, 68));
        assertEquals(255, alpha(img, 40, 40));
    }
}
