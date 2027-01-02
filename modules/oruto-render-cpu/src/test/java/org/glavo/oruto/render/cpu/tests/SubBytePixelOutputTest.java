package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRegionConstraints;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.glavo.oruto.scene.resource.ScenePixelFormat.*;
import static org.junit.jupiter.api.Assertions.*;

/// Tests MSB-first packing, uniform fills, Bayer dithering vs thresholding, rotations,
/// and sub-byte alignment invariants for {@code I1}, {@code I2}, and {@code I4}.
@NotNullByDefault
final class SubBytePixelOutputTest {
    /// Extracts the quantized MSB-first sample at {@code (x, y)} from a packed buffer.
    private static int sample(MemorySegment seg, int stride, ScenePixelFormat format, int x, int y) {
        int bits = format.bitsPerPixel();
        int ppb = format.requiredXAlignment();
        int b = seg.get(JAVA_BYTE, (long) y * stride + (x / ppb)) & 0xFF;
        int pos = x % ppb;
        int shift = (ppb - 1 - pos) * bits;
        return (b >>> shift) & ((1 << bits) - 1);
    }

    /// Extracts the quantized MSB-first sample from a heap byte array.
    private static int sample(byte[] buf, int stride, ScenePixelFormat format, int x, int y) {
        int bits = format.bitsPerPixel();
        int ppb = format.requiredXAlignment();
        int b = buf[y * stride + (x / ppb)] & 0xFF;
        int pos = x % ppb;
        int shift = (ppb - 1 - pos) * bits;
        return (b >>> shift) & ((1 << bits) - 1);
    }

    /// Verifies exact bit metadata, row byte calculation, and bytesPerPixel rejection.
    @Test
    void layoutMetadataAndSubByteGuard() {
        assertEquals(1, SoftwarePixelLayout.I1.bitsPerPixel());
        assertEquals(2, SoftwarePixelLayout.I2.bitsPerPixel());
        assertEquals(4, SoftwarePixelLayout.I4.bitsPerPixel());
        assertTrue(SoftwarePixelLayout.I1.isSubByte());
        assertTrue(SoftwarePixelLayout.I2.isSubByte());
        assertTrue(SoftwarePixelLayout.I4.isSubByte());
        assertFalse(SoftwarePixelLayout.L8_UNORM.isSubByte());

        assertEquals(8, SoftwarePixelLayout.I1.requiredXAlignment());
        assertEquals(4, SoftwarePixelLayout.I2.requiredXAlignment());
        assertEquals(2, SoftwarePixelLayout.I4.requiredXAlignment());
        assertEquals(1, SoftwarePixelLayout.L8_UNORM.requiredXAlignment());

        assertEquals(1, SoftwarePixelLayout.I1.packedRowBytes(1));
        assertEquals(1, SoftwarePixelLayout.I1.packedRowBytes(8));
        assertEquals(2, SoftwarePixelLayout.I1.packedRowBytes(9));
        assertEquals(3, SoftwarePixelLayout.I2.packedRowBytes(9));
        assertEquals(5, SoftwarePixelLayout.I4.packedRowBytes(9));
        assertEquals(0, SoftwarePixelLayout.I1.packedRowBytes(0));
        assertThrows(IllegalArgumentException.class, () -> SoftwarePixelLayout.I1.packedRowBytes(-1));

        for (var sub : List.of(SoftwarePixelLayout.I1, SoftwarePixelLayout.I2, SoftwarePixelLayout.I4)) {
            assertThrows(UnsupportedOperationException.class, sub::bytesPerPixel);
        }
        for (var sub : List.of(I1, I2, I4)) {
            assertTrue(sub.isSubByte());
            assertThrows(UnsupportedOperationException.class, sub::bytesPerPixel);
        }
        assertEquals(8, I1.requiredXAlignment());
        assertEquals(4, I2.requiredXAlignment());
        assertEquals(2, I4.requiredXAlignment());
    }

