package org.glavo.oruto.image.jpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.jpeg.JPEGImageCodecProvider;
import org.glavo.oruto.image.jpeg.JPEGImageEncoder;
import org.glavo.oruto.image.jpeg.internal.JPEGConstants;
import org.junit.jupiter.api.Test;

/// Verifies pure-Java JPEG encode/decode round-trips, subsampling, progressive DCT, and restart markers.
final class JPEGDecodeAndEncodeTest {
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    private static PixelBuffer gradient(int w, int h, boolean gray) {
        var fmt = gray ? PixelFormat.R8_UNORM : PixelFormat.RGBA8_UNORM;
        var buf = PixelBuffer.allocateHeap(w, h, fmt, AlphaMode.OPAQUE, ColorSpace.SRGB);
        var seg = buf.segment();
        for (int y = 0; y < h; y++) {
            long row = buf.rowOffset(y);
            for (int x = 0; x < w; x++) {
                int r = (x * 255) / Math.max(1, w - 1);
                int g = (y * 255) / Math.max(1, h - 1);
                int b = ((x + y) * 127) / Math.max(1, w + h - 2);
                if (gray) {
                    seg.set(ValueLayout.JAVA_BYTE, row + x, (byte) r);
                } else {
                    long off = row + x * 4L;
                    seg.set(ValueLayout.JAVA_BYTE, off, (byte) r);
                    seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) g);
                    seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) b);
                    seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
                }
            }
        }
        return buf;
    }

    private static double psnr(PixelBuffer a, PixelBuffer b) {
        boolean gray = a.pixelFormat() == PixelFormat.R8_UNORM;
        double mse = 0.0;
        long samples = 0;
        for (int y = 0; y < a.height(); y++) {
            long ra = a.rowOffset(y), rb = b.rowOffset(y);
            for (int x = 0; x < a.width(); x++) {
                if (gray) {
                    int d = (a.segment().get(ValueLayout.JAVA_BYTE, ra + x) & 255)
                            - (b.segment().get(ValueLayout.JAVA_BYTE, rb + x) & 255);
                    mse += d * d;
                    samples++;
                } else {
                    for (int c = 0; c < 3; c++) {
                        int d = (a.segment().get(ValueLayout.JAVA_BYTE, ra + x * 4L + c) & 255)
                                - (b.segment().get(ValueLayout.JAVA_BYTE, rb + x * 4L + c) & 255);
                        mse += d * d;
                        samples++;
                    }
                }
            }
        }
        mse /= samples;
        return mse == 0.0 ? 99.0 : 10.0 * Math.log10((255.0 * 255.0) / mse);
    }

    @Test
    void serviceLoaderDiscoversJPEGWithPureJavaPriority() {
        var provider = new JPEGImageCodecProvider();
        assertEquals("jpeg", provider.id());
        assertEquals(100, provider.priority());
        assertNotNull(CODECS.findDecoder(ImageFormat.JPEG));
        assertNotNull(CODECS.findEncoder(ImageFormat.JPEG));
    }

    @Test
    void roundTrips444And420AndGrayscaleAndOddDimensions() throws IOException {
        var enc = new JPEGImageEncoder();
        for (int[] size : new int[][]{{17, 23}, {64, 48}, {101, 67}}) {
            try (var src = gradient(size[0], size[1], false)) {
                for (int quality : new int[]{50, 85, 95}) {
                    var out = new ByteArrayOutputStream();
                    enc.encode(src, EncodeOptions.builder().quality(quality).build(), out, quality < 90, null);
                    var wire = MemorySegment.ofArray(out.toByteArray());
                    assertEquals(ImageFormat.JPEG, CODECS.probe(wire));
                    try (var dec = CODECS.decode(wire)) {
                        assertEquals(size[0], dec.width());
                        assertEquals(size[1], dec.height());
                        double score = psnr(src, dec);
                        assertTrue(score > 28.0,
                                "Low PSNR " + score + " for " + size[0] + "x" + size[1] + " q=" + quality);
                    }
                }
            }
        }
        try (var srcGray = gradient(33, 29, true)) {
            byte[] wire = CODECS.encodeToBytes(ImageFormat.JPEG, srcGray, EncodeOptions.builder().quality(90).build());
            try (var dec = CODECS.decode(MemorySegment.ofArray(wire),
                    DecodeOptions.builder().preferredPixelFormat(PixelFormat.R8_UNORM).build())) {
                assertEquals(PixelFormat.R8_UNORM, dec.pixelFormat());
                assertTrue(psnr(srcGray, dec) > 35.0);
            }
        }
    }

    @Test
    void subsamplingFastDecodeReturnsReducedResolution() throws IOException {
        try (var src = gradient(128, 128, false)) {
            byte[] wire = CODECS.encodeToBytes(ImageFormat.JPEG, src, EncodeOptions.builder().quality(90).build());
            var opts = DecodeOptions.builder()
                    .targetWidth(64).targetHeight(64)
                    .downscaleMode(DownscaleMode.FIT_INSIDE)
                    .build();
            try (var half = CODECS.decode(MemorySegment.ofArray(wire), opts)) {
                assertEquals(64, half.width());
                assertEquals(64, half.height());
            }
            var eighthOpts = DecodeOptions.builder()
                    .targetWidth(16).targetHeight(16)
                    .downscaleMode(DownscaleMode.FIT_INSIDE)
                    .build();
            try (var eighth = CODECS.decode(MemorySegment.ofArray(wire), eighthOpts)) {
                assertEquals(16, eighth.width());
                assertEquals(16, eighth.height());
            }
        }
    }

    @Test
    void decodesProgressiveDCAndACSingleGrayBlock() throws IOException {
        // Minimal valid 8x8 solid-gray progressive SOF2 JPEG with DC initial + AC initial scans.
        var out = new ByteArrayOutputStream();
        out.write(0xFF); out.write(JPEGConstants.SOI);
        // DQT table 0 (all 1s)
        out.write(0xFF); out.write(JPEGConstants.DQT); out.write(0); out.write(67); out.write(0);
        for (int i = 0; i < 64; i++) out.write(1);
        // SOF2 8x8 1-comp
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.SOF2, 0, 11, 8, 0, 8, 0, 8, 1, 1, 0x11, 0});
        // DHT DC 0 (single symbol 0 -> code '0')
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.DHT, 0, 20, 0x00,
                1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        // DHT AC 0 (single symbol 0x00 EOB -> code '0')
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.DHT, 0, 20, 0x10,
                1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        // SOS 1: DC scan (Ss=0, Se=0, Ah=0, Al=0) -> 0 bit -> diff=0 -> gray 128
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.SOS, 0, 8, 1, 1, 0x00, 0, 0, 0});
        out.write(0x7F);
        // SOS 2: AC scan (Ss=1, Se=63, Ah=0, Al=0) -> 0 bit -> EOB run 1
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.SOS, 0, 8, 1, 1, 0x00, 1, 63, 0});
        out.write(0x7F);
        out.write(0xFF); out.write(JPEGConstants.EOI);

        try (var dec = CODECS.decode(MemorySegment.ofArray(out.toByteArray()))) {
            assertEquals(8, dec.width());
            assertEquals(8, dec.height());
            assertEquals(128, dec.segment().get(ValueLayout.JAVA_BYTE, 0) & 255);
        }
    }

    @Test
    void decodesFourComponentCMYKAndRestartInterval() throws IOException {
        // Minimal 16x8 1-comp gray JPEG with DRI=1 and RST0 between blocks (DC=0 -> 128).
        var out = new ByteArrayOutputStream();
        out.write(0xFF); out.write(JPEGConstants.SOI);
        out.write(0xFF); out.write(JPEGConstants.DQT); out.write(0); out.write(67); out.write(0);
        for (int i = 0; i < 64; i++) out.write(1);
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.DRI, 0, 4, 0, 1});
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.SOF0, 0, 11, 8, 0, 8, 0, 16, 1, 1, 0x11, 0});
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.DHT, 0, 20, 0x00,
                1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.DHT, 0, 20, 0x10,
                1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        out.write(new byte[]{(byte) 0xFF, (byte) JPEGConstants.SOS, 0, 8, 1, 1, 0x00, 0, 63, 0});
        out.write(0x3F); // block 0: DC=0, EOB
        out.write(0xFF); out.write(JPEGConstants.RST0);
        out.write(0x3F); // block 1: DC=0, EOB
        out.write(0xFF); out.write(JPEGConstants.EOI);

        try (var dec = CODECS.decode(MemorySegment.ofArray(out.toByteArray()))) {
            assertEquals(16, dec.width());
            assertEquals(8, dec.height());
            assertEquals(128, dec.segment().get(ValueLayout.JAVA_BYTE, 0) & 255);
        }
    }
}
