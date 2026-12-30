package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests every guardrail and equivalence invariant of {@code StaticSubtreeCache}.
@NotNullByDefault
final class StaticSubtreeCacheTest {
    /// Builds a rich static vector card containing rounded panels, gradients, shadows, and translucent fills.
    private static DisplayListNode richBackground(long nodeId) {
        var dl = DisplayList.record(c -> {
            var card = RoundedRect.of(8, 8, 80, 64, 12f);
            c.drawShadow(card, Shadow.outer(0, 3, 6, Color.argb8(0x40000000)));
            c.fillRoundedRect(card, Gradient.linear(8, 8, 88, 72,
                    Color.srgb(0.15f, 0.35f, 0.85f), Color.srgb(0.85f, 0.25f, 0.55f)));
            c.strokeRoundedRect(card, 2f, Brush.solid(Color.srgb(1f, 1f, 1f, 0.7f)));
            c.fillRect(new Rect(20, 24, 56, 8), Brush.solid(Color.WHITE));
            c.fillRect(new Rect(20, 40, 40, 8), Brush.solid(Color.srgb(1f, 0.9f, 0.2f, 0.85f)));
        });
        return new DisplayListNode(nodeId, Point.ZERO, dl);
    }

    /// Asserts two RGBA buffers agree within {@code maxDiff} LSB per channel.
    private static void assertNearlyEqual(byte[] expected, byte[] actual, int maxDiff) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            int diff = Math.abs((expected[i] & 0xFF) - (actual[i] & 0xFF));
            assertTrue(diff <= maxDiff, "Pixel byte " + i + " diff " + diff + " > " + maxDiff);
        }
    }

    /// Renders a static cached background beneath a moving overlay across frames 1..5.
    @Test void pixelEquivalenceAndHitsWithMovingOverlay() {
        int w = 128;
        int h = 96;
        var bgNode = richBackground(1);
        var cachedLayer = new LayerNode(10, LayerSpec.staticCache(), bgNode);
        var uncachedLayer = new LayerNode(10, LayerSpec.opacity(1f), bgNode);

        var cachedRenderer = new CPURenderer(1);
        var refRenderer = new CPURenderer(1);
        byte[] ref = new byte[w * h * 4];
        byte[] out = new byte[w * h * 4];

        for (int frame = 1; frame <= 5; frame++) {
            float ox = 16 + frame * 10;
            var overlay = new DisplayListNode(2, new Point(ox, 20), DisplayList.record(c ->
                    c.fillRect(new Rect(0, 0, 14, 14), Brush.solid(Color.srgb(0.1f, 0.9f, 0.2f)))));
            var cachedScene = Scene.of(frame, new Size(w, h), 1f, Color.WHITE,
                    new GroupNode(100, List.of(cachedLayer, overlay)));
            var refScene = Scene.of(frame, new Size(w, h), 1f, Color.WHITE,
                    new GroupNode(100, List.of(uncachedLayer, overlay)));

            var damage = frame == 1 ? null : DamageRegion.of(new Rect(0, 0, w, h));
            refRenderer.render(refScene, CPURenderTarget.of(MemorySegment.ofArray(ref), w, h, w * 4,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB),
                    SceneRenderResources.EMPTY, damage);
            cachedRenderer.render(cachedScene, CPURenderTarget.of(MemorySegment.ofArray(out), w, h, w * 4,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB),
                    SceneRenderResources.EMPTY, damage);
            assertNearlyEqual(ref, out, 1);

            var stats = cachedRenderer.rasterCacheStats();
            if (frame == 1) {
                assertEquals(0, stats.materializations());
                assertEquals(1, stats.misses());
            } else if (frame == 2) {
                assertEquals(1, stats.materializations());
                assertEquals(0, stats.hits());
            } else {
                assertEquals(1, stats.materializations());
                assertEquals(frame - 2, stats.hits());
            }
        }
    }

    /// Mutating a tagged subtree every frame never materializes or thrashes the cache.
    @Test void stabilityThresholdPreventsThrashing() {
        var renderer = new CPURenderer(1);
        byte[] buf = new byte[128 * 96 * 4];
        for (int frame = 1; frame <= 6; frame++) {
            float x = 10 + frame * 3;
            var dl = DisplayList.record(c -> c.fillRect(new Rect(x, 10, 32, 32), Brush.solid(Color.srgb(1, 0, 0))));
            var layer = new LayerNode(7, LayerSpec.staticCache(), new DisplayListNode(8, Point.ZERO, dl));
            var scene = Scene.of(frame, new Size(128, 96), 1f, Color.WHITE, layer);
            renderer.render(scene, CPURenderTarget.of(MemorySegment.ofArray(buf), 128, 96, 128 * 4,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
        }
        var stats = renderer.rasterCacheStats();
        assertEquals(0, stats.materializations());
        assertEquals(0, stats.hits());
        assertEquals(0, stats.retainedBytes());
    }

    /// Rotation, non-uniform scale, and dynamic/lens/external subtrees bypass the cache cleanly.
    @Test void guardrailsBypassIneligibleTransformsAndContent() {
        int w = 128;
        int h = 96;
        byte[] out = new byte[w * h * 4];
        byte[] ref = new byte[w * h * 4];
        var renderer = new CPURenderer(1);
        var refRenderer = new CPURenderer(1);
        var bg = richBackground(1);

        var rotated = new TransformNode(50, Affine.rotate(0.26f), new LayerNode(11, LayerSpec.staticCache(), bg));
        var nonUniform = new TransformNode(51, Affine.scale(2f, 1f), new LayerNode(12, LayerSpec.staticCache(), bg));
        var glass = new LayerNode(13, LayerSpec.staticCache(), new DisplayListNode(14, Point.ZERO,
                DisplayList.record(c -> c.drawOpticalGlass(RoundedRect.of(10, 10, 40, 40, 8),
                        OpticalGlassSpec.frosted(4f, Color.srgb(1f, 1f, 1f, 0.2f))))));
        var blurred = new LayerNode(15, LayerSpec.staticCache(),
                new LayerNode(16, new LayerSpec(1f, org.glavo.oruto.scene.BlendMode.SRC_OVER, null, 4f), bg));
        var external = new LayerNode(17, LayerSpec.staticCache(), new DisplayListNode(18, Point.ZERO,
                DisplayList.record(c -> c.drawExternalSurface(new ExternalSurfaceId(1), 1L, new Rect(0, 0, 40, 40)))));
        var slotted = new LayerNode(19, LayerSpec.staticCache(),
                new TransformNode(20, Affine.IDENTITY, bg, 99L));

        for (SceneNode root : List.of(rotated, nonUniform, glass, blurred, external, slotted)) {
            var scene = Scene.of(1, new Size(w, h), 1f, Color.WHITE, root);
            for (int i = 0; i < 3; i++) {
                renderer.render(scene, CPURenderTarget.of(MemorySegment.ofArray(out), w, h, w * 4,
                        ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
            }
            refRenderer.render(scene, CPURenderTarget.of(MemorySegment.ofArray(ref), w, h, w * 4,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
            assertNearlyEqual(ref, out, 0);
        }
        assertEquals(0, renderer.rasterCacheStats().materializations());
        assertEquals(0, renderer.rasterCacheStats().retainedBytes());
    }

    /// LRU eviction respects budget and trimScratchMemory/hibernate drop retained bytes to 0.
    @Test void lruEvictionAndZeroByteReset() {
        var renderer = new CPURenderer(1);
        long budget = 64L * 1024L;
        renderer.configureRasterCache(budget);
        byte[] out = new byte[256 * 256 * 4];

        for (int idx = 0; idx < 4; idx++) {
            int offset = idx * 4;
            var node = new LayerNode(100 + idx, LayerSpec.staticCache(),
                    new DisplayListNode(200 + idx, Point.ZERO, DisplayList.record(c ->
                            c.fillRect(new Rect(offset, offset, 80, 80), Brush.solid(Color.srgb(0.2f, 0.6f, 0.9f))))));
            var scene = Scene.of(idx + 1, new Size(256, 256), 1f, Color.WHITE, node);
            for (int f = 0; f < 2; f++) {
                renderer.render(scene, CPURenderTarget.of(MemorySegment.ofArray(out), 256, 256, 256 * 4,
                        ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
            }
            assertTrue(renderer.rasterCacheStats().retainedBytes() <= budget);
        }
        assertTrue(renderer.rasterCacheStats().evictions() > 0);

        renderer.trimScratchMemory();
        var afterTrim = renderer.rasterCacheStats();
        assertEquals(0, afterTrim.entryCount());
        assertEquals(0, afterTrim.retainedBytes());
        assertEquals(budget, afterTrim.budgetBytes());

        var presenter = new CPUSurfacePresenter();
        presenter.configureRasterCache(budget);
        presenter.hibernate();
        assertEquals(0, presenter.rasterCacheStats().retainedBytes());
    }

    /// Transparent static layers materialize text with grayscale AA even when LCD subpixel mode is enabled.
    @Test void nonOpaqueTextUsesGrayscaleAA() {
        int w = 48;
        int h = 32;
        var fontId = new FontResourceId(1);
        var resources = new SceneRenderResources(id -> null, (id, glyph, size, sink) -> {
            sink.moveTo(0, -0.25f);
            sink.lineTo(0, -10.25f);
            sink.lineTo(3.5f, -10.25f);
            sink.lineTo(3.5f, -0.25f);
            sink.closePath();
            return true;
        });
        var run = GlyphRun.of(fontId, 12, new int[]{1}, new float[]{0}, new float[]{0},
                new Rect(0, -12, 12, 12));
        var textNode = new DisplayListNode(40, Point.ZERO, DisplayList.record(c ->
                c.drawGlyphRun(run, 8.25f, 18, Brush.solid(Color.BLACK))));
        var cachedLayer = new LayerNode(41, LayerSpec.staticCache(), textNode);
        var uncachedLayer = new LayerNode(41, LayerSpec.opacity(1f), textNode);

        var renderer = new CPURenderer(1);
        renderer.configureText(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE);
        var refRenderer = new CPURenderer(1);
        refRenderer.configureText(SubpixelLayout.RGB_HORIZONTAL, GlyphHintingMode.NONE);

        byte[] out = new byte[w * h * 4];
        byte[] ref = new byte[w * h * 4];
        for (int f = 1; f <= 3; f++) {
            renderer.render(Scene.of(f, new Size(w, h), 1f, Color.WHITE, cachedLayer),
                    CPURenderTarget.of(MemorySegment.ofArray(out), w, h, w * 4,
                            ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB),
                    resources);
        }
        refRenderer.render(Scene.of(1, new Size(w, h), 1f, Color.WHITE, uncachedLayer),
                CPURenderTarget.of(MemorySegment.ofArray(ref), w, h, w * 4,
                        ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB),
                resources);

        assertTrue(renderer.rasterCacheStats().hits() >= 1);
        assertNearlyEqual(ref, out, 1);

        boolean sawAntiAliased = false;
        for (int i = 0; i < out.length; i += 4) {
            int r = out[i] & 0xFF;
            int g = out[i + 1] & 0xFF;
            int b = out[i + 2] & 0xFF;
            assertEquals(r, g, "Expected grayscale AA red == green at byte " + i);
            assertEquals(g, b, "Expected grayscale AA green == blue at byte " + i);
            if (r > 0 && r < 255) {
                sawAntiAliased = true;
            }
        }
        assertTrue(sawAntiAliased, "Expected at least one anti-aliased grayscale pixel");
    }

    /// Cached static layer renders accurately into a 90-degree rotated target.
    @Test void compatibleWithTileRotation() {
        int w = 100;
        int h = 80;
        var cached = new LayerNode(30, LayerSpec.staticCache(), richBackground(31));
        var uncached = new LayerNode(30, LayerSpec.opacity(1f), richBackground(31));
        var renderer = new CPURenderer(1);
        var refRenderer = new CPURenderer(1);
        byte[] out = new byte[h * w * 4];
        byte[] ref = new byte[h * w * 4];

        for (int f = 0; f < 3; f++) {
            renderer.render(Scene.of(f, new Size(w, h), 1f, Color.WHITE, cached),
                    CPURenderTarget.of(MemorySegment.ofArray(out), w, h, h * 4,
                            ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB,
                            false, SurfaceRotation.DEGREES_90));
        }
        refRenderer.render(Scene.of(1, new Size(w, h), 1f, Color.WHITE, uncached),
                CPURenderTarget.of(MemorySegment.ofArray(ref), w, h, h * 4,
                        ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB,
                        false, SurfaceRotation.DEGREES_90));
        assertTrue(renderer.rasterCacheStats().hits() >= 1);
        assertNearlyEqual(ref, out, 1);
    }
}
