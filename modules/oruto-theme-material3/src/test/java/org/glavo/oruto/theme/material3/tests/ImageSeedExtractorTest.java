package org.glavo.oruto.theme.material3.tests;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.theme.material3.color.Hct;
import org.glavo.oruto.theme.material3.color.ImageSeedExtractor;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies pure-Java Wu + Wsmeans + Score seed extraction from `PixelBuffer` images.
@NotNullByDefault
final class ImageSeedExtractorTest {
    /// Extracts the vibrant subject hue while ignoring a large neutral border.
    @Test
    void extractsVibrantSeedIgnoringNeutralBorder() {
        Color fallback = Color.argb8(0xFF6750A4);
        try (PixelBuffer img = PixelBuffer.allocateHeap(64, 64, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            MemorySegment seg = img.segment();
            for (int y = 0; y < 64; y++) {
                long row = img.rowOffset(y);
                for (int x = 0; x < 64; x++) {
                    boolean subject = x >= 20 && x < 44 && y >= 20 && y < 44;
                    int r = subject ? 0 : 220;
                    int g = subject ? 150 : 220;
                    int b = subject ? 136 : 220;
                    long off = row + x * 4L;
                    seg.set(ValueLayout.JAVA_BYTE, off, (byte) r);
                    seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) g);
                    seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) b);
                    seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
                }
            }
            List<Color> seeds = ImageSeedExtractor.extractSeeds(img, 3, fallback);
            assertFalse(seeds.isEmpty());
            Hct expected = Hct.fromColor(Color.srgb8(0, 150, 136, 255));
            Hct actual = Hct.fromColor(seeds.getFirst());
            double diff = Math.abs(actual.hue() - expected.hue());
            diff = Math.min(diff, 360.0 - diff);
            assertTrue(diff < 20.0, () -> "Expected teal hue near " + expected.hue() + " but got " + actual);
        }
    }

    /// Supports BGRA8 pixel format and returns multiple distinct hues when present.
    @Test
    void extractsDistinctSeedsFromBgraBuffer() {
        Color fallback = Color.argb8(0xFF6750A4);
        try (PixelBuffer img = PixelBuffer.allocateHeap(64, 64, PixelFormat.BGRA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            MemorySegment seg = img.segment();
            for (int y = 0; y < 64; y++) {
                long row = img.rowOffset(y);
                for (int x = 0; x < 64; x++) {
                    int r;
                    int g;
                    int b;
                    if (x < 32) {
                        r = 220; g = 60; b = 40;
                    } else {
                        r = 30; g = 100; b = 220;
                    }
                    long off = row + x * 4L;
                    seg.set(ValueLayout.JAVA_BYTE, off, (byte) b);
                    seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) g);
                    seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) r);
                    seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
                }
            }
            List<Color> seeds = ImageSeedExtractor.extractSeeds(img, 2, fallback);
            assertEquals(2, seeds.size());
        }
    }

    /// Falls back cleanly when the image is entirely neutral grayscale.
    @Test
    void fallsBackOnNeutralGrayImage() {
        Color fallback = Color.argb8(0xFF1A73E8);
        try (PixelBuffer img = PixelBuffer.allocateHeap(32, 32, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            MemorySegment seg = img.segment();
            for (int y = 0; y < 32; y++) {
                long row = img.rowOffset(y);
                for (int x = 0; x < 32; x++) {
                    int v = (x + y) * 3;
                    long off = row + x * 4L;
                    seg.set(ValueLayout.JAVA_BYTE, off, (byte) v);
                    seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) v);
                    seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) v);
                    seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
                }
            }
            assertEquals(List.of(fallback), ImageSeedExtractor.extractSeeds(img, 3, fallback));
        }
    }

    /// Quantizes a large bright 128x128 image without 32-bit variance overflow in Wu box splitting.
    @Test
    void extractsSeedsFromLargeBrightImageWithoutOverflow() {
        Color fallback = Color.argb8(0xFF6750A4);
        try (PixelBuffer img = PixelBuffer.allocateHeap(128, 128, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            MemorySegment seg = img.segment();
            for (int y = 0; y < 128; y++) {
                long row = img.rowOffset(y);
                for (int x = 0; x < 128; x++) {
                    int r = 230 + (x % 26);
                    int g = 210 + (y % 46);
                    int b = x < 64 ? 40 : 120;
                    long off = row + x * 4L;
                    seg.set(ValueLayout.JAVA_BYTE, off, (byte) r);
                    seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) g);
                    seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) b);
                    seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
                }
            }
            List<Color> seeds = ImageSeedExtractor.extractSeeds(img, 3, fallback);
            assertFalse(seeds.isEmpty());
            assertNotEquals(fallback, seeds.getFirst());
            Hct primary = Hct.fromColor(seeds.getFirst());
            assertTrue(primary.chroma() >= 5.0, () -> "Expected chromatic seed, got " + primary);
        }
    }
}
