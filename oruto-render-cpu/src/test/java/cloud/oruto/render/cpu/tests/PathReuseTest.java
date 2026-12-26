package cloud.oruto.render.cpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.render.cpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static cloud.oruto.render.cpu.tests.RenderFixtures.*;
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
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dst, RenderResources.EMPTY);
            assertArrayEquals(render(list), data);
        }
        renderer.trimScratchMemory();
        var list = DisplayList.record(c -> c.fillPath(SHAPE, FillRule.NON_ZERO, WHITE));
        renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dst, RenderResources.EMPTY);
        assertArrayEquals(render(list), data);
    }

    /// A cached partial mask cannot stand in for a subsequent full repaint.
    @Test
    void workWindow() {
        var renderer = new CpuRenderer();
        var data = new byte[96 * 96 * 4];
        var dst = target(MemorySegment.ofArray(data), 96, 96);
        var list = DisplayList.record(c -> c.fillPath(SHAPE, FillRule.EVEN_ODD, WHITE));
        var scene = Scene.of(1, new Size(96, 96), 1, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, list));
        for (int i = 0; i < 2; i++) renderer.render(scene, dst, RenderResources.EMPTY, new Rect(45, 39, 1, 1));
        assertEquals(0, alpha(data, 20, 30));
        renderer.render(scene, dst);
        assertArrayEquals(render(list), data);
    }

    /// Eviction during recording leaves earlier commands in this frame valid.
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
