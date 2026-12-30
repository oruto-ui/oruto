package org.glavo.oruto.image.jpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.jpeg.JPEGImageDecoder;
import org.glavo.oruto.image.jpeg.JPEGImageEncoder;
import org.glavo.oruto.image.jpeg.internal.JPEGConstants;
import org.junit.jupiter.api.Test;

/// Verifies EXIF orientation (1..8, II/MM), multi-chunk ICC reassembly, and Ultra HDR MPF gain-map extraction.
final class JPEGMetadataAndGainMapTest {
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    private static byte[] insertAfterSOI(byte[] jpeg, byte[]... segments) {
        var out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2); // SOI
        for (byte[] s : segments) out.writeBytes(s);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static byte[] exifApp1(int orientation, boolean littleEndian) {
        var tiff = ByteBuffer.allocate(26).order(littleEndian ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        tiff.put((byte) (littleEndian ? 'I' : 'M')).put((byte) (littleEndian ? 'I' : 'M'));
        tiff.putShort((short) 42);
        tiff.putInt(8); // IFD0 offset
        tiff.putShort((short) 1); // 1 entry
        tiff.putShort((short) 0x0112); // Orientation tag
        tiff.putShort((short) 3); // SHORT
        tiff.putInt(1); // count
        tiff.putShort((short) orientation);
        tiff.putShort((short) 0);
        tiff.putInt(0); // next IFD

        byte[] tiffBytes = tiff.array();
        int len = 2 + 6 + tiffBytes.length;
        return ByteBuffer.allocate(2 + len)
                .put((byte) 0xFF).put((byte) JPEGConstants.APP1)
                .putShort((short) len)
                .put("Exif\0\0".getBytes(StandardCharsets.US_ASCII))
                .put(tiffBytes).array();
    }

    @Test
    void parsesExifOrientationOneThroughEightInBothByteOrdersAndRotatesPixels() throws IOException {
        try (var src = PixelBuffer.allocateHeap(8, 16, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            src.segment().fill((byte) 0);
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 8; x++) {
                    long off = src.rowOffset(y) + x * 4L;
                    src.segment().set(ValueLayout.JAVA_BYTE, off, (byte) 200);
                    src.segment().set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
                }
            }
            byte[] baseJpeg = CODECS.encodeToBytes(ImageFormat.JPEG, src, EncodeOptions.defaults());
            for (boolean le : new boolean[]{true, false}) {
                for (int ori = 1; ori <= 8; ori++) {
                    byte[] wire = insertAfterSOI(baseJpeg, exifApp1(ori, le));
                    var header = CODECS.readHeader(MemorySegment.ofArray(wire));
                    assertEquals(ImageOrientation.fromExif(ori), header.orientation());
                    try (var decoded = CODECS.decode(MemorySegment.ofArray(wire))) {
                        assertEquals(ori >= 5 ? 16 : 8, decoded.width());
                        assertEquals(ori >= 5 ? 8 : 16, decoded.height());
                    }
                }
            }
        }
    }

