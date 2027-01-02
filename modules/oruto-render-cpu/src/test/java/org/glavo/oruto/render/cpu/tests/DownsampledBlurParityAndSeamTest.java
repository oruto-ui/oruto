package org.glavo.oruto.render.cpu.tests;

import com.sun.management.ThreadMXBean;
import java.lang.foreign.MemorySegment;
import java.lang.management.ManagementFactory;
import java.util.Random;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.render.cpu.tests.RenderFixtures.IMAGE;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.target;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies zero tile-boundary seams, zero steady-state allocations, and Gaussian energy parity
/// for multi-level downsampled blur across small and large radii.
@NotNullByDefault
final class DownsampledBlurParityAndSeamTest {
    /// Ensures adjacent 32x32 tiles agree bit-for-bit across tile splits at radii 4, 12, 24, and 48 px.
    @Test
    void zeroTileBoundarySeamsForGlassAndLayerBlur() {
        int w = 160;
        int h = 160;
        var backdrop = DisplayList.record(c -> {
            // High-contrast checkerboard crossing every 32x32 tile boundary.
            for (int y = 0; y < h; y += 8) {
                for (int x = 0; x < w; x += 8) {
                    boolean even = ((x / 8) + (y / 8)) % 2 == 0;
                    c.fillRect(new Rect(x, y, 8, 8),
                            Brush.solid(even ? Color.srgb(0.95f, 0.2f, 0.15f) : Color.srgb(0.1f, 0.35f, 0.9f)));
                }
            }
        });
        int[] radii = {4, 12, 24, 48};
        var renderer = new CPURenderer(1);
        for (int radius : radii) {
            var glassList = DisplayList.record(c -> {
                c.drawDisplayList(backdrop);
                c.drawOpticalGlass(RoundedRect.of(8, 8, w - 16, h - 16, 12),
                        OpticalGlassSpec.frosted(radius, Color.srgb(1f, 1f, 1f, 0.08f)));
            });
            var layerList = DisplayList.record(c -> {
                c.drawDisplayList(backdrop);
                c.withLayer(new LayerSpec(1f, BlendMode.SRC_OVER, new Rect(8, 8, w - 16, h - 16), radius), v -> {});
            });

            var fullGlass = renderToBytes(renderer, glassList, w, h);
            var fullLayer = renderToBytes(renderer, layerList, w, h);
            if (radius > 8) {
                assertNoSharpTileSeam(fullGlass, w, h, "glass radius=" + radius);
                assertNoSharpTileSeam(fullLayer, w, h, "layer radius=" + radius);
            }

            // Partial-damage single-tile renders must agree bit-for-bit with full-frame renders.
            var glassScene = Scene.of(radius, new Size(w, h), 1f, Color.BLACK,
                    new DisplayListNode(1, Point.ZERO, glassList));
            var layerScene = Scene.of(radius, new Size(w, h), 1f, Color.BLACK,
                    new DisplayListNode(1, Point.ZERO, layerList));
            var glassTile = new byte[w * h * 4];
            var layerTile = new byte[w * h * 4];
            renderer.render(glassScene, target(MemorySegment.ofArray(glassTile), w, h),
                    SceneRenderResources.EMPTY, new Rect(32, 32, 32, 32));
            renderer.render(layerScene, target(MemorySegment.ofArray(layerTile), w, h),
                    SceneRenderResources.EMPTY, new Rect(32, 32, 32, 32));
            for (int y = 32; y < 64; y++) {
                for (int x = 32; x < 64; x++) {
                    int p = (y * w + x) * 4;
                    assertEquals(fullGlass[p], glassTile[p], "glass R mismatch at (" + x + "," + y + ") r=" + radius);
                    assertEquals(fullGlass[p + 1], glassTile[p + 1], "glass G mismatch at (" + x + "," + y + ") r=" + radius);
                    assertEquals(fullGlass[p + 2], glassTile[p + 2], "glass B mismatch at (" + x + "," + y + ") r=" + radius);
                    assertEquals(fullGlass[p + 3], glassTile[p + 3], "glass A mismatch at (" + x + "," + y + ") r=" + radius);
                    assertEquals(fullLayer[p], layerTile[p], "layer R mismatch at (" + x + "," + y + ") r=" + radius);
                    assertEquals(fullLayer[p + 1], layerTile[p + 1], "layer G mismatch at (" + x + "," + y + ") r=" + radius);
                    assertEquals(fullLayer[p + 2], layerTile[p + 2], "layer B mismatch at (" + x + "," + y + ") r=" + radius);
                    assertEquals(fullLayer[p + 3], layerTile[p + 3], "layer A mismatch at (" + x + "," + y + ") r=" + radius);
                }
            }
        }
    }

