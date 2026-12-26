package cloud.oruto.render.cpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Affine;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.render.cpu.*;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.ImageSampling;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static cloud.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Checks source filtering, byte order and borrowed memory layout.
@NotNullByDefault
class ImageSamplingTest {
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
                CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.PREMULTIPLIED, ColorSpace.LINEAR_SRGB);
        for (var space : new ColorSpace[]{ColorSpace.SRGB, ColorSpace.LINEAR_SRGB}) {
            var image = new ImageView(MemorySegment.ofArray(input), 256, 256, 1024,
                    CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.PREMULTIPLIED, space);
            renderer.renderDisplayList(list, Color.TRANSPARENT, 1, dest,
                    new RenderResources(id -> image, GlyphOutlineResolver.EMPTY));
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
                var image = new ImageView(data, 45, 55, stride, CpuPixelFormat.BGRA8_UNORM,
                        CpuAlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB);
                var resources = new RenderResources(id -> image, GlyphOutlineResolver.EMPTY);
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