    @Test
    void reassemblesMultiChunkICCProfile() throws IOException {
        try (var src = PixelBuffer.allocateHeap(8, 8, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            byte[] icc = new byte[70_000]; // Forces 2 APP2 chunks (> 65519 bytes).
            for (int i = 0; i < icc.length; i++) icc[i] = (byte) (i * 31);
            var out = new ByteArrayOutputStream();
            new JPEGImageEncoder().encode(src, EncodeOptions.defaults(), out, false, icc);
            var header = CODECS.readHeader(MemorySegment.ofArray(out.toByteArray()));
            assertNotNull(header.colorInfo().iccProfile());
            assertArrayEquals(icc, header.colorInfo().iccProfile().toArray(ValueLayout.JAVA_BYTE));
        }
    }

    @Test
    void extractsUltraHdrMpfGainMapAndComposesLinearHdrPixels() throws IOException {
        // Build base SDR JPEG (8x8) and gain-map JPEG (8x8 bright gray).
        byte[] baseJpeg;
        byte[] gainJpeg;
        try (var sdr = PixelBuffer.allocateHeap(8, 8, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
             var gm = PixelBuffer.allocateHeap(8, 8, PixelFormat.R8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            for (int i = 0; i < 64; i++) {
                long off = i * 4L;
                sdr.segment().set(ValueLayout.JAVA_BYTE, off, (byte) 180);
                sdr.segment().set(ValueLayout.JAVA_BYTE, off + 1, (byte) 180);
                sdr.segment().set(ValueLayout.JAVA_BYTE, off + 2, (byte) 180);
                sdr.segment().set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
                gm.segment().set(ValueLayout.JAVA_BYTE, i, (byte) 255);
            }
            baseJpeg = CODECS.encodeToBytes(ImageFormat.JPEG, sdr, EncodeOptions.defaults());
            gainJpeg = CODECS.encodeToBytes(ImageFormat.JPEG, gm, EncodeOptions.defaults());
        }

        // Build XMP hdrgm APP1 segment.
        String xmpPrefix = "http://ns.adobe.com/xap/1.0/\0";
        String xmpBody = "<x:xmpmeta hdrgm:GainMapMin=\"0.0\" hdrgm:GainMapMax=\"2.0\" hdrgm:Gamma=\"1.0\""
                + " hdrgm:OffsetSDR=\"0.0\" hdrgm:OffsetHDR=\"0.0\" hdrgm:HDRCapacityMin=\"0.0\""
                + " hdrgm:HDRCapacityMax=\"2.0\" hdrgm:BaseRenditionIsHDR=\"False\"/>";
        byte[] xmpBytes = (xmpPrefix + xmpBody).getBytes(StandardCharsets.UTF_8);
        byte[] xmpSeg = ByteBuffer.allocate(4 + xmpBytes.length)
                .put((byte) 0xFF).put((byte) JPEGConstants.APP1)
                .putShort((short) (2 + xmpBytes.length)).put(xmpBytes).array();

        // Build MPF APP2 segment pointing at appended gainJpeg right after baseJpeg+xmpSeg+mpfSeg.
        int mpfTiffLen = 8 + (2 + 12 + 4) + 32; // header + IFD0 (1 entry: MPEntry) + 2 MPEntries
        int mpfSegLen = 4 + 4 + mpfTiffLen;
        int mpfTiffBaseOffset = 2 + xmpSeg.length + 4 + 4; // SOI + xmp + FF E2 LL LL + "MPF\0"
        int totalBaseLen = baseJpeg.length + xmpSeg.length + mpfSegLen;
        int relOffsetToGain = totalBaseLen - mpfTiffBaseOffset;

        var mpf = ByteBuffer.allocate(mpfSegLen).order(ByteOrder.BIG_ENDIAN);
        mpf.put((byte) 0xFF).put((byte) JPEGConstants.APP2);
        mpf.putShort((short) (2 + 4 + mpfTiffLen));
        mpf.put("MPF\0".getBytes(StandardCharsets.US_ASCII));
        // TIFF header (BE)
        mpf.put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(8);
        // IFD0: 1 entry (0xB002 MPEntry, UNDEFINED=7, count=32, offset=26)
        mpf.putShort((short) 1);
        mpf.putShort((short) 0xB002).putShort((short) 7).putInt(32).putInt(26);
        mpf.putInt(0);
        // Entry 0 (primary image)
        mpf.putInt(0).putInt(totalBaseLen).putInt(0).putInt(0);
        // Entry 1 (gain map secondary image)
        mpf.putInt(0).putInt(gainJpeg.length).putInt(relOffsetToGain).putInt(0);

        byte[] combined = new byte[totalBaseLen + gainJpeg.length];
        byte[] withMeta = insertAfterSOI(baseJpeg, xmpSeg, mpf.array());
        System.arraycopy(withMeta, 0, combined, 0, withMeta.length);
        System.arraycopy(gainJpeg, 0, combined, withMeta.length, gainJpeg.length);

        var seg = MemorySegment.ofArray(combined);
        var gmMeta = JPEGImageDecoder.readGainMapMetadata(seg);
        assertNotNull(gmMeta);
        assertEquals(2.0f, gmMeta.maxContentBoost(), 1e-4f);

        try (var session = CODECS.open(seg, DecodeOptions.defaults())) {
            var header = session.header();
            assertTrue(header.colorInfo().hasGainMap());
            var gmItem = header.auxiliaryItems().stream()
                    .filter(i -> i.kind() == AuxiliaryKind.HDR_GAIN_MAP).findFirst().orElseThrow();
            var gmSlice = session.openAuxiliaryData(gmItem);
            try (var baseFrame = session.decodeFrame(0);
                 var gmPixels = CODECS.decode(gmSlice);
                 var hdr = GainMapComposer.compose(baseFrame.pixels(), gmPixels, gmMeta, 4.0f,
                         PixelBufferAllocator.heap())) {
                assertEquals(PixelFormat.RGBA16_FLOAT, hdr.pixelFormat());
                assertEquals(ColorSpace.EXTENDED_LINEAR_SRGB, hdr.colorSpace());
            }
        }
    }
}