    /// Ensures downsampled layer blur matches full-resolution 3-pass box blur mean and peak energy.
    @Test
    void energyParityMatchesFullResolutionBoxBlur() {
        int w = 192;
        int h = 192;
        var rng = new Random(207);
        byte[] imgBytes = new byte[w * h * 4];
        float[] src = new float[w * h * 4];
        for (int i = 0; i < w * h; i++) {
            int r = rng.nextInt(200);
            int g = rng.nextInt(200);
            int b = rng.nextInt(200);
            imgBytes[i * 4] = (byte) r;
            imgBytes[i * 4 + 1] = (byte) g;
            imgBytes[i * 4 + 2] = (byte) b;
            imgBytes[i * 4 + 3] = (byte) 255;
            src[i * 4] = r / 255f;
            src[i * 4 + 1] = g / 255f;
            src[i * 4 + 2] = b / 255f;
            src[i * 4 + 3] = 1f;
        }
        // Bright impulse at the center for peak-energy verification.
        int center = (h / 2) * w + (w / 2);
        imgBytes[center * 4] = imgBytes[center * 4 + 1] = imgBytes[center * 4 + 2] = (byte) 255;
        src[center * 4] = src[center * 4 + 1] = src[center * 4 + 2] = 1f;

        var image = new SceneImageView(MemorySegment.ofArray(imgBytes), w, h, w * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE,
                org.glavo.oruto.base.color.ColorSpace.LINEAR_SRGB);
        var resources = new SceneRenderResources(id -> image, GlyphOutlineResolver.EMPTY);
        var renderer = new CPURenderer(1);
        byte[] outBytes = new byte[w * h * 4];
        var dst = CPURenderTarget.of(MemorySegment.ofArray(outBytes), w, h, w * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED,
                org.glavo.oruto.base.color.ColorSpace.LINEAR_SRGB);

        for (int radius : new int[]{12, 24, 48}) {
            var list = DisplayList.record(c -> {
                c.drawImage(IMAGE, new Rect(0, 0, w, h), null, ImageSampling.NEAREST, 1f);
                c.withLayer(new LayerSpec(1f, BlendMode.SRC_OVER, new Rect(0, 0, w, h), radius), v -> {});
            });
            renderer.renderDisplayList(list, Color.BLACK, 1f, dst, resources);

            float[] ref = src.clone();
            fullResThreeBoxBlur(ref, w, h, radius);

            double sumRef = 0, sumActual = 0;
            double peakRef = 0, peakActual = 0;
            double maxDiff = 0;
            for (int i = 0; i < w * h; i++) {
                int o = i * 4;
                double lumRef = 0.2126 * ref[o] + 0.7152 * ref[o + 1] + 0.0722 * ref[o + 2];
                double lumAct = 0.2126 * ((outBytes[o] & 255) / 255.0)
                        + 0.7152 * ((outBytes[o + 1] & 255) / 255.0)
                        + 0.0722 * ((outBytes[o + 2] & 255) / 255.0);
                sumRef += lumRef;
                sumActual += lumAct;
                peakRef = Math.max(peakRef, lumRef);
                peakActual = Math.max(peakActual, lumAct);
                maxDiff = Math.max(maxDiff, Math.abs(lumRef - lumAct));
            }
            assertEquals(sumRef / (w * h), sumActual / (w * h), 0.01, "Mean energy mismatch at radius=" + radius);
            assertEquals(peakRef, peakActual, 0.08, "Peak energy mismatch at radius=" + radius);
            assertTrue(maxDiff < 0.08, "Max luminance diff too high at radius=" + radius + ": " + maxDiff);
        }
    }

