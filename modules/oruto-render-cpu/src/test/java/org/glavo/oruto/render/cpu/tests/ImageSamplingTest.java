package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.ImageSampling;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Checks source filtering, byte order and borrowed memory layout.
@NotNullByDefault
class ImageSamplingTest {
    /// Crops follow their draws across payload growth and changes in command order.
    @Test
    void interleavedImageDraws() {
        int width = 96;
        var pixels = new byte[width * 4];
        for (int x = 0; x < width; x++) pixels[x * 4] = (byte) (x + 1);
        var image = new SceneImageView(MemorySegment.ofArray(pixels), width, 1, width * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB);
        var resources = new SceneRenderResources(id -> image, GlyphOutlineResolver.EMPTY);
        var result = new byte[width * 4];
        var target = CpuRenderTarget.of(MemorySegment.ofArray(result), width, 1, width * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.LINEAR_SRGB);
        var renderer = new CpuRenderer();
        for (int step : new int[]{2, 5, 1, 3}) {
            var list = DisplayList.record(c -> {
                for (int x = 0; x < width; x++) {
                    var dst = new Rect(x, 0, 1, 1);
                    if (x % step == 0) {
                        c.drawImage(IMAGE, dst, new Rect(width - x - 1, 0, 1, 1), ImageSampling.LINEAR, 1);
                    } else {
                        c.fillRect(dst, WHITE);
                    }
                }
            });
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, target, resources);
            for (int x = 0; x < width; x++) {
                assertEquals(x % step == 0 ? width - x : 255, result[x * 4] & 255);
            }
        }
    }

    /// All output modes honor the requested transfer, association, channel order and stride.
    @Test
    void outputRows() {
        var renderer = new CpuRenderer();
        int stride = 39 * 4;
        var data = new byte[2 * stride];
        for (var order : new ScenePixelFormat[]{ScenePixelFormat.RGBA8_UNORM, ScenePixelFormat.BGRA8_UNORM}) {
            int red = order == ScenePixelFormat.RGBA8_UNORM ? 0 : 2;
            for (var mode : SceneAlphaMode.values()) {
                for (var space : new ColorSpace[]{ColorSpace.LINEAR_SRGB, ColorSpace.SRGB}) {
                    var out = CpuRenderTarget.of(MemorySegment.ofArray(data), 37, 2, stride, order, mode, space);
                    for (float a : new float[]{0, 0.001f, 0.325f, 0.86f, 1}) {
                        var clear = Color.linearSrgb(0.003135f, 0.72f, 0.2409f, a);
                        renderer.renderDisplayList(DisplayList.EMPTY, clear, 1, out, SceneRenderResources.EMPTY);
                        for (int p : new int[]{0, 32 * 4, stride + 36 * 4}) {
                            assertEquals(expected(clear.c0(), a, mode, space), data[p + red] & 255);
                            assertEquals(expected(clear.c1(), a, mode, space), data[p + 1] & 255);
                            assertEquals(expected(clear.c2(), a, mode, space), data[p + 2 - red] & 255);
                            assertEquals(mode == SceneAlphaMode.OPAQUE ? 255 : Math.round(a * 255), data[p + 3] & 255);
                        }
                        assertEquals(0, data[stride - 1]);
                    }
                }
            }
        }
    }

    /// Direct reference transfer for a valid linear premultiplied channel.
    private static int expected(float c, float a, SceneAlphaMode mode, ColorSpace space) {
        float v = c * a;
        if (mode == SceneAlphaMode.STRAIGHT && a != 0) v *= 1 / a;
        if (space == ColorSpace.SRGB) {
            v = mode == SceneAlphaMode.PREMULTIPLIED && a != 0
                    ? Color.linearToSrgb(v / a) * a : Color.linearToSrgb(v);
        }
        return Math.round(v * 255);
    }

    /// Exhausts byte pairs, including noncanonical channels above alpha and the zero-alpha row.
    @Test
    void premultipliedDecoding() {
        var input = new byte[256 * 256 * 4];
        for (int i = 0; i < 65536; i++) {
            input[4 * i] = (byte) i;
            input[4 * i + 3] = (byte) (i >>> 8);
        }
        var list = DisplayList.record(c -> c.drawImage(IMAGE, new Rect(0, 0, 256, 256)));
        var renderer = new CpuRenderer();
        var result = new byte[input.length];
        var dest = CpuRenderTarget.of(MemorySegment.ofArray(result), 256, 256, 1024,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.LINEAR_SRGB);
        for (var space : new ColorSpace[]{ColorSpace.SRGB, ColorSpace.LINEAR_SRGB}) {
            var image = new SceneImageView(MemorySegment.ofArray(input), 256, 256, 1024,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, space);
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dest,
                    new SceneRenderResources(id -> image, GlyphOutlineResolver.EMPTY));
            for (int a = 0; a <= 255; a++) {
                for (int c = 0; c <= 255; c++) {
                    float alpha = a / 255f;
                    float value = a == 0 ? 0 : Math.min(1, c / (255 * alpha));
                    if (space == ColorSpace.SRGB) value = Color.srgbToLinear(value);
                    int p = 4 * (a * 256 + c);
                    assertEquals(Math.round(value * alpha * 255), result[p] & 255);
                    assertEquals(a, result[p + 3] & 255);
                }
            }
        }
    }

    /// A one-to-one transfer ignores stored alpha, honors padded rows and stops at the crop edges.
    @Test
    void opaqueSubregion() {
        int w = 79, h = 45, stride = 4 * w + 5;
        var source = new byte[stride * h];
        new java.util.Random(425).nextBytes(source);
        var renderer = new CpuRenderer();
        for (var space : new ColorSpace[]{ColorSpace.SRGB, ColorSpace.LINEAR_SRGB}) {
            for (var layout : new ScenePixelFormat[]{ScenePixelFormat.RGBA8_UNORM, ScenePixelFormat.BGRA8_UNORM}) {
                var image = new SceneImageView(MemorySegment.ofArray(source), w, h, stride, layout, SceneAlphaMode.OPAQUE, space);
                var resources = new SceneRenderResources(id -> image, GlyphOutlineResolver.EMPTY);
                var result = new byte[w * h * 4];
                var dst = CpuRenderTarget.of(MemorySegment.ofArray(result), w, h, w * 4, ScenePixelFormat.RGBA8_UNORM,
                        SceneAlphaMode.PREMULTIPLIED, space);
                for (var mode : ImageSampling.values()) {
                    var list = DisplayList.record(c -> c.withTransform(Affine.translate(3, 5), v ->
                            v.drawImage(IMAGE, new Rect(2, 1, 70, 35), new Rect(6, 3, 70, 35), mode, 1)));
                    renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dst, resources);
                    int red = layout == ScenePixelFormat.RGBA8_UNORM ? 0 : 2;
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            int p = (y * w + x) * 4;
                            if (x < 5 || x >= 75 || y < 6 || y >= 41) {
                                assertEquals(0, result[p + 3]);
                                continue;
                            }
                            int q = (y - 3) * stride + (x + 1) * 4;
                            assertEquals(source[q + red], result[p]);
                            assertEquals(source[q + 1], result[p + 1]);
                            assertEquals(source[q + 2 - red], result[p + 2]);
                            assertEquals(255, result[p + 3] & 255);
                        }
                    }
                }
            }
        }
    }

    /// The two middle Catmull-Rom weights are both 9/16 at the half phase.
    @Test
    void cubicFootprint() {
        var source = new byte[6 * 6 * 4];
        for (int i = 0; i < 36; i++) {
            source[i * 4 + 1] = (byte) 255;
            if (i % 6 == 0 || i % 6 == 5 || i < 6 || i >= 30) source[i * 4 + 3] = (byte) 255;
        }
        int p = (2 * 6 + 2) * 4;
        source[p] = source[p + 3] = (byte) 255;
        source[p + 1] = 0;
        var input = new SceneImageView(MemorySegment.ofArray(source), 6, 6, 24,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        var resources = new SceneRenderResources(id -> input, GlyphOutlineResolver.EMPTY);
        var renderer = new CpuRenderer();
        var output = new byte[7 * 7 * 4];
        var target = CpuRenderTarget.of(MemorySegment.ofArray(output), 7, 7, 28, ScenePixelFormat.RGBA8_UNORM,
                SceneAlphaMode.PREMULTIPLIED, ColorSpace.LINEAR_SRGB);
        for (var filter : new ImageSampling[]{ImageSampling.LINEAR, ImageSampling.BICUBIC}) {
            var list = DisplayList.record(c -> c.drawImage(IMAGE, new Rect(0, 0, 7, 7), new Rect(1, 1, 4, 4), filter, 1));
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, target, resources);
            assertEquals(filter == ImageSampling.LINEAR ? 64 : 81, output[24 * 4] & 255);
            for (int i = 0; i < output.length; i += 4) {
                assertEquals(output[i], output[i + 3]);
                assertEquals(0, output[i + 1]);
            }
        }
    }

    /// Cached taps are specific to the borrowed pixels of one draw.
    @Test
    void updatedCubicPixels() {
        int w = 129, h = 11;
        var pixels = new byte[w * h * 4];
        var input = new SceneImageView(MemorySegment.ofArray(pixels), w, h, w * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
        var resources = new SceneRenderResources(id -> input, GlyphOutlineResolver.EMPTY);
        var renderer = new CpuRenderer();
        var list = DisplayList.record(c -> c.drawImage(IMAGE, new Rect(0, 0, 96, 96),
                null, ImageSampling.BICUBIC, 1));
        byte[] data = new byte[96 * 96 * 4], reference = new byte[data.length];
        var dst = target(MemorySegment.ofArray(data), 96, 96);
        var expected = target(MemorySegment.ofArray(reference), 96, 96);
        var random = new java.util.Random(116);
        for (int frame = 0; frame < 4; frame++) {
            random.nextBytes(pixels);
            if (frame == 2) java.util.Arrays.fill(pixels, (byte) 0);
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dst, resources);
            new CpuRenderer(1).renderDisplayList(list, Color.TRANSPARENT, 1, expected, resources);
            assertArrayEquals(reference, data);
        }
    }

    /// A narrow source column contributes by area even if no destination center lands on it.
    @Test
    void cubicMinification() {
        var data = new byte[17 * 9 * 4];
        var input = new SceneImageView(MemorySegment.ofArray(data), 17, 9, 68,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        var resources = new SceneRenderResources(id -> input, GlyphOutlineResolver.EMPTY);
        var renderer = new CpuRenderer();
        var output = new byte[2 * 4];
        var dst = CpuRenderTarget.of(MemorySegment.ofArray(output), 2, 1, 8, ScenePixelFormat.RGBA8_UNORM,
                SceneAlphaMode.PREMULTIPLIED, ColorSpace.LINEAR_SRGB);
        var list = DisplayList.record(c -> c.drawImage(IMAGE, new Rect(0, 0, 2, 1),
                new Rect(1, 0, 15, 9), ImageSampling.BICUBIC, 1));
        for (int x : new int[]{0, 1, 8, 15, 16}) {
            java.util.Arrays.fill(data, (byte) 0);
            for (int y = 0; y < 9; y++) {
                int p = (y * 17 + x) * 4;
                data[p] = data[p + 3] = (byte) 255;
            }
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dst, resources);
            int left = x == 1 ? 34 : x == 8 ? 17 : 0;
            int right = x == 15 ? 34 : x == 8 ? 17 : 0;
            assertArrayEquals(new byte[]{(byte) left, 0, 0, (byte) left, (byte) right, 0, 0, (byte) right}, output);
        }
    }

    /// Axis-aligned rows must match the general masked sampler, including reversed axes and crops.
    @Test
    void scaledRows() {
        int w = 103, h = 67;
        var data = new byte[w * h * 4];
        new java.util.Random(4531).nextBytes(data);
        var renderer = new CpuRenderer();
        var result = new byte[96 * 96 * 4];
        var reference = new byte[result.length];
        var a = target(MemorySegment.ofArray(result), 96, 96);
        var b = target(MemorySegment.ofArray(reference), 96, 96);
        var clear = Color.linearSrgb(0.7f, 0.3f, 0.5f, 0.63f);
        for (var mode : SceneAlphaMode.values()) {
            var source = new SceneImageView(MemorySegment.ofArray(data), w, h, w * 4, ScenePixelFormat.BGRA8_UNORM,
                    mode, ColorSpace.SRGB);
            var resources = new SceneRenderResources(id -> source, GlyphOutlineResolver.EMPTY);
            for (var sampling : new ImageSampling[]{ImageSampling.NEAREST, ImageSampling.LINEAR}) {
                for (var transform : new Affine[]{Affine.IDENTITY, new Affine(-0.8f, 0, 95, 0, -1.2f, 91)}) {
                    var image = DisplayList.record(c -> c.withTransform(transform, v ->
                            v.drawImage(IMAGE, new Rect(1.5f, 2, 90, 83), new Rect(2.7f, 1.4f, 97.3f, 62.9f),
                                    sampling, 0.75f)));
                    var masked = DisplayList.record(c -> {
                        for (int x = 0; x < 96; x += 8)
                            c.withClip(new Rect(x, 0, 8, 96), v -> v.drawDisplayList(image));
                    });
                    renderer.renderDisplayList(image, clear, 1, a, resources);
                    renderer.renderDisplayList(masked, clear, 1, b, resources);
                    assertArrayEquals(reference, result);
                }
            }
        }
    }

    /// A rotated subregion crosses tile boundaries and visits padded source rows in reverse order.
    @Test
    void rotatedSubregion() {
        int stride = 4 * 45 + 1;
        try (var arena = Arena.ofConfined()) {
            for (var source : new MemorySegment[]{MemorySegment.ofArray(new byte[55 * stride + 1]),
                    arena.allocate(55 * stride + 1)}) {
                var data = source.asSlice(1);
                for (int y = 0; y < 55; y++) {
                    for (int x = 0; x < 45; x++) {
                        int p = y * stride + x * 4;
                        data.set(ValueLayout.JAVA_BYTE, p, (byte) y);
                        data.set(ValueLayout.JAVA_BYTE, p + 1, (byte) (x + y));
                        data.set(ValueLayout.JAVA_BYTE, p + 2, (byte) x);
                        data.set(ValueLayout.JAVA_BYTE, p + 3, (byte) 0);
                    }
                }
                var image = new SceneImageView(data, 45, 55, stride, ScenePixelFormat.BGRA8_UNORM,
                        SceneAlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB);
                var resources = new SceneRenderResources(id -> image, GlyphOutlineResolver.EMPTY);
                var renderer = new CpuRenderer();
                for (var mode : ImageSampling.values()) {
                    var list = DisplayList.record(c -> c.withTransform(new Affine(0, -1, 48, 1, 0, 0),
                            v -> v.drawImage(IMAGE, new Rect(0, 0, 40, 48), new Rect(2, 3, 40, 48), mode, 1)));
                    var result = new byte[48 * 40 * 4];
                    renderer.renderDisplayList(list, Color.TRANSPARENT, 1,
                            target(MemorySegment.ofArray(result), 48, 40), resources);
                    for (int y = 0; y < 40; y++) for (int x = 0; x < 48; x++) {
                        int p = 4 * (48 * y + x);
                        int u = 2 + y, v = 3 + 47 - x;
                        assertEquals(u, result[p] & 255);
                        assertEquals(u + v, result[p + 1] & 255);
                        assertEquals(v, result[p + 2] & 255);
                        assertEquals(255, result[p + 3] & 255);
                    }
                }
            }
        }
    }
}
