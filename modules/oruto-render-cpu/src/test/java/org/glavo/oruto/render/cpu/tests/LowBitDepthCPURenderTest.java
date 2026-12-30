package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.glavo.oruto.scene.resource.ScenePixelFormat.*;
import static org.junit.jupiter.api.Assertions.*;

/// Packed output is independent of tile boundaries and worker access.
@NotNullByDefault
final class LowBitDepthCPURenderTest {
    /// Renders a flat field without any draw commands.
    private static byte[] solid(ScenePixelFormat format, Color color) {
        var data = new byte[format.bytesPerPixel()];
        var target = CPURenderTarget.of(MemorySegment.ofArray(data), 1, 1, data.length, format,
                SceneAlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB);
        assertEquals(format == RGB565, target.dither());
        new CPURenderer(1).renderDisplayList(DisplayList.record(c -> {}), color, 1, target, SceneRenderResources.EMPTY);
        return data;
    }

    /// Primaries cover all channel positions and luminance coefficients.
    @Test void primaries() {
        var colors = new Color[]{Color.BLACK, Color.srgb(1, 0, 0), Color.srgb(0, 1, 0), Color.srgb(0, 0, 1), Color.WHITE};
        int[] rgb = {0, 0xf800, 0x07e0, 0x001f, 0xffff};
        int[] gray = {0, 54, 182, 18, 255};
        for (int i = 0; i < colors.length; i++) {
            assertArrayEquals(new byte[]{(byte) rgb[i], (byte) (rgb[i] >>> 8)}, solid(RGB565, colors[i]));
            assertEquals(gray[i], solid(L8_UNORM, colors[i])[0] & 255);
        }
    }

    /// A shallow ramp straddling half a red code uses both adjacent codes.
    @Test void orderedDither() {
        var list = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 4, 4),
                Gradient.linear(0, 0, 4, 0, Color.linearSRGB(0.5f, 0, 0, 1), Color.linearSRGB(0.5001f, 0, 0, 1))));
        for (boolean enabled : new boolean[]{false, true}) {
            byte[] pixels = new byte[32];
            var dst = CPURenderTarget.of(MemorySegment.ofArray(pixels), 4, 4, 8, RGB565,
                    SceneAlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB, enabled);
            new CPURenderer().renderDisplayList(list, Color.BLACK, 1, dst, SceneRenderResources.EMPTY);
            for (int i = 0; i < 16; i++) {
                int code = (pixels[2 * i + 1] & 255) >>> 3;
                assertEquals(enabled && ((i ^ (i >> 2)) & 1) == 0 ? 15 : 16, code);
            }
        }
    }

    /// Sub-tile damage preserves surrounding pixels, padding and Bayer phase.
    @Test void parallelAndConfined() {
        int w = 431, h = 355;
        var list = DisplayList.record(c -> c.fillRect(new Rect(0, 0, w, h),
                Gradient.linear(0, 0, w, h, Color.WHITE, Color.BLACK)));
        var scene = Scene.of(1, new Size(w, h), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
        var parallel = new CPURenderer(4);
        try (var shared = Arena.ofShared(); var confined = Arena.ofConfined()) {
            for (var format : new ScenePixelFormat[]{RGB565, L8_UNORM}) {
                int bpp = format.bytesPerPixel(), stride = w * bpp + 7;
                var reference = shared.allocate(stride * h);
                new CPURenderer(1).render(scene, CPURenderTarget.of(reference, w, h, stride, format,
                        SceneAlphaMode.OPAQUE, ColorSpace.SRGB, true), SceneRenderResources.EMPTY);
                for (var arena : new Arena[]{shared, confined}) {
                    var data = arena.allocate(stride * h);
                    var target = CPURenderTarget.of(data, w, h, stride, format, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, true);
                    parallel.render(scene, target, SceneRenderResources.EMPTY);
                    assertEquals(-1, data.mismatch(reference));
                    data.fill((byte) 91);
                    parallel.render(scene, target, SceneRenderResources.EMPTY, new Rect(37, 39, 373, 299));
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < stride; x++) {
                            long offset = (long) y * stride + x;
                            boolean inside = x >= 37 * bpp && x < 410 * bpp && y >= 39 && y < 338;
                            assertEquals(inside ? reference.get(JAVA_BYTE, offset) : 91, data.get(JAVA_BYTE, offset));
                        }
                    }
                }
            }
        }
    }

    /// Packed formats require opaque destinations and cannot be sampled.
    @Test void validation() {
        var data = MemorySegment.ofArray(new byte[16]);
        for (var format : new ScenePixelFormat[]{RGB565, L8_UNORM}) {
            for (var mode : new SceneAlphaMode[]{SceneAlphaMode.PREMULTIPLIED, SceneAlphaMode.STRAIGHT})
                assertThrows(IllegalArgumentException.class, () ->
                        CPURenderTarget.of(data, 1, 1, 4, format, mode, ColorSpace.SRGB));
            assertThrows(IllegalArgumentException.class, () ->
                    new SceneImageView(data, 1, 1, 4, format, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
            assertThrows(IllegalArgumentException.class, () ->
                    CPURenderTarget.of(data, 2, 1, 1, format, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
        }
    }
}
