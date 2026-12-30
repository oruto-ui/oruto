package org.glavo.oruto.image.system.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.system.internal.SystemImageSignatures;
import org.junit.jupiter.api.Test;

/// Verifies pure-Java signature probing and non-collision across all supported OS image formats.
final class SystemImageSignaturesTest {
    private static MemorySegment seg(int... bytes) {
        byte[] arr = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) arr[i] = (byte) bytes[i];
        return MemorySegment.ofArray(arr);
    }

    @Test
    void detectsAllSupportedFormatsWithoutCollisions() {
        assertEquals(ImageFormat.BMP, SystemImageSignatures.detect(seg('B', 'M', 0, 0)));
        assertEquals(ImageFormat.ICO, SystemImageSignatures.detect(seg(0, 0, 1, 0, 1, 0)));
        assertEquals(ImageFormat.GIF, SystemImageSignatures.detect(seg('G', 'I', 'F', '8', '7', 'a')));
        assertEquals(ImageFormat.GIF, SystemImageSignatures.detect(seg('G', 'I', 'F', '8', '9', 'a')));
        assertEquals(ImageFormat.WEBP, SystemImageSignatures.detect(
                seg('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P')));
        assertEquals(ImageFormat.AVIF, SystemImageSignatures.detect(
                seg(0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'a', 'v', 'i', 'f')));
        assertEquals(ImageFormat.HEIF, SystemImageSignatures.detect(
                seg(0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'h', 'e', 'i', 'c')));
        assertEquals(ImageFormat.JXL, SystemImageSignatures.detect(seg(0xFF, 0x0A, 0, 0)));
        assertEquals(ImageFormat.JXL, SystemImageSignatures.detect(
                seg(0, 0, 0, 0x0C, 'J', 'X', 'L', ' ', 0x0D, 0x0A, 0x87, 0x0A)));
        assertEquals(ImageFormat.JPEG, SystemImageSignatures.detect(seg(0xFF, 0xD8, 0xFF, 0xE0)));
        assertEquals(ImageFormat.PNG, SystemImageSignatures.detect(
                seg(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)));
    }

    @Test
    void rejectsShortOrUnknownPrefixes() {
        assertNull(SystemImageSignatures.detect(seg()));
        assertNull(SystemImageSignatures.detect(seg('B')));
        assertNull(SystemImageSignatures.detect(seg('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E')));
        assertNull(SystemImageSignatures.detect(seg(0, 0, 0, 0)));
    }
}
