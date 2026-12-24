package cloud.oruto.render.gpu.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.render.gpu.*;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.tree.*;
import cloud.oruto.spi.external.ExternalSurfaceChannel;
import cloud.oruto.spi.gpu.GpuTextureFormat;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tracks standalone texture uploads independently of atlas traffic.
@NotNullByDefault
class ExternalTextureTest {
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
