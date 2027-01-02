package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRegionConstraints;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies alignment round-out, min-size frame-edge clamping, overlap coalescing,
/// and complete pixel initialization of expanded margins.
@NotNullByDefault
final class RegionAlignmentPartitionerTest {
    /// Builds a gradient scene whose expanded margins differ visibly from poison values.
    private static Scene scene(int width, int height) {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, width, height),
                    Gradient.linear(0, 0, width, height, Color.srgb(0.9f, 0.2f, 0.1f), Color.srgb(0.1f, 0.6f, 0.95f)));
            c.fillRect(new Rect(10, 10, 20, 20), Brush.solid(Color.WHITE));
        });
        return Scene.of(1, new Size(width, height), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
    }

    /// Verifies 8x8 alignment (SSD1306 / E-Ink) and overlap coalescing after rounding out.
    @Test
    void eightByEightAlignmentAndOverlapCoalescing() {
        var renderer = new CPURenderer(1);
        var s = scene(100, 80);
        // Two nearby tile-aligned physical runs with 8x8 constraints stay disjoint and aligned.
        var constraints = SoftwareRegionConstraints.rgba8(65536).withAlignment(8, 8);
        var damage = DamageRegion.of(new Rect(3, 4, 2, 2)).union(new Rect(12, 4, 2, 2));
        try (var session = new RegionRecorder(100, 80, constraints, false, false)) {
            assertTrue(renderer.renderRegions(s, session, SceneRenderResources.EMPTY, damage));
            assertTrue(session.committed);
            for (int i = 0; i < session.acquired.size(); i++) {
                IntRect a = session.acquired.get(i);
                assertEquals(0, a.x() % 8);
                assertEquals(0, a.y() % 8);
                assertTrue(a.right() == 100 || a.right() % 8 == 0);
                assertTrue(a.bottom() == 80 || a.bottom() % 8 == 0);
                for (int j = i + 1; j < session.acquired.size(); j++) {
                    IntRect b = session.acquired.get(j);
                    assertTrue(a.intersect(b).isEmpty(),
                            () -> "Regions must be disjoint: " + a + " vs " + b);
                }
            }
        }

        // Minimum region size of 48x48 near the bottom-right frame edge clamps inside [0,100] x [0,80]
        // and expands inward without overflowing.
        var minSize = SoftwareRegionConstraints.rgba8(65536)
                .withAlignment(8, 8)
                .withMinRegionSize(48, 48);
        var corner = DamageRegion.of(new Rect(95, 75, 3, 3));
        byte[] expected = new byte[100 * 80 * 4];
        renderer.render(s, CPURenderTarget.of(MemorySegment.ofArray(expected), 100, 80, 100 * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
        try (var session = new RegionRecorder(100, 80, minSize, false, false)) {
            assertTrue(renderer.renderRegions(s, session, SceneRenderResources.EMPTY, corner));
            assertEquals(1, session.acquired.size());
            IntRect r = session.acquired.getFirst();
            assertEquals(0, r.x() % 8);
            assertEquals(0, r.y() % 8);
            assertTrue(r.width() >= 48, "width=" + r.width());
            assertTrue(r.height() >= 48, "height=" + r.height());
            assertEquals(100, r.right());
            assertEquals(80, r.bottom());
            // Verify every single pixel inside the expanded margin matches the full reference render.
            for (int y = r.y(); y < r.bottom(); y++) {
                for (int x = r.x(); x < r.right(); x++) {
                    int idx = (y * 100 + x) * 4;
                    assertEquals(expected[idx], session.image[idx]);
                    assertEquals(expected[idx + 1], session.image[idx + 1]);
                    assertEquals(expected[idx + 2], session.image[idx + 2]);
                    assertEquals(expected[idx + 3], session.image[idx + 3]);
                }
            }
        }
    }

    /// Rejects invalid alignment, negative min sizes, and min sizes exceeding max axis limits.
    @Test
    void validatesAlignmentAndMinRegionConstraints() {
        var base = SoftwareRegionConstraints.rgba8(16384);
        assertThrows(IllegalArgumentException.class, () -> base.withAlignment(0, 1));
        assertThrows(IllegalArgumentException.class, () -> base.withAlignment(1, 0));
        assertThrows(IllegalArgumentException.class, () -> base.withMinRegionSize(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> base.withMinRegionSize(0, -1));
        assertThrows(IllegalArgumentException.class, () ->
                new SoftwareRegionConstraints(16384, 64, 64, SoftwarePixelLayout.RGBA8_UNORM, false, false, true)
                        .withMinRegionSize(80, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new SoftwareRegionConstraints(16384, 64, 64, SoftwarePixelLayout.RGBA8_UNORM, false, false, true)
                        .withMinRegionSize(0, 80));
        assertThrows(IllegalArgumentException.class, () -> base.withMaxInFlightRegions(0));
    }

    /// Verifies minRegionHeight expansion across adjacent full-width bands coalesces cleanly.
    @Test
    void bandsCoalesceWhenExpandedByMinHeight() {
        var renderer = new CPURenderer(1);
        var s = scene(128, 128);
        var constraints = new SoftwareRegionConstraints(
                128 * 4 * 128, 0, 0, SoftwarePixelLayout.RGBA8_UNORM, false, true, true)
                .withAlignment(8, 8)
                .withMinRegionSize(0, 64);
        var damage = DamageRegion.of(new Rect(4, 4, 4, 4)).union(new Rect(4, 40, 4, 4));
        try (var session = new RegionRecorder(128, 128, constraints, false, false)) {
            assertTrue(renderer.renderRegions(s, session, SceneRenderResources.EMPTY, damage));
            assertEquals(List.of(new IntRect(0, 0, 128, 64)), session.acquired);
        }
    }
}