    /// Rejects misaligned alignX on sub-byte layouts in SoftwareRegionConstraints.
    @Test
    void rejectsMisalignedSubByteAlignX() {
        assertThrows(IllegalArgumentException.class, () ->
                new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I1, false, false, true)
                        .withAlignment(1, 1));
        assertThrows(IllegalArgumentException.class, () ->
                new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I1, false, false, true)
                        .withAlignment(4, 1));
        assertThrows(IllegalArgumentException.class, () ->
                new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I2, false, false, true)
                        .withAlignment(2, 1));
        assertThrows(IllegalArgumentException.class, () ->
                new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I4, false, false, true)
                        .withAlignment(1, 1));
        assertThrows(IllegalArgumentException.class, () ->
                new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I4, false, false, true)
                        .withAlignment(3, 1));

        // Exact multiples are accepted.
        assertEquals(8, new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I1, false, false, true)
                .withAlignment(8, 8).alignX());
        assertEquals(8, new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I2, false, false, true)
                .withAlignment(8, 4).alignX());
        assertEquals(6, new SoftwareRegionConstraints(4096, 0, 0, SoftwarePixelLayout.I4, false, false, true)
                .withAlignment(6, 2).alignX());
    }

    /// Verifies exact MSB-first bit packing and repeated solid-color uniform patterns.
    @Test
    void msbFirstPackingAndUniformFills() {
        var renderer = new CPURenderer(1);

        // Solid uniform fills (non-dithered exercises TilePixelOutput.writeUniform).
        int w = 16, h = 8;
        byte[] i1Black = new byte[I1.packedRowBytes(w) * h];
        byte[] i1White = new byte[I1.packedRowBytes(w) * h];
        renderer.render(Scene.of(1, new Size(w, h), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, DisplayList.record(_ -> {}))),
                CPURenderTarget.of(MemorySegment.ofArray(i1Black), w, h, I1.packedRowBytes(w), I1, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, false));
        renderer.render(Scene.of(2, new Size(w, h), 1f, Color.WHITE, new DisplayListNode(1, Point.ZERO, DisplayList.record(_ -> {}))),
                CPURenderTarget.of(MemorySegment.ofArray(i1White), w, h, I1.packedRowBytes(w), I1, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, false));
        for (byte b : i1Black) assertEquals((byte) 0x00, b);
        for (byte b : i1White) assertEquals((byte) 0xFF, b);

        // I2 uniform levels: 0x00, 0x55, 0xAA, 0xFF.
        byte[] expectedI2 = {(byte) 0x00, (byte) 0x55, (byte) 0xAA, (byte) 0xFF};
        for (int q = 0; q < 4; q++) {
            float srgb = q / 3f;
            byte[] buf = new byte[I2.packedRowBytes(w) * h];
            renderer.render(Scene.of(10 + q, new Size(w, h), 1f, Color.srgb(srgb, srgb, srgb),
                            new DisplayListNode(1, Point.ZERO, DisplayList.record(_ -> {}))),
                    CPURenderTarget.of(MemorySegment.ofArray(buf), w, h, I2.packedRowBytes(w), I2, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, false));
            for (byte b : buf) assertEquals(expectedI2[q], b, "I2 level " + q);
        }

        // I4 uniform levels: duplicated nibble.
        for (int q = 0; q < 16; q++) {
            float srgb = q / 15f;
            byte expected = (byte) ((q << 4) | q);
            byte[] buf = new byte[I4.packedRowBytes(w) * h];
            renderer.render(Scene.of(20 + q, new Size(w, h), 1f, Color.srgb(srgb, srgb, srgb),
                            new DisplayListNode(1, Point.ZERO, DisplayList.record(_ -> {}))),
                    CPURenderTarget.of(MemorySegment.ofArray(buf), w, h, I4.packedRowBytes(w), I4, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, false));
            for (byte b : buf) assertEquals(expected, b, "I4 level " + q);
        }

        // Explicit MSB-first pattern: pixels 0,2,3 white (10110000 = 0xB0) in I1.
        var pattern = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 1, 1), Brush.solid(Color.WHITE));
            c.fillRect(new Rect(2, 0, 2, 1), Brush.solid(Color.WHITE));
        });
        byte[] out = new byte[I1.packedRowBytes(8)];
        renderer.render(Scene.of(50, new Size(8, 1), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, pattern)),
                CPURenderTarget.of(MemorySegment.ofArray(out), 8, 1, 1, I1, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, false));
        assertEquals((byte) 0b10110000, out[0]);
    }

    /// Verifies Bayer dithering produces mixed halftone levels on 50% gray while threshold mode stays uniform.
    @Test
    void bayerDitheringVsThreshold() {
        var renderer = new CPURenderer(1);
        int w = 16, h = 16;
        var gray = Scene.of(1, new Size(w, h), 1f, Color.srgb(0.45f, 0.45f, 0.45f),
                new DisplayListNode(1, Point.ZERO, DisplayList.record(_ -> {})));

        byte[] crisp = new byte[I1.packedRowBytes(w) * h];
        byte[] dithered = new byte[I1.packedRowBytes(w) * h];
        renderer.render(gray, CPURenderTarget.of(MemorySegment.ofArray(crisp), w, h, I1.packedRowBytes(w),
                I1, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, false));
        renderer.render(gray, CPURenderTarget.of(MemorySegment.ofArray(dithered), w, h, I1.packedRowBytes(w),
                I1, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, true));

        for (byte b : crisp) assertEquals((byte) 0x00, b);
        int ones = 0;
        for (byte b : dithered) ones += Integer.bitCount(b & 0xFF);
        assertTrue(ones > 64 && ones < 192, "Expected balanced Bayer halftone for 45% sRGB, got ones=" + ones);
    }

    /// Verifies exact pixel-for-pixel rotation across 0/90/180/270 degrees (including prime unaligned sizes).
    @Test
    void allRotationsExactForSubByteFormats() {
        int w = 67, h = 53;
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 33, 27), Brush.solid(Color.WHITE));
            c.fillRect(new Rect(33, 0, 34, 27), Brush.solid(Color.srgb(0.65f, 0.65f, 0.65f)));
            c.fillRect(new Rect(0, 27, 33, 26), Brush.solid(Color.srgb(0.30f, 0.30f, 0.30f)));
            c.fillRect(new Rect(11, 9, 13, 7), Brush.solid(Color.BLACK));
            c.fillRect(new Rect(41, 35, 19, 11), Brush.solid(Color.WHITE));
        });
        var scene = Scene.of(1, new Size(w, h), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
        var renderer = new CPURenderer(4);
        var partial = DamageRegion.of(new Rect(9, 7, 25, 21));

        for (var format : List.of(I1, I2, I4)) {
            int baseStride = format.packedRowBytes(w);
            byte[] base = new byte[baseStride * h];
            new CPURenderer(1).render(scene, CPURenderTarget.of(MemorySegment.ofArray(base), w, h, baseStride,
                    format, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, true, SurfaceRotation.DEGREES_0));

            for (var rot : SurfaceRotation.values()) {
                int sw = rot.scanoutWidth(w, h);
                int sh = rot.scanoutHeight(w, h);
                int stride = format.packedRowBytes(sw) + 3;
                try (var arena = Arena.ofShared()) {
                    var seg = arena.allocate((long) stride * sh);
                    seg.fill((byte) 0x5A);
                    renderer.render(scene, CPURenderTarget.of(seg, w, h, stride,
                            format, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, true, rot));
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            int dx = switch (rot) {
                                case DEGREES_0 -> x;
                                case DEGREES_90 -> h - 1 - y;
                                case DEGREES_180 -> w - 1 - x;
                                case DEGREES_270 -> y;
                            };
                            int dy = switch (rot) {
                                case DEGREES_0 -> y;
                                case DEGREES_90 -> x;
                                case DEGREES_180 -> h - 1 - y;
                                case DEGREES_270 -> w - 1 - x;
                            };
                            int want = sample(base, baseStride, format, x, y);
                            int got = sample(seg, stride, format, dx, dy);
                            int px = x, py = y;
                            assertEquals(want, got, () -> "Mismatch " + format + " " + rot + " at (" + px + "," + py + ")");
                        }
                    }

                    // Ensure partial damage also stays consistent without throwing.
                    var pSeg = arena.allocate((long) stride * sh);
                    renderer.render(scene, CPURenderTarget.of(pSeg, w, h, stride,
                            format, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, true, rot),
                            SceneRenderResources.EMPTY, partial);
                }
            }
        }
    }
}
