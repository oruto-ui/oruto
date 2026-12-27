package org.glavo.oruto.render.gpu.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.output.SharedTextureDescriptor;
import org.glavo.oruto.spi.output.SharedTextureHandleKind;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tracks standalone texture uploads independently of atlas traffic.
@NotNullByDefault
class ExternalTextureTest {
    /// Devices without DXGI import upload the leased revision once and release every replay.
    @Test void sharedFallback() {
        var device = new RecordingGpuDevice();
        var reads = new AtomicInteger();
        var released = new AtomicInteger();
        try (var channel = new ExternalSurfaceChannel(); var renderer = new GpuRenderer(device);
             var output = device.target(32, 32)) {
            var empty = GpuRenderResources.EMPTY;
            var resources = new GpuRenderResources(empty.images(), empty.glyphs(), empty.colors(),
                    id -> new GpuExternalSurface.SharedSurface(Objects.requireNonNull(channel.sharedFrame())));
            var desc = new SharedTextureDescriptor(SharedTextureHandleKind.DXGI_SHARED_HANDLE, 1, 32, 32,
                    GpuTextureFormat.BGRA8_UNORM, 87, 0);
            long revision = channel.submitSharedTexture(() -> desc, true, released::incrementAndGet, v -> {
                reads.incrementAndGet();
                return new ExternalPixelFrame(v, 32, 32, 128, desc.format(), true,
                        MemorySegment.ofArray(new byte[4096]), List.of());
            });
            var list = DisplayList.record(c -> c.drawExternalSurface(channel.viewId(), revision, new Rect(0, 0, 32, 32)));
            var scene = Scene.of(revision, new Size(32, 32), 1, Color.TRANSPARENT,
                    new DisplayListNode(1, Point.ZERO, list));
            renderer.renderToTexture(scene, output, resources, null);
            renderer.renderToTexture(scene, output, resources, null);
            assertEquals(1024, device.externalPixels);
            assertEquals(1, reads.get());
        }
        assertEquals(1, released.get());
        assertEquals(0, device.textures);
    }

    /// Unchanged frames are free and partial updates retain the original allocation.
    @Test void dirtyUploads() {
        var device = new RecordingGpuDevice();
        try (var channel = new ExternalSurfaceChannel(); var renderer = new GpuRenderer(device);
             var output = device.target(32, 32)) {
            var empty = GpuRenderResources.EMPTY;
            var resources = new GpuRenderResources(empty.images(), empty.glyphs(), empty.colors(),
                    id -> new GpuExternalSurface.PixelSurface(channel.pixelFrame()));
            var data = MemorySegment.ofArray(new byte[4096]);
            var format = GpuTextureFormat.RGBA8_UNORM;
            var full = new Rect(0, 0, 32, 32);
            channel.submitPixels(32, 32, 128, format, true, data, List.of());
            Runnable render = () -> {
                var list = DisplayList.record(c -> c.drawExternalSurface(channel.viewId(), channel.viewRevision(), full));
                var scene = Scene.of(channel.viewRevision(), new Size(32, 32), 1, Color.TRANSPARENT,
                        new DisplayListNode(1, Point.ZERO, list));
                renderer.renderToTexture(scene, output, resources, null);
            };
            render.run();
            int allocations = device.textures;
            render.run();
            assertEquals(1024, device.externalPixels);
            channel.submitPixels(32, 32, 128, format, true, data, List.of(new IntRect(28, 29, 4, 3)));
            render.run();
            assertEquals(1036, device.externalPixels);
            assertEquals(allocations, device.textures);
        }
        assertEquals(0, device.textures);
    }
}
