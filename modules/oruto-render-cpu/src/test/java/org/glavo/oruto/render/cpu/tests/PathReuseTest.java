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

/// Reusing path coverage must preserve geometry, painting and clipping across frames.
@NotNullByDefault
class PathReuseTest {
    /// Two overlapping contours give distinct winding masks.
    private static final Path SHAPE = Path.builder().addCircle(38, 30, 22).addCircle(56, 42, 22).build();

    /// Draws the same geometry with different paints and stroke parameters.
    @Test
    void geometryKeys() {
        var renderer = new CpuRenderer();
        var data = new byte[96 * 96 * 4];
        var dst = target(MemorySegment.ofArray(data), 96, 96);
        var thin = Stroke.width(1);
        var thick = Stroke.width(5).dashed(3, 5);
        for (int i = 0; i < 12; i++) {
            var shift = Affine.translate((i % 3) * 0.25f, 0);
            var rule = (i & 1) == 0 ? FillRule.NON_ZERO : FillRule.EVEN_ODD;
            var stroke = i % 4 < 2 ? thin : thick;
            var paint = Brush.solid(Color.srgb(1, 0, 0, i / 12f));
            var list = DisplayList.record(c -> c.withTransform(shift, v -> {
                v.fillPath(SHAPE, rule, paint);
                v.strokePath(SHAPE, stroke, WHITE);
                v.withClip(SHAPE, rule, t -> t.fillRect(new Rect(1, 0, 35, 81), WHITE));
            }));
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dst, SceneRenderResources.EMPTY);
            assertArrayEquals(render(list), data);
        }
        renderer.trimScratchMemory();
        var list = DisplayList.record(c -> c.fillPath(SHAPE, FillRule.NON_ZERO, WHITE));
        renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dst, SceneRenderResources.EMPTY);
        assertArrayEquals(render(list), data);
    }

    /// Dense, translated curves must retain phase and expose new pixels after a clipped render.
    @Test void denseStrokeWindows() {
        var builder = Path.builder();
        builder.moveTo(0, 42);
        for (int i = 1; i <= 1100; i++) {
            builder.lineTo(i / 12f, 42 + (i % 2 == 0 ? 1 : -1) * (1 + i % 7));
        }
        var path = builder.build();
        var renderer = new CpuRenderer();
        var data = new byte[96 * 96 * 4];
        var dst = target(MemorySegment.ofArray(data), 96, 96);
        for (float dy : new float[]{0, 5, 5.25f, -4.75f, 35, 0}) {
            var list = DisplayList.record(c -> c.withTransform(Affine.translate(0, dy),
                    v -> v.strokePath(path, Stroke.width(1.5f).joinRound(), WHITE)));
            var scene = Scene.of(1, new Size(96, 96), 1, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, list));
            if (dy == 0) renderer.render(scene, dst, SceneRenderResources.EMPTY, new Rect(45, 39, 1, 1));
            renderer.render(scene, dst);
            assertArrayEquals(render(list), data);
        }
    }

    /// A cached partial mask cannot stand in for a subsequent full repaint.
    @Test
    void workWindow() {
        var renderer = new CpuRenderer();
        var data = new byte[96 * 96 * 4];
        var dst = target(MemorySegment.ofArray(data), 96, 96);
        var list = DisplayList.record(c -> c.fillPath(SHAPE, FillRule.EVEN_ODD, WHITE));
        var scene = Scene.of(1, new Size(96, 96), 1, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, list));
        for (int i = 0; i < 2; i++) renderer.render(scene, dst, SceneRenderResources.EMPTY, new Rect(45, 39, 1, 1));
        assertEquals(0, alpha(data, 20, 30));
        renderer.render(scene, dst);
        assertArrayEquals(render(list), data);
    }

    /// Paths in a crowded frame stay valid when unused ranges are reclaimed between frames.
    @Test
    void compactedCoverage() {
        var icon = Path.builder().addRect(new Rect(0, 0, 1.25f, 1.5f)).build();
        var first = positions(icon, 0);
        var second = positions(icon, 1);
        var a = render(first);
        var b = render(second);
        var renderer = new CpuRenderer();
        var pixels = new byte[a.length];
        var dst = target(MemorySegment.ofArray(pixels), 96, 96);
        for (int i = 0; i < 8; i++) {
            boolean initial = i % 4 < 2;
            renderer.renderDisplayList(initial ? first : second, Color.TRANSPARENT, 1, dst, SceneRenderResources.EMPTY);
            assertArrayEquals(initial ? a : b, pixels);
        }
    }

    /// Two grids share even columns, changing the phase of the remaining columns.
    private static DisplayList positions(Path icon, int phase) {
        return DisplayList.record(c -> {
            for (int y = 0; y < 96; y += 2) {
                for (int x = 0; x < 96; x += 2) {
                    float offset = x % 4 == 0 ? 0 : phase * 0.375f;
                    c.withTransform(Affine.translate(x + offset, y), v -> v.fillPath(icon, FillRule.NON_ZERO, WHITE));
                }
            }
        });
    }

    /// Every placement retains its own device-space bounds.
    @Test
    void pressure() {
        var small = Path.builder().addRect(new Rect(0, 0, 2.5f, 2.5f)).build();
        var list = DisplayList.record(c -> {
            for (int i = 0; i < 324; i++) {
                c.withTransform(Affine.translate(i % 18 * 5, i / 18 * 5),
                        v -> v.fillPath(small, FillRule.NON_ZERO, WHITE));
            }
        });
        var data = render(list);
        for (int i = 0; i < 324; i++) assertEquals(255, alpha(data, i % 18 * 5 + 1, i / 18 * 5 + 1));
    }
}