    /// Confirms large-radius downsampled optical glass blur performs zero steady-state heap allocations per frame.
    @Test
    void zeroSteadyStateHeapAllocationsForLargeRadiusGlass() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);

        int w = 160;
        int h = 160;
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, w, h), Brush.solid(Color.srgb(0.2f, 0.4f, 0.8f)));
            c.fillRect(new Rect(40, 40, 80, 80), Brush.solid(Color.srgb(0.95f, 0.5f, 0.1f)));
            c.drawOpticalGlass(RoundedRect.of(16, 16, 128, 128, 20),
                    OpticalGlassSpec.frosted(32f, Color.srgb(1f, 1f, 1f, 0.12f)));
        });
        var scene = Scene.of(1, new Size(w, h), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
        var renderer = new CPURenderer(1);
        var buf = new byte[w * h * 4];
        var t = target(MemorySegment.ofArray(buf), w, h);

        for (int i = 0; i < 400; i++) {
            renderer.render(scene, t, SceneRenderResources.EMPTY);
        }
        long before = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 20; i++) {
            renderer.render(scene, t, SceneRenderResources.EMPTY);
        }
        assertEquals(0L, bean.getCurrentThreadAllocatedBytes() - before, "Large-radius glass must allocate 0 B/frame");
    }

    /// Reference full-resolution 3-pass separable box blur with clamped edges.
    private static void fullResThreeBoxBlur(float[] data, int w, int h, int r) {
        float[] tmp = new float[data.length];
        double scale = 1.0 / (2.0 * r + 1.0);
        for (int pass = 0; pass < 3; pass++) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    double sr = 0, sg = 0, sb = 0, sa = 0;
                    for (int k = -r; k <= r; k++) {
                        int sx = Math.clamp(x + k, 0, w - 1);
                        int p = (y * w + sx) * 4;
                        sr += data[p];
                        sg += data[p + 1];
                        sb += data[p + 2];
                        sa += data[p + 3];
                    }
                    int o = (y * w + x) * 4;
                    tmp[o] = (float) (sr * scale);
                    tmp[o + 1] = (float) (sg * scale);
                    tmp[o + 2] = (float) (sb * scale);
                    tmp[o + 3] = (float) (sa * scale);
                }
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    double sr = 0, sg = 0, sb = 0, sa = 0;
                    for (int k = -r; k <= r; k++) {
                        int sy = Math.clamp(y + k, 0, h - 1);
                        int p = (sy * w + x) * 4;
                        sr += tmp[p];
                        sg += tmp[p + 1];
                        sb += tmp[p + 2];
                        sa += tmp[p + 3];
                    }
                    int o = (y * w + x) * 4;
                    data[o] = (float) (sr * scale);
                    data[o + 1] = (float) (sg * scale);
                    data[o + 2] = (float) (sb * scale);
                    data[o + 3] = (float) (sa * scale);
                }
            }
        }
    }

    /// Verifies there is no sudden jump across interior 32-pixel vertical tile boundaries.
    private static void assertNoSharpTileSeam(byte[] pixels, int w, int h, String label) {
        int maxJump = 0;
        for (int bx = 32; bx < w - 32; bx += 32) {
            for (int y = 24; y < h - 24; y++) {
                int p0 = (y * w + bx - 1) * 4;
                int p1 = (y * w + bx) * 4;
                for (int c = 0; c < 3; c++) {
                    int diff = Math.abs((pixels[p0 + c] & 255) - (pixels[p1 + c] & 255));
                    maxJump = Math.max(maxJump, diff);
                }
            }
        }
        assertTrue(maxJump < 45, label + " had sharp seam jump=" + maxJump);
    }

    /// Renders a display list into a fresh RGBA8 byte buffer.
    private static byte[] renderToBytes(CPURenderer renderer, DisplayList list, int w, int h) {
        byte[] buf = new byte[w * h * 4];
        renderer.renderDisplayList(list, Color.BLACK, 1f, target(MemorySegment.ofArray(buf), w, h),
                SceneRenderResources.EMPTY);
        return buf;
    }
}
