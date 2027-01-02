package org.glavo.oruto.image.ico.tests;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.CodecCapability;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageDecodeCancelledException;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageFrame;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.ico.CURImageDecoder;
import org.glavo.oruto.image.ico.ICOEntrySpec;
import org.glavo.oruto.image.ico.ICOImageCodecProvider;
import org.glavo.oruto.image.ico.ICOImageDecoder;
import org.glavo.oruto.image.ico.MultiImageICOEncoder;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Unit, round-trip, and malformed-input tests for the pure-Java ICO and CUR multi-image codec.
@NotNullByDefault
class ICOAndCURCodecTest {
    /// Default codec registry discovering pure-Java ICO, CUR, and PNG providers.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();
    /// Little-endian 16-bit layout for constructing test fixtures.
    private static final ValueLayout.OfShort LE_SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Little-endian 32-bit layout for constructing test fixtures.
    private static final ValueLayout.OfInt LE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    /// Creates a deterministic straight-RGBA8 test image with both transparent and translucent pixels.
    private static PixelBuffer createPattern(int width, int height, int seed) {
        PixelBuffer buffer = PixelBuffer.allocateHeap(width, height,
                PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        MemorySegment seg = buffer.segment();
        for (int y = 0; y < height; y++) {
            long row = buffer.rowOffset(y);
            for (int x = 0; x < width; x++) {
                int r = (x * 17 + seed * 31) & 0xFF;
                int g = (y * 23 + seed * 47) & 0xFF;
                int b = ((x ^ y) * 19 + seed * 13) & 0xFF;
                int a = (x == 0 && y == 0) ? 0 : (((x + y) % 5 == 0) ? 128 : 255);
                long off = row + x * 4L;
                seg.set(JAVA_BYTE, off, (byte) r);
                seg.set(JAVA_BYTE, off + 1, (byte) g);
                seg.set(JAVA_BYTE, off + 2, (byte) b);
                seg.set(JAVA_BYTE, off + 3, (byte) a);
            }
        }
        return buffer;
    }

    /// Asserts two RGBA8 buffers match pixel-for-pixel across all channels.
    private static void assertPixelsEqual(PixelBuffer expected, PixelBuffer actual, String label) {
        assertEquals(expected.width(), actual.width(), label + " width");
        assertEquals(expected.height(), actual.height(), label + " height");
        MemorySegment expSeg = expected.segment();
        MemorySegment actSeg = actual.segment();
        for (int y = 0; y < expected.height(); y++) {
            long expRow = expected.rowOffset(y);
            long actRow = actual.rowOffset(y);
            for (int x = 0; x < expected.width(); x++) {
                long eOff = expRow + x * 4L;
                long aOff = actRow + x * 4L;
                int ea = expSeg.get(JAVA_BYTE, eOff + 3) & 0xFF;
                int aa = actSeg.get(JAVA_BYTE, aOff + 3) & 0xFF;
                assertEquals(ea, aa, label + " alpha at (" + x + "," + y + ")");
                if (ea != 0) {
                    assertEquals(expSeg.get(JAVA_BYTE, eOff) & 0xFF, actSeg.get(JAVA_BYTE, aOff) & 0xFF,
                            label + " R at (" + x + "," + y + ")");
                    assertEquals(expSeg.get(JAVA_BYTE, eOff + 1) & 0xFF, actSeg.get(JAVA_BYTE, aOff + 1) & 0xFF,
                            label + " G at (" + x + "," + y + ")");
                    assertEquals(expSeg.get(JAVA_BYTE, eOff + 2) & 0xFF, actSeg.get(JAVA_BYTE, aOff + 2) & 0xFF,
                            label + " B at (" + x + "," + y + ")");
                }
            }
        }
    }

    /// Builds a minimal ICO container wrapping a single 24-bit DIB + 1-bit AND mask entry.
    private static byte[] buildICO24BitWithANDMask(int width, int height, int b, int g, int r, boolean topLeftTransparent) {
        int xorStride = (((width * 24) + 31) / 32) * 4;
        int andStride = ((width + 31) / 32) * 4;
        int dibHeaderSize = 40;
        int xorSize = xorStride * height;
        int andSize = andStride * height;
        int payloadSize = dibHeaderSize + xorSize + andSize;
        int totalSize = 6 + 16 + payloadSize;
        byte[] bytes = new byte[totalSize];
        MemorySegment seg = MemorySegment.ofArray(bytes);

        // ICONDIR
        seg.set(LE_SHORT, 0, (short) 0);
        seg.set(LE_SHORT, 2, (short) 1);
        seg.set(LE_SHORT, 4, (short) 1);

        // ICONDIRENTRY
        seg.set(JAVA_BYTE, 6, (byte) (width == 256 ? 0 : width));
        seg.set(JAVA_BYTE, 7, (byte) (height == 256 ? 0 : height));
        seg.set(LE_SHORT, 10, (short) 1);
        seg.set(LE_SHORT, 12, (short) 24);
        seg.set(LE_INT, 14, payloadSize);
        seg.set(LE_INT, 18, 22);

        // BITMAPINFOHEADER (double height for XOR + AND)
        int dib = 22;
        seg.set(LE_INT, dib, dibHeaderSize);
        seg.set(LE_INT, dib + 4, width);
        seg.set(LE_INT, dib + 8, height * 2);
        seg.set(LE_SHORT, dib + 12, (short) 1);
        seg.set(LE_SHORT, dib + 14, (short) 24);
        seg.set(LE_INT, dib + 16, 0);
        seg.set(LE_INT, dib + 20, xorSize + andSize);

        // Bottom-up 24-bit BGR XOR bitmap
        int xorStart = dib + dibHeaderSize;
        for (int y = 0; y < height; y++) {
            int rowOff = xorStart + y * xorStride;
            for (int x = 0; x < width; x++) {
                seg.set(JAVA_BYTE, rowOff + x * 3L, (byte) b);
                seg.set(JAVA_BYTE, rowOff + x * 3L + 1, (byte) g);
                seg.set(JAVA_BYTE, rowOff + x * 3L + 2, (byte) r);
            }
        }

        // Bottom-up 1-bit AND mask: top-left pixel (x=0, logical y=0 -> bottom-up row height-1)
        int andStart = xorStart + xorSize;
        if (topLeftTransparent) {
            int topRowOff = andStart + (height - 1) * andStride;
            seg.set(JAVA_BYTE, topRowOff, (byte) 0x80);
        }
        return bytes;
    }

    /// Reads an unsigned 32-bit little-endian integer from {@code bytes}.
    private static long readU32LE(byte[] bytes, int offset) {
        return Integer.toUnsignedLong(MemorySegment.ofArray(bytes).get(LE_INT, offset));
    }

    /// Verifies ServiceLoader discovery, provider metadata, capabilities, and signature probing.
    @Test
    void providerDiscoveryAndSignatureProbing() {
        var provider = new ICOImageCodecProvider();
        assertEquals("ico", provider.id());
        assertEquals(100, provider.priority());
        assertEquals(2, provider.decoders().size());
        assertEquals(2, provider.encoders().size());
        assertEquals(Set.of(CodecCapability.MULTI_IMAGE), ICOImageDecoder.INSTANCE.capabilities());
        assertEquals(Set.of(CodecCapability.MULTI_IMAGE), CURImageDecoder.INSTANCE.capabilities());
        assertEquals(4, ICOImageDecoder.INSTANCE.maxSignatureBytes());
        assertEquals(4, CURImageDecoder.INSTANCE.maxSignatureBytes());

        assertEquals(ImageFormat.ICO, CODECS.probe(new byte[]{0, 0, 1, 0}));
        assertEquals(ImageFormat.CUR, CODECS.probe(new byte[]{0, 0, 2, 0}));
        assertNull(CODECS.probe(new byte[]{0, 0, 3, 0}));
        assertNull(CODECS.probe(new byte[]{0, 0, 1}));
    }

    /// Round-trips a multi-resolution ICO mixing 16x16 DIB, 32x32 DIB, and 256x256 embedded PNG entries.
    @Test
    void multiResolutionICORoundTripDIBAndPNG() throws IOException {
        try (var p16 = createPattern(16, 16, 1);
             var p32 = createPattern(32, 32, 2);
             var p256 = createPattern(256, 256, 3)) {
            var baos = new ByteArrayOutputStream();
            MultiImageICOEncoder.encode(List.of(
                    ICOEntrySpec.ofIcon(p16, false),
                    ICOEntrySpec.ofIcon(p32, false),
                    ICOEntrySpec.ofIcon(p256, true)
            ), baos);
            byte[] encoded = baos.toByteArray();

            assertEquals(ImageFormat.ICO, CODECS.probe(encoded));
            // Verify entry 2 directory bytes encode 256 as 0 and payload starts with PNG signature.
            int entry2Dir = 6 + 2 * 16;
            assertEquals(0, encoded[entry2Dir] & 0xFF);
            assertEquals(0, encoded[entry2Dir + 1] & 0xFF);
            int entry2Offset = (int) readU32LE(encoded, entry2Dir + 12);
            assertEquals(0x89, encoded[entry2Offset] & 0xFF);
            assertEquals('P', encoded[entry2Offset + 1] & 0xFF);
            assertEquals('N', encoded[entry2Offset + 2] & 0xFF);
            assertEquals('G', encoded[entry2Offset + 3] & 0xFF);

            ImageHeader header = CODECS.readHeader(encoded);
            assertEquals(ImageFormat.ICO, header.format());
            assertEquals(ContainerKind.MULTI_IMAGE, header.containerKind());
            assertEquals(256, header.width());
            assertEquals(256, header.height());
            assertEquals(3, header.entries().size());
            assertEquals(3, header.frameCount());

            assertEquals(16, header.entries().get(0).width());
            assertEquals(32, header.entries().get(1).width());
            assertEquals(256, header.entries().get(2).width());
            assertFalse(header.entries().get(0).hasHotspot());

            // Default registry decode returns the primary 256x256 icon.
            try (PixelBuffer primary = CODECS.decode(encoded)) {
                assertPixelsEqual(p256, primary, "primary 256x256");
            }

            try (ImageDecodeSession session = CODECS.open(MemorySegment.ofArray(encoded), DecodeOptions.defaults())) {
                try (ImageFrame e0 = session.decodeEntry(0);
                     ImageFrame e1 = session.decodeEntry(1);
                     ImageFrame e2 = session.decodeEntry(2)) {
                    assertEquals(0, e0.frameIndex());
                    assertEquals(1, e1.frameIndex());
                    assertEquals(2, e2.frameIndex());
                    assertPixelsEqual(p16, e0.pixels(), "entry 0 (16x16)");
                    assertPixelsEqual(p32, e1.pixels(), "entry 1 (32x32)");
                    assertPixelsEqual(p256, e2.pixels(), "entry 2 (256x256 PNG)");
                }

                // Verify sequential primary-first iteration and reset().
                try (ImageFrame f0 = session.decodeNextFrame();
                     ImageFrame f1 = session.decodeNextFrame();
                     ImageFrame f2 = session.decodeNextFrame()) {
                    assertNotNull(f0);
                    assertNotNull(f1);
                    assertNotNull(f2);
                    assertNull(session.decodeNextFrame());
                    assertEquals(256, f0.pixels().width());
                    assertEquals(16, f1.pixels().width());
                    assertEquals(32, f2.pixels().width());
                }
                session.reset();
                try (ImageFrame f0Again = session.decodeNextFrame()) {
                    assertNotNull(f0Again);
                    assertEquals(256, f0Again.pixels().width());
                }
            }
        }
    }

    /// Round-trips a multi-resolution CUR file preserving per-entry hotspot coordinates.
    @Test
    void multiResolutionCURRoundTripPreservesHotspots() throws IOException {
        try (var p16 = createPattern(16, 16, 10);
             var p32 = createPattern(32, 32, 20)) {
            var baos = new ByteArrayOutputStream();
            MultiImageICOEncoder.encodeCUR(List.of(
                    ICOEntrySpec.ofCursor(p16, 3, 5),
                    ICOEntrySpec.ofCursor(p32, 12, 27)
            ), EncodeOptions.defaults(), baos);
            byte[] encoded = baos.toByteArray();

            assertEquals(ImageFormat.CUR, CODECS.probe(encoded));
            ImageHeader header = CODECS.readHeader(encoded);
            assertEquals(ImageFormat.CUR, header.format());
            assertEquals(ContainerKind.MULTI_IMAGE, header.containerKind());
            assertEquals(32, header.width());
            assertEquals(32, header.height());
            assertEquals(2, header.entries().size());

            var e0Header = header.entries().get(0);
            assertTrue(e0Header.hasHotspot());
            assertEquals(3, e0Header.hotspotX());
            assertEquals(5, e0Header.hotspotY());

            var e1Header = header.entries().get(1);
            assertTrue(e1Header.hasHotspot());
            assertEquals(12, e1Header.hotspotX());
            assertEquals(27, e1Header.hotspotY());

            try (ImageDecodeSession session = CODECS.open(MemorySegment.ofArray(encoded), DecodeOptions.defaults());
                 ImageFrame e0 = session.decodeEntry(0);
                 ImageFrame e1 = session.decodeEntry(1)) {
                assertPixelsEqual(p16, e0.pixels(), "cur 16x16");
                assertPixelsEqual(p32, e1.pixels(), "cur 32x32");
            }
        }
    }

    /// Round-trips single-image ICO and CUR encoding via {@link ImageCodecRegistry#encodeToBytes}.
    @Test
    void singleImageRegistryEncodeRoundTrips() {
        try (var p32 = createPattern(32, 32, 5);
             var p256 = createPattern(256, 256, 6)) {
            byte[] ico32 = CODECS.encodeToBytes(ImageFormat.ICO, p32, EncodeOptions.defaults());
            assertEquals(ImageFormat.ICO, CODECS.probe(ico32));
            try (PixelBuffer decoded = CODECS.decode(ico32)) {
                assertPixelsEqual(p32, decoded, "single ico 32x32");
            }

            byte[] ico256 = CODECS.encodeToBytes(ImageFormat.ICO, p256, EncodeOptions.defaults());
            assertEquals(ImageFormat.ICO, CODECS.probe(ico256));
            int payloadOffset = (int) readU32LE(ico256, 6 + 12);
            assertEquals(0x89, ico256[payloadOffset] & 0xFF);
            try (PixelBuffer decoded = CODECS.decode(ico256)) {
                assertPixelsEqual(p256, decoded, "single ico 256x256 PNG");
            }

            byte[] cur32 = CODECS.encodeToBytes(ImageFormat.CUR, p32, EncodeOptions.defaults());
            assertEquals(ImageFormat.CUR, CODECS.probe(cur32));
            ImageHeader curHeader = CODECS.readHeader(cur32);
            assertTrue(curHeader.entries().get(0).hasHotspot());
            assertEquals(0, curHeader.entries().get(0).hotspotX());
            assertEquals(0, curHeader.entries().get(0).hotspotY());
            try (PixelBuffer decoded = CODECS.decode(cur32)) {
                assertPixelsEqual(p32, decoded, "single cur 32x32");
            }
        }
    }

    /// Decodes a 24-bit DIB entry inside ICO applying the 1-bit AND transparency mask.
    @Test
    void decodes24BitDIBWithANDMaskTransparency() {
        byte[] ico = buildICO24BitWithANDMask(4, 4, 0x33, 0x66, 0xCC, true);
        ImageHeader header = CODECS.readHeader(ico);
        assertEquals(4, header.width());
        assertEquals(4, header.height());
        assertEquals(24, header.entries().get(0).bitsPerPixel());

        try (PixelBuffer decoded = CODECS.decode(ico)) {
            MemorySegment seg = decoded.segment();
            // (0, 0) masked transparent by AND bit = 1.
            assertEquals(0, seg.get(JAVA_BYTE, 3) & 0xFF);
            // (1, 0) opaque with exact RGB.
            long p1 = 4L;
            assertEquals(0xCC, seg.get(JAVA_BYTE, p1) & 0xFF);
            assertEquals(0x66, seg.get(JAVA_BYTE, p1 + 1) & 0xFF);
            assertEquals(0x33, seg.get(JAVA_BYTE, p1 + 2) & 0xFF);
            assertEquals(255, seg.get(JAVA_BYTE, p1 + 3) & 0xFF);
        }
    }

    /// Rejects malformed directory counts, overlapping/out-of-bounds offsets, truncated payloads,
    /// limit violations, cancellation, and invalid entry specifications.
    @Test
    void rejectsMalformedContainersAndEnforcesLimits() throws IOException {
        // Count == 0
        byte[] zeroCount = {0, 0, 1, 0, 0, 0};
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(zeroCount));

        // Count > 256
        byte[] tooMany = {0, 0, 1, 0, 0x01, 0x01};
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(tooMany));

