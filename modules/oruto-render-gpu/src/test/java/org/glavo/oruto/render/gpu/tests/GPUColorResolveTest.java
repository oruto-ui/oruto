package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.render.gpu.GPUColorConfig;
import org.glavo.oruto.render.gpu.GPURenderResources;
import org.glavo.oruto.render.gpu.GPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUPipelineKind;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies SDR zero-extra-pass fast path, pooled FP16 intermediate routing, and bypass/HDR configs.
@NotNullByDefault
final class GPUColorResolveTest {
    /// Pure SDR scenes targeting RGBA8 with default config skip OUTPUT_RESOLVE and FP16 allocations entirely.
    @Test void sdrFastPathHasZeroExtraPass() {
        var scene = Scene.of(1, new Size(64, 64), 1f, Color.WHITE,
                new DisplayListNode(1, Point.ZERO, DisplayList.record(c ->
                        c.fillRect(new Rect(4, 4, 20, 20), Brush.solid(Color.srgb(0.2f, 0.4f, 0.8f))))));
        try (var device = new RecordingGPUDevice();
             var target = device.target(64, 64);
             var renderer = new GPURenderer(device)) {
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);
            assertEquals(1, device.encoder.passes);
            assertEquals(0, device.textures);
            for (int i = 0; i < device.encoder.count; i++) {
                assertNotEquals(GPUPipelineKind.OUTPUT_RESOLVE, device.encoder.kinds[i]);
            }
        }
    }

    /// Wide-gamut/HDR scenes route through a pooled RGBA16_FLOAT intermediate reused across frames.
    @Test void wideGamutAndHDRReusePooledIntermediate() {
        var scene = Scene.of(1, new Size(64, 64), 1f, Color.BLACK,
                new DisplayListNode(1, Point.ZERO, DisplayList.record(c -> {
                    c.fillRect(new Rect(0, 0, 32, 64),
                            Brush.solid(Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f)));
                    c.fillRect(new Rect(32, 0, 32, 64),
                            Gradient.linearOklab(32, 0, 64, 0,
                                    Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 1.5f, 0.5f, 1f),
                                    Color.WHITE));
                })));
        try (var device = new RecordingGPUDevice();
             var target = device.target(64, 64);
             var renderer = new GPURenderer(device)) {
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);
            assertEquals(2, device.encoder.passes);
            assertEquals(GPUPipelineKind.OUTPUT_RESOLVE, device.encoder.kinds[device.encoder.count - 1]);
            int afterFirst = device.textures;
            assertTrue(afterFirst >= 2);
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);
            assertEquals(afterFirst, device.textures);
        }
    }

    /// Explicit EXACT_BYPASS activates OUTPUT_RESOLVE even on an SDR scene.
    @Test void exactBypassActivatesResolve() {
        var scene = Scene.of(1, new Size(64, 64), 1f, Color.WHITE,
                new DisplayListNode(1, Point.ZERO, DisplayList.record(c ->
                        c.fillRect(new Rect(0, 0, 16, 16), Brush.solid(Color.BLACK)))));
        try (var device = new RecordingGPUDevice();
             var target = device.target(64, 64);
             var renderer = new GPURenderer(device)) {
            renderer.configureColor(new GPUColorConfig(DisplayColorSpace.SRGB, 1f, 1f,
                    ToneMappingMode.BT2408, ColorManagementPolicy.EXACT_BYPASS));
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);
            assertEquals(2, device.encoder.passes);
            assertEquals(GPUPipelineKind.OUTPUT_RESOLVE, device.encoder.kinds[device.encoder.count - 1]);
        }
    }
}
