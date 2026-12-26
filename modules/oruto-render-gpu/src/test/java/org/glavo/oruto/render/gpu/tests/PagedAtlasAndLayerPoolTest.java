package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.render.gpu.*;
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
        var light = new GlyphCacheKey(id, 3, 12, 0, VariationCoordinates.ofF2Dot14((short)-4096));
        var bold = new GlyphCacheKey(id, 3, 12, 0, VariationCoordinates.ofF2Dot14((short)8192));
        var data = new GpuImageData(MemorySegment.ofArray(new byte[64]), 4, 4, 16, GpuTextureFormat.RGBA8_UNORM, true);
        var tracker = new ResourceLifecycleTracker();
        try (var d = new RecordingGpuDevice(); var atlas = new PagedAtlasCache(d, tracker, 4, 128)) {
            atlas.beginFrame();
            var a = atlas.put(light, data);
            var b = atlas.put(bold, data);
            assertNotSame(a, b);
            assertSame(a, atlas.lookup(light));
            assertSame(b, atlas.lookup(new GlyphCacheKey(id, 3, 12, 0,
                    VariationCoordinates.ofF2Dot14((short)8192, (short)0))));
            assertNull(atlas.lookup(new GlyphCacheKey(id, 3, 12, 0)));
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
        var data = new GpuImageData(MemorySegment.ofArray(new byte[64]), 4, 4, 16, GpuTextureFormat.RGBA8_UNORM, true);
        var a = new ResourceKey(ResourceKind.IMAGE, 1);
        var b = new ResourceKey(ResourceKind.IMAGE, 2);
        var c = new GlyphCacheKey(new FontResourceId(1), 3, 12, 0);
        try (var d = new RecordingGpuDevice(); var cache = new PagedAtlasCache(d, tracker, 4, 128)) {
            cache.beginFrame();
            var hot = cache.put(a, data);
            var cold = (RecordingGpuDevice.Texture) cache.put(b, data).texture();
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

    /// Two renderers share one packed allocation and leave its ownership with the caller.
    @Test
    void sharedPages() {
        var tracker = new ResourceLifecycleTracker();
        var scene = GpuBatchingTest.scene(DisplayList.record(c -> {
            c.drawImage(new ImageResourceId(1), new Rect(0, 0, 20, 20));
            c.drawImage(new ImageResourceId(2), new Rect(20, 0, 20, 20));
        }));
        try (var d = new RecordingGpuDevice(); var cache = new PagedAtlasCache(d, tracker, 8, 256)) {
            try (var a = new GpuRenderer(cache); var b = new GpuRenderer(cache)) {
                var resources = GpuBatchingTest.resources();
                a.renderToTexture(scene, d.target(512, 512), resources, null);
                b.renderToTexture(scene, d.target(512, 512), resources, null);
                assertEquals(1, d.encoder.count);
                assertEquals(2, d.encoder.sizes[0]);
                assertEquals(0.5f, d.lane(1, 4));
                assertEquals(1, d.textures);
            }
            assertEquals(1, d.textures);
        }
    }

    /// Verifies tight implicit and explicit bounds, damage clipping and pass transitions.
    @Test
    void tightLayers() {
        Rect bounds = new Rect(800, 400, 100, 60);
        var list = DisplayList.record(c -> c.fillRect(bounds, Brush.solid(Color.WHITE)));
        var leaf = new DisplayListNode(1, Point.ZERO, list);
        try (var d = new RecordingGpuDevice(); var renderer = new GpuRenderer(d)) {
            var target = d.target(3840, 2160);
            var scene = Scene.of(1, new Size(3840, 2160), 1, Color.BLACK, new LayerNode(2, LayerSpec.opacity(0.5f), leaf));
            renderer.renderToTexture(scene, target, GpuRenderResources.EMPTY, null);
            assertEquals(128, d.maxWidth);
            assertEquals(64, d.maxHeight);
            assertEquals(3, d.encoder.passes);
            assertEquals(GpuPipelineKind.LAYER_COMPOSITE, d.encoder.kinds[1]);
            assertEquals(0.5f, d.lane(1, 8));
            var spec = new LayerSpec(0.7f, BlendMode.MULTIPLY, bounds, 6);
            var blurred = Scene.of(2, scene.viewportSize(), 1, Color.BLACK, new LayerNode(2, spec, leaf));
            renderer.renderToTexture(blurred, target, GpuRenderResources.EMPTY, new Rect(810, 410, 20, 30));
            assertEquals(GpuPipelineKind.KAWASE_BLUR, d.encoder.kinds[1]);
            assertSame(target, d.encoder.images[1]);
            assertEquals(GpuPipelineKind.LAYER_COMPOSITE, d.encoder.kinds[3]);
            assertEquals(GpuBlendState.MULTIPLY, d.encoder.blends[3]);
            assertEquals(64, d.encoder.images[3].width());
            assertEquals(20, d.encoder.w);
            assertEquals(30, d.encoder.h);
        }
    }
}
