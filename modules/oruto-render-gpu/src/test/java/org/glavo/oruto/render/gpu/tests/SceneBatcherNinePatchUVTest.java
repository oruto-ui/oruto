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

/// Verifies {@code SceneBatcher} emits exact un-inset slice UVs so shader {@code safeUV()} clamps without double-insetting.
@NotNullByDefault
final class SceneBatcherNinePatchUVTest {
    /// Emits exact non-overlapping source bounds for 9-patch slices under LINEAR sampling.
    @Test void emitsExactSliceUVBoundsWithoutDoubleInset() {
        var id = new ImageResourceId(42);
        // 5x5 texture: crisp 2x2 corners surrounding a 1x1 center stretched to 100x100.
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
            int base = device.encoder.first[0];
            // Top-left corner (instance 0) spans exactly 2 texels; center (instance 4) spans exactly 1 texel.
            float cornerW = device.lane(base, 6) - device.lane(base, 4);
            float cornerH = device.lane(base, 7) - device.lane(base, 5);
            float centerW = device.lane(base + 4, 6) - device.lane(base + 4, 4);
            float centerH = device.lane(base + 4, 7) - device.lane(base + 4, 5);
            assertEquals(2.0f, cornerW / centerW, 1e-4f, "Corner U span must be exact 2x of 1-texel center");
            assertEquals(2.0f, cornerH / centerH, 1e-4f, "Corner V span must be exact 2x of 1-texel center");
            // Adjacent slices meet exactly without gap or overlap.
            assertEquals(device.lane(base, 6), device.lane(base + 4, 4), 1e-6f);
            assertEquals(device.lane(base, 7), device.lane(base + 4, 5), 1e-6f);
        }
    }
}
