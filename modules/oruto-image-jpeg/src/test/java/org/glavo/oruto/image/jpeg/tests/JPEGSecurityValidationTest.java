package org.glavo.oruto.image.jpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.jpeg.internal.JPEGHuffmanTable;
import org.junit.jupiter.api.Test;

/// Hardening tests verifying crafted JPEG inputs fail cleanly with domain exceptions.
final class JPEGSecurityValidationTest {
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    @Test
    void rejectsMalformedHeadersAndOversubscribedHuffmanTablesAndOobExif() {
        // Truncated SOI only.
        assertThrows(CorruptImageException.class,
                () -> new org.glavo.oruto.image.jpeg.JPEGImageDecoder()
                        .readHeader(MemorySegment.ofArray(new byte[]{(byte) 0xFF, (byte) 0xD8})));

        // Zero-dimension SOF0.
        byte[] zeroDim = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC0, 0, 11, 8, 0, 0, 0, 8, 1, 1, 0x11, 0,
                (byte) 0xFF, (byte) 0xD9};
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(zeroDim)));

        // Segment length past EOF.
        byte[] oobSeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x01, 0x00, 0, 0};
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(oobSeg)));

        // Oversubscribed Huffman table (3 codes of length 1).
        int[] badCounts = {3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        int[] badVals = {0, 1, 2};
        assertThrows(CorruptImageException.class, () -> new JPEGHuffmanTable(badCounts, badVals));

        // Out-of-bounds EXIF IFD0 offset.
        byte[] oobExif = {
                (byte) 0xFF, (byte) 0xD8,
                (byte) 0xFF, (byte) 0xE1, 0, 16,
                'E', 'x', 'i', 'f', 0, 0,
                'I', 'I', 42, 0, 99, 0, 0, 0,
                (byte) 0xFF, (byte) 0xD9
        };
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(oobExif)));
    }
}