        // Entry offset overlapping directory header (< 22)
        byte[] overlap = new byte[64];
        overlap[2] = 1;
        overlap[4] = 1;
        overlap[6] = 16;
        overlap[7] = 16;
        MemorySegment.ofArray(overlap).set(LE_INT, 14, 16);
        MemorySegment.ofArray(overlap).set(LE_INT, 18, 10);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(overlap));

        // Entry offset/length extending past EOF
        byte[] oob = new byte[32];
        oob[2] = 1;
        oob[4] = 1;
        oob[6] = 16;
        oob[7] = 16;
        MemorySegment.ofArray(oob).set(LE_INT, 14, 100);
        MemorySegment.ofArray(oob).set(LE_INT, 18, 22);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(oob));

        // Overflowing offset + length
        byte[] overflow = new byte[32];
        overflow[2] = 1;
        overflow[4] = 1;
        MemorySegment.ofArray(overflow).set(LE_INT, 14, 100);
        MemorySegment.ofArray(overflow).set(LE_INT, 18, -1);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(overflow));

        // Truncated valid ICO payload
        try (var p16 = createPattern(16, 16, 7);
             var p32 = createPattern(32, 32, 8)) {
            var baos = new ByteArrayOutputStream();
            MultiImageICOEncoder.encode(List.of(ICOEntrySpec.ofIcon(p16), ICOEntrySpec.ofIcon(p32)), baos);
            byte[] valid = baos.toByteArray();
            byte[] truncated = java.util.Arrays.copyOf(valid, valid.length - 20);
            assertThrows(CorruptImageException.class, () -> CODECS.readHeader(truncated));

            // maxFrameCount exceeded
            assertThrows(ImageLimitExceededException.class, () ->
                    CODECS.decode(valid, DecodeOptions.builder().maxFrameCount(1).build()));

            // maxDimension exceeded
            assertThrows(ImageLimitExceededException.class, () ->
                    CODECS.decode(valid, DecodeOptions.builder().maxDimension(16).build()));

            // maxPixelBytes exceeded
            assertThrows(ImageLimitExceededException.class, () ->
                    CODECS.decode(valid, DecodeOptions.builder().maxPixelBytes(16L * 16L * 4L).build()));

            // Cancelled token
            var cancel = new CancellationSource();
            cancel.cancel();
            assertThrows(ImageDecodeCancelledException.class, () ->
                    CODECS.decode(valid, DecodeOptions.builder().cancellationToken(cancel.token()).build()));
        }

        // Invalid ICOEntrySpec dimensions and hotspot pairing
        try (var tooWide = createPattern(257, 16, 0);
             var ok = createPattern(16, 16, 0)) {
            assertThrows(IllegalArgumentException.class, () -> ICOEntrySpec.ofIcon(tooWide));
            assertThrows(IllegalArgumentException.class, () -> new ICOEntrySpec(ok, 1, -1, false));
            assertThrows(IllegalArgumentException.class, () -> ICOEntrySpec.ofCursor(ok, -1, 0));
        }
    }
}
