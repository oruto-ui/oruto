package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.render.gpu.internal.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies page-level LRU, shared fences and visible layer allocation.
@NotNullByDefault
class PagedAtlasAndLayerPoolTest {
    /// Variation coordinates partition the atlas under the same font resource.
    @Test void normalizedDesignKeys() {
        var id = new FontResourceId(1);
        var light = new GlyphCacheKey(id, 3, 12, 0, VariationCoordinates.ofF2Dot14((short)-4096),
                SubpixelLayout.NONE, GlyphHintingMode.NONE, GlyphOrientation.HORIZONTAL_0, false);
        var bold = new GlyphCacheKey(id, 3, 12, 0, VariationCoordinates.ofF2Dot14((short)8192),
                SubpixelLayout.NONE, GlyphHintingMode.NONE, GlyphOrientation.HORIZONTAL_0, false);
        var data = new GPUImageData(MemorySegment.ofArray(new byte[64]), 4, 4, 16, GPUTextureFormat.RGBA8_UNORM, true,
                ColorSpace.SRGB);
        var tracker = new ResourceLifecycleTracker();
        try (var d = new RecordingGPUDevice(4); var atlas = new PagedAtlasCache(d, tracker, 128)) {
            atlas.beginFrame();
            var a = atlas.put(light, data);
            var b = atlas.put(bold, data);
            assertNotSame(a, b);
            assertSame(a, atlas.lookup(light));
            assertSame(b, atlas.lookup(new GlyphCacheKey(id, 3, 12, 0,
                    VariationCoordinates.ofF2Dot14((short)8192, (short)0),
                    SubpixelLayout.NONE, GlyphHintingMode.NONE, GlyphOrientation.HORIZONTAL_0, false)));
            assertNull(atlas.lookup(new GlyphCacheKey(id, 3, 12, 0, VariationCoordinates.DEFAULT,
                    SubpixelLayout.NONE, GlyphHintingMode.NONE, GlyphOrientation.HORIZONTAL_0, false)));
            atlas.endFrame(1);
            tracker.signalQueueFence(d.primaryQueue(), 1);
            atlas.purgeAll();
            tracker.collectReclaimable();
        }
    }

    /// Promotes the first page before evicting the second.
    @Test
    void coldPageRetiresAfterFence() {
        var tracker = new ResourceLifecycleTracker();
        var data = new GPUImageData(MemorySegment.ofArray(new byte[64]), 4, 4, 16, GPUTextureFormat.RGBA8_UNORM, true,
                ColorSpace.SRGB);
        var a = new ResourceKey(ResourceKind.IMAGE, 1);
        var b = new ResourceKey(ResourceKind.IMAGE, 2);
        var c = new GlyphCacheKey(new FontResourceId(1), 3, 12, 0, VariationCoordinates.DEFAULT,
                SubpixelLayout.NONE, GlyphHintingMode.NONE, GlyphOrientation.HORIZONTAL_0, false);
        try (var d = new RecordingGPUDevice(4); var cache = new PagedAtlasCache(d, tracker, 128)) {
            cache.beginFrame();
            var hot = cache.put(a, data);
            var cold = (RecordingGPUDevice.Texture) cache.put(b, data).texture();
            cache.endFrame(9);
            cache.beginFrame();
            assertSame(hot, cache.lookup(a));
            cache.put(c, data);
            assertNull(cache.lookup(b));
            assertNotNull(cache.lookup(c));
            assertSame(hot, cache.lookup(a));
            assertEquals(128, cache.residentBytes());
            assertEquals(3, d.textures);
            tracker.signalQueueFence(d.primaryQueue(), 9);
            assertEquals(0, tracker.collectReclaimable());
            cache.endFrame(10);
            assertEquals(0, tracker.collectReclaimable());
            assertFalse(cold.closed);
            tracker.signalQueueFence(d.primaryQueue(), 10);
            assertEquals(1, tracker.collectReclaimable());
            assertTrue(cold.closed);
            cache.purgeAll();
            assertEquals(2, tracker.collectReclaimable());
        }
    }

