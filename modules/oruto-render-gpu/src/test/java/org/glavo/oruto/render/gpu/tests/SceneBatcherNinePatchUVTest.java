package org.glavo.oruto.render.gpu.tests;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.render.gpu.GPURenderResources;
import org.glavo.oruto.render.gpu.GPURenderer;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@code SceneBatcher} clamps magnified cropped UV endpoints inward to prevent atlas seam bleeding.
@NotNullByDefault
final class SceneBatcherNinePatchUVTest {
    /// A 1-texel center slice stretched under LINEAR sampling collapses its UVs onto the exact texel center.
    @Test void oneTexelCenterCollapsesToCenterUV() {
        var id = new ImageResourceId(42);
        // 5x5 texture: crisp 2x2 corners (cropW = 2, 1:1) surrounding a 1x1 center stretched to 100x100.
        byte[] pixels = new byte[5 * 5 * 4];
        var view = new SceneImageView(MemorySegment.ofArray(pixels), 5, 5, 20,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        var resources = new GPURenderResources(key -> key.equals(id) ? view : null, (f, g, s, sink) -> false);
        var patch = NinePatch.of(id, new Size(5, 5), 2);
        var dl = DisplayList.record(c -> c.drawNinePatch(patch, new Rect(0, 0, 104, 104), ImageSampling.LINEAR, 1f));
        var scene = Scene.of(1, new Size(128, 128), 1f, Color.WHITE, new DisplayListNode(1, Point.ZERO, dl));

        try (var device = new RecordingGPUDevice(); var renderer = new GPURenderer(device)) {
            renderer.renderToTexture(scene, device.target(128, 128), resources, null);
            assertEquals(1, device.encoder.count);
            assertEquals(9, device.encoder.sizes[0]);
            // Instance 4 is the 1x1 center slice stretched to 100x100.
            int base = device.encoder.first[0];
            float u0 = device.lane(base + 4, 4);
            float v0 = device.lane(base + 4, 5);
            float u1 = device.lane(base + 4, 6);
            float v1 = device.lane(base + 4, 7);
            assertEquals(u0, u1, 1e-6f, "1-texel stretched center U must collapse to texel center");
            assertEquals(v0, v1, 1e-6f, "1-texel stretched center V must collapse to texel center");
            // Top-left corner (instance 0) is 1:1 and keeps its full texel span.
            float cu0 = device.lane(base, 4);
            float cu1 = device.lane(base, 6);
            assertTrue(cu1 > cu0, "1:1 corner slice should keep un-clamped UV span");
        }
    }
}
