package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.render.gpu.GpuRenderResources;
import org.glavo.oruto.render.gpu.GpuRenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GpuPipelineKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.ValueLayout;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies translated strip addresses, sample phase and clipping on a recording device.
@NotNullByDefault
final class GpuStrokeCoverageTest {
    /// Dense connected steps with an asymmetric silhouette.
    private static Path steps() {
        var path = Path.builder();
        path.moveTo(16, 30);
        for (int i = 1; i <= 160; i++) {
            path.lineTo(16 + 2 * i, 30 + (1 - i % 2) * 9);
            path.lineTo(16 + 2 * i, 30 + (i % 2) * 9);
        }
        return path.build();
    }

    /// Re-records the same path under the requested placement and paint.
    private static Scene scene(Path path, Affine transform, float width, Color color) {
        return GpuBatchingTest.scene(DisplayList.record(c -> c.withTransform(transform, d ->
                d.strokePath(path, Stroke.width(width), Brush.solid(color)))));
    }

    /// Resolves the same coverage addresses as the sparse-strip shader.
    private static byte @Unmodifiable [] render(RecordingGpuDevice device, GpuRenderer renderer, Scene scene,
                                                int width, int height) {
        renderer.renderToTexture(scene, device.target(width, height), GpuRenderResources.EMPTY, null);
        assertEquals(1, device.encoder.count);
        assertEquals(GpuPipelineKind.SPARSE_STRIP, device.encoder.kinds[0]);
        byte[] pixels = new byte[width * height];
        for (int i = 0; i < device.encoder.sizes[0]; i++) {
            int left = (int) device.lane(i, 0), top = (int) device.lane(i, 1);
            int right = (int) device.lane(i, 2), bottom = (int) device.lane(i, 3);
            int offset = (int) device.lane(i, 4), pitch = (int) device.lane(i, 5);
            for (int y = Math.max(0, top); y < Math.min(height, bottom); y++) {
                for (int x = Math.max(0, left); x < Math.min(width, right); x++) {
                    int index = offset + (y - top) * pitch + (pitch == 1 ? 0 : x - left);
                    pixels[y * width + x] = device.coverage.get(ValueLayout.JAVA_BYTE, index);
                }
            }
        }
        return pixels;
    }

    /// Moving by odd pixels preserves samples and changes the brush without rebinding geometry.
    @Test void translatedStrokeAndPurge() {
        var path = steps();
        var moved = scene(path, Affine.translate(3, 5), 1, Color.WHITE);
        try (var device = new RecordingGpuDevice(); var renderer = new GpuRenderer(device)) {
            render(device, renderer, scene(path, Affine.IDENTITY, 1, Color.BLACK), 400, 80);
            float top = device.lane(0, 1);
            var cached = render(device, renderer, moved, 400, 80);
            // A fresh sweep aligns strips to four-row bands, a hit moves the original bands.
            assertEquals(top + 5, device.lane(0, 1));
            assertEquals(1, device.lane(0, 8));
            renderer.hibernate();
            assertArrayEquals(cached, render(device, renderer, moved, 400, 80));
            assertEquals(0, device.lane(0, 1) % 4);
        }
    }

    /// Revealed pixels, sample phase, linear transform and style must match cold rendering.
    @Test void invalidateWhenSamplesChange() {
        var path = steps();
        try (var device = new RecordingGpuDevice(); var renderer = new GpuRenderer(device);
             var reference = new RecordingGpuDevice(); var cold = new GpuRenderer(reference)) {
            render(device, renderer, scene(path, Affine.translate(-24, -34), 1, Color.BLACK), 180, 60);
            for (var next : new Scene[]{
                    scene(path, Affine.IDENTITY, 1, Color.BLACK),
                    scene(path, Affine.translate(0.5f, 0.25f), 1, Color.BLACK),
                    scene(path, Affine.scale(0.7f, 1.5f), 1, Color.BLACK),
                    scene(path, Affine.IDENTITY, 2, Color.BLACK)}) {
                cold.hibernate();
                assertArrayEquals(render(reference, cold, next, 400, 80), render(device, renderer, next, 400, 80));
            }
        }
    }
}