    /// Two consecutive passes share one packed atlas page without transferring ownership on eviction.
    @Test
    void sharedPages() {
        var tracker = new ResourceLifecycleTracker();
        var data = new GPUImageData(MemorySegment.ofArray(new byte[64]), 4, 4, 16, GPUTextureFormat.RGBA8_UNORM, true,
                ColorSpace.SRGB);
        var firstKey = new ResourceKey(ResourceKind.IMAGE, 1);
        var secondKey = new ResourceKey(ResourceKind.IMAGE, 2);
        try (var d = new RecordingGPUDevice(8); var cache = new PagedAtlasCache(d, tracker, 256)) {
            cache.beginFrame();
            var first = cache.put(firstKey, data);
            var second = cache.put(secondKey, data);
            cache.endFrame(1);
            assertSame(first.texture(), second.texture());
            assertEquals(1, d.textures);

            // Second frame reuses the exact same packed allocations without allocating another page.
            cache.beginFrame();
            assertSame(first, cache.lookup(firstKey));
            assertSame(second, cache.lookup(secondKey));
            cache.endFrame(2);
            assertEquals(1, d.textures);
            assertEquals(0, tracker.collectReclaimable());
            cache.purgeAll();
            tracker.signalQueueFence(d.primaryQueue(), 2);
            assertEquals(1, tracker.collectReclaimable());
        }
    }

    /// An implicit layer must follow sampled child geometry and alpha after cache warmup.
    @Test void animatedLayer() {
        var ink = DisplayList.record(c -> c.fillRect(new Rect(10, 20, 30, 40), Brush.solid(Color.WHITE)));
        var moving = new TransformNode(1, Affine.IDENTITY, new DisplayListNode(1, Point.ZERO, ink), 1);
        var layer = new LayerNode(1, LayerSpec.opacity(.8f), moving, 2);
        var linear = new CompositionCurve.Linear();
        var tracks = new CompositionTrackTable.Builder()
                .add(MotionTransformTrack.translation(1,
                        new ScalarMotion.Tween(0, 200, 0, 10, linear, CompositionRepeat.ONCE),
                        new ScalarMotion.Constant(0)))
                .add(new MotionOpacityTrack(2,
                        new ScalarMotion.Tween(0, 1, 0, 10, linear, CompositionRepeat.ONCE))).build();
        var scene = Scene.of(1, new Size(256, 128), 1, Color.BLACK, layer, tracks);
        try (var device = new RecordingGPUDevice(); var renderer = new GPURenderer(device)) {
            var target = device.target(256, 128);
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);
            float origin = device.lane(1, 0);
            renderer.renderToTexture(scene, EvaluatedPose.sample(tracks, 5), target, GPURenderResources.EMPTY, null);
            assertEquals(GPUPipelineKind.LAYER_COMPOSITE, device.encoder.kinds[1]);
            assertEquals(origin + 100, device.lane(1, 0));
            assertEquals(.5f, device.lane(1, 8));
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);
            assertEquals(origin, device.lane(1, 0));
            assertEquals(.8f, device.lane(1, 8));
        }
    }

    /// Verifies tight implicit and explicit bounds, damage clipping and pass transitions.
    @Test
    void tightLayers() {
        Rect bounds = new Rect(800, 400, 100, 60);
        var list = DisplayList.record(c -> c.fillRect(bounds, Brush.solid(Color.WHITE)));
        var leaf = new DisplayListNode(1, Point.ZERO, list);
        try (var d = new RecordingGPUDevice(); var renderer = new GPURenderer(d)) {
            var target = d.target(3840, 2160);
            var scene = Scene.of(1, new Size(3840, 2160), 1, Color.BLACK, new LayerNode(2, LayerSpec.opacity(0.5f), leaf));
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);
            assertEquals(128, d.maxWidth);
            assertEquals(64, d.maxHeight);
            assertEquals(3, d.encoder.passes);
            assertEquals(GPUPipelineKind.LAYER_COMPOSITE, d.encoder.kinds[1]);
            assertEquals(0.5f, d.lane(1, 8));
            var spec = new LayerSpec(0.7f, BlendMode.MULTIPLY, bounds, 6);
            var blurred = Scene.of(2, scene.viewportSize(), 1, Color.BLACK, new LayerNode(2, spec, leaf));
            renderer.renderToTexture(blurred, target, GPURenderResources.EMPTY, new Rect(810, 410, 20, 30));
            assertEquals(GPUPipelineKind.KAWASE_BLUR, d.encoder.kinds[1]);
            assertSame(target, d.encoder.images[1]);
            assertEquals(GPUPipelineKind.LAYER_COMPOSITE, d.encoder.kinds[3]);
            assertEquals(GPUBlendState.MULTIPLY, d.encoder.blends[3]);
            assertEquals(64, d.encoder.images[3].width());
            assertEquals(20, d.encoder.w);
            assertEquals(30, d.encoder.h);
        }
    }
}
