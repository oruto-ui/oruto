package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Compares streamed pixels, including filter halos and global dithering, to continuous output.
@NotNullByDefault
final class RegionStreamingCPURenderTest {
    /// Reuses scratch across formats, region counts and full-frame calls.
    private final CPURenderer renderer = new CPURenderer(4);

    /// A sampled translucent layer behind overlapping glass and blur.
    private static Scene scene(int width, int height) {
        var curve = new CompositionCurve.Linear();
        var table = new CompositionTrackTable.Builder()
                .add(MotionTransformTrack.translation(1,
                        new ScalarMotion.Tween(0, 16, 0, 10, curve, CompositionRepeat.ONCE),
                        new ScalarMotion.Tween(0, 8, 0, 10, curve, CompositionRepeat.ONCE)))
                .add(new MotionOpacityTrack(2,
                        new ScalarMotion.Tween(.3f, 1, 0, 10, curve, CompositionRepeat.ONCE))).build();
        var ink = new DisplayListNode(1, Point.ZERO, DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, width, height), Gradient.linear(0, 0, width, height,
                    Color.srgb(.9f, .1f, .2f), Color.srgb(.1f, .45f, .91f)));
            var box = RoundedRect.of(31, 24, 118, 63, 8);
            c.drawShadow(box, Shadow.outer(4, 7, 14, Color.BLACK));
            c.fillRoundedRect(box, Brush.solid(Color.WHITE));
            c.fillCircle(62, 64, 21, Brush.solid(Color.BLACK));
        }));
        var layer = new LayerNode(2, LayerSpec.opacity(1), new TransformNode(3, Affine.IDENTITY, ink, 1), 2);
        var glass = new DisplayListNode(4, Point.ZERO, DisplayList.record(c -> c.drawOpticalGlass(
                RoundedRect.of(15, 15, 140, 90, 8), OpticalGlassSpec.liquid(6, 3, 1, .2f, Color.TRANSPARENT))));
        var blur = new LayerNode(5, new LayerSpec(1, BlendMode.SRC_OVER, new Rect(48, 24, 124, 108), 5),
                new GroupNode(6, List.of()));
        return Scene.of(1, new Size(width, height), 1, Color.srgb(.1f, .3f, .2f, .75f),
                new GroupNode(7, List.of(layer, glass, blur)), table);
    }

    /// Reference render with identical encoding.
    private byte[] reference(Scene scene, @Nullable EvaluatedPose pose, SoftwarePixelLayout layout) {
        int w = (int) scene.viewportSize().width(), h = (int) scene.viewportSize().height();
        int rowBytes = layout.packedRowBytes(w);
        var image = new byte[rowBytes * h];
        ScenePixelFormat format = switch (layout) {
            case RGBA8_UNORM -> ScenePixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> ScenePixelFormat.BGRA8_UNORM;
            case RGB565 -> ScenePixelFormat.RGB565;
            case RGB565_SWAPPED -> ScenePixelFormat.RGB565_SWAPPED;
            case L8_UNORM -> ScenePixelFormat.L8_UNORM;
            case I1 -> ScenePixelFormat.I1;
            case I2 -> ScenePixelFormat.I2;
            case I4 -> ScenePixelFormat.I4;
        };
        var target = CPURenderTarget.of(MemorySegment.ofArray(image), w, h, rowBytes,
                format, layout.hasAlpha() ? SceneAlphaMode.PREMULTIPLIED : SceneAlphaMode.OPAQUE,
                ColorSpace.SRGB, true);
        renderer.render(scene, pose, target, SceneRenderResources.EMPTY, null);
        return image;
    }

    /// Tile-sized, column-split, arbitrary-budget and full-row transfers agree at both partial edges.
    @Test void allLayouts() {
        for (var size : List.of(new IntSize(200, 150), new IntSize(333, 211))) {
            int w = size.width(), h = size.height();
            var scene = scene(w, h);
            var pose = EvaluatedPose.sample(scene.compositionTracks(), 5);
            for (var layout : SoftwarePixelLayout.values()) {
                var expected = reference(scene, pose, layout);
                int tileBytes = layout.packedRowBytes(32) * 32;
                int rowBytes = layout.packedRowBytes(w);
                for (var limits : List.of(
                        new SoftwareRegionConstraints(tileBytes, 0, 0, layout, true, true, true),
                        new SoftwareRegionConstraints(16384, 0, 0, layout, true, false, true),
                        new SoftwareRegionConstraints(32768, 99, 75, layout, true, false, true),
                        new SoftwareRegionConstraints(65536, 0, 0, layout, true, false, true),
                        new SoftwareRegionConstraints(Math.max(tileBytes, rowBytes * 32), 0, 0, layout, true, true, true),
                        new SoftwareRegionConstraints(Math.max(tileBytes, rowBytes * 64), 0, 0, layout, true, true, true))) {
                    try (var session = new RegionRecorder(w, h, limits, false, false)) {
                        assertTrue(renderer.renderRegions(scene, pose, session, SceneRenderResources.EMPTY, null));
                        assertTrue(session.committed);
                        assertNull(session.damage);
                        assertEquals(expected.length, session.lastSyncedBytes());
                        assertArrayEquals(expected, session.image, limits.toString());
                    }
                }
            }
        }
    }

    /// Sparse work behind a lens expands to the same tile runs as a retained frame.
    @Test void partialFilters() {
        var scene = scene(333, 211);
        var pose = EvaluatedPose.sample(scene.compositionTracks(), 6);
        var damage = DamageRegion.of(new Rect(58, 48, 3, 6)).union(new Rect(329, 205, 2, 2));
        var expected = new byte[333 * 211 * 4];
        var target = CPURenderTarget.of(MemorySegment.ofArray(expected), 333, 211, 333 * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        renderer.render(scene, pose, target, SceneRenderResources.EMPTY, damage);
        var physical = java.util.Objects.requireNonNull(renderer.lastRenderedPhysicalDamageRegion());
        assertTrue(physical.totalPixels() > 2 * 1024);
        try (var session = new RegionRecorder(333, 211, SoftwareRegionConstraints.rgba8(4096), false, false)) {
            assertTrue(renderer.renderRegions(scene, pose, session, SceneRenderResources.EMPTY, damage));
            assertEquals(physical, session.damage);
            assertArrayEquals(expected, session.image);
        }
    }

    /// Rejects budgets and dimensions that cannot fit a tile, including negative limits.
    @Test void constraints() {
        for (var layout : SoftwarePixelLayout.values()) {
            int budget = layout.packedRowBytes(32) * 32;
            assertThrows(IllegalArgumentException.class, () ->
                    new SoftwareRegionConstraints(budget - 1, 0, 0, layout, false, false, true));
            assertThrows(IllegalArgumentException.class, () ->
                    new SoftwareRegionConstraints(budget, 31, 0, layout, false, false, true));
            assertThrows(IllegalArgumentException.class, () ->
                    new SoftwareRegionConstraints(budget, 0, -1, layout, false, false, true));
        }
    }

    /// Each large slice can dispatch multiple workers, including with caller-confined storage.
    @Test void workersAndPingPong() {
        var scene = scene(645, 487);
        var expected = reference(scene, null, SoftwarePixelLayout.RGBA8_UNORM);
        var limits = SoftwareRegionConstraints.rgba8(350000);
        for (int mode = 0; mode < 3; mode++) {
            try (var session = new RegionRecorder(645, 487, limits, mode == 1, mode == 2)) {
                assertTrue(renderer.renderRegions(scene, session, SceneRenderResources.EMPTY, null));
                assertTrue(session.acquired.size() >= 3);
                assertArrayEquals(expected, session.image);
            }
        }
    }

    /// Sparse updates skip clean rows and whole bands still initialize their clean gaps.
    @Test void sparseDamage() {
        var size = new Size(333, 211);
        var scene = Scene.of(1, size, 1, Color.WHITE, new GroupNode(1, List.of()));
        var damage = DamageRegion.of(new Rect(1, 1, 2, 2)).union(new Rect(330, 209, 2, 1));
        for (boolean bands : List.of(false, true)) {
            var limits = new SoftwareRegionConstraints(90000, 0, 64, SoftwarePixelLayout.RGBA8_UNORM,
                    false, bands, true);
            try (var session = new RegionRecorder(333, 211, limits, false, false)) {
                assertTrue(renderer.renderRegions(scene, session, SceneRenderResources.EMPTY, damage));
                assertEquals(List.of(new IntRect(0, 0, bands ? 333 : 32, bands ? 64 : 32),
                        new IntRect(bands ? 0 : 320, 192, bands ? 333 : 13, 19)), session.acquired);
                assertEquals(0, session.image[105 * 333 * 4]);
                assertEquals(bands ? -1 : 0, session.image[150 * 4]);
                assertEquals(renderer.lastRenderedPhysicalDamageRegion(), session.damage);
            }
        }
    }

    /// Empty retained frames require no lease. An invalid baseline requires all pixels.
    @Test void retention() {
        var scene = scene(200, 150);
        for (boolean retained : List.of(false, true)) {
            var limits = new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.RGBA8_UNORM,
                    false, false, retained);
            try (var session = new RegionRecorder(200, 150, limits, false, false)) {
                assertTrue(renderer.renderRegions(scene, session, SceneRenderResources.EMPTY, DamageRegion.EMPTY));
                assertTrue(session.committed);
                assertEquals(retained ? IntDamageRegion.EMPTY : null, session.damage);
                assertEquals(retained ? 0 : 35, renderer.lastRenderStats().dirtyTiles());
            }
        }
    }

    /// Merge policies coalesce nearby gaps, honor buffer limits, and preserve backdrop effects inside merged gap tiles.
    @Test void mergePolicyAndBackdropInGap() {
        var base = SoftwareRegionConstraints.rgba8(16384);
        assertThrows(IllegalArgumentException.class, () -> base.withMergePolicy(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> base.withMergePolicy(0, -1));

        // Two dirty tiles separated by one clean tile (1024-px gap).
        var plain = Scene.of(1, new Size(256, 64), 1, Color.WHITE, new GroupNode(1, List.of()));
        var nearby = DamageRegion.of(new Rect(1, 1, 4, 4)).union(new Rect(65, 1, 4, 4));
        try (var split = new RegionRecorder(256, 64, base, false, false);
             var merged = new RegionRecorder(256, 64, base.withMergePolicy(1024, 0), false, false)) {
            assertTrue(renderer.renderRegions(plain, split, SceneRenderResources.EMPTY, nearby));
            assertTrue(renderer.renderRegions(plain, merged, SceneRenderResources.EMPTY, nearby));
            assertEquals(List.of(new IntRect(0, 0, 32, 32), new IntRect(64, 0, 32, 32)), split.acquired);
            assertEquals(List.of(new IntRect(0, 0, 96, 32)), merged.acquired);
            assertEquals(1, renderer.lastRenderStats().transferRegions());
        }

        // maxRegions = 1 collapses distant tiles when within maxRegionBytes, but respects hard byte limit.
        var distant = DamageRegion.of(new Rect(1, 1, 4, 4)).union(new Rect(225, 1, 4, 4));
        try (var tight = new RegionRecorder(256, 32, SoftwareRegionConstraints.rgba8(8192).withMergePolicy(0, 1), false, false);
             var roomy = new RegionRecorder(256, 32, SoftwareRegionConstraints.rgba8(65536).withMergePolicy(0, 1), false, false)) {
            assertTrue(renderer.renderRegions(plain, tight, SceneRenderResources.EMPTY, distant));
            assertTrue(renderer.renderRegions(plain, roomy, SceneRenderResources.EMPTY, distant));
            assertEquals(2, tight.acquired.size());
            assertEquals(List.of(new IntRect(0, 0, 256, 32)), roomy.acquired);
        }

        // Backdrop blur (radius 2 => reach 6 => [34, 62) x [2, 30)) strictly inside gap tile (32, 0, 32, 32).
        // Initial physical damage excludes it; only coalescing pulls it in, and disabling early culling keeps it pixel-exact.
        var background = new DisplayListNode(1, Point.ZERO, DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 160, 96), Gradient.linear(0, 0, 160, 96,
                    Color.srgb(0.95f, 0.25f, 0.15f), Color.srgb(0.10f, 0.35f, 0.90f)));
            c.fillCircle(48, 16, 8, Brush.solid(Color.srgb(0.2f, 0.9f, 0.4f)));
        }));
        var gapGlass = new LayerNode(2, new LayerSpec(1, BlendMode.SRC_OVER, new Rect(40, 8, 16, 16), 2),
                new GroupNode(3, List.of()));
        var backdropScene = Scene.of(2, new Size(160, 96), 1, Color.srgb(0.1f, 0.1f, 0.15f, 1f),
                new GroupNode(4, List.of(background, gapGlass)));
        var expected = new byte[160 * 96 * 4];
        var refTarget = CPURenderTarget.of(MemorySegment.ofArray(expected), 160, 96, 160 * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        renderer.render(backdropScene, refTarget, SceneRenderResources.EMPTY, (DamageRegion) null);

        var gapLimits = SoftwareRegionConstraints.rgba8(65536).withMergePolicy(2048, 0);
        try (var session = new RegionRecorder(160, 96, gapLimits, false, false)) {
            System.arraycopy(expected, 0, session.image, 0, expected.length);
            // Poison the merged gap region so we confirm the pipeline actually re-renders the backdrop inside it.
            for (int y = 0; y < 32; y++) {
                java.util.Arrays.fill(session.image, y * 160 * 4, (y * 160 + 96) * 4, (byte) 0x55);
            }
            var twoEdges = DamageRegion.of(new Rect(2, 2, 4, 4)).union(new Rect(66, 2, 4, 4));
            assertTrue(renderer.renderRegions(backdropScene, session, SceneRenderResources.EMPTY, twoEdges));
            assertEquals(IntDamageRegion.of(List.of(new IntRect(0, 0, 32, 32), new IntRect(64, 0, 32, 32))),
                    renderer.lastRenderedPhysicalDamageRegion());
            assertEquals(List.of(new IntRect(0, 0, 96, 32)), session.acquired);
            assertArrayEquals(expected, session.image);
        }
    }
}
