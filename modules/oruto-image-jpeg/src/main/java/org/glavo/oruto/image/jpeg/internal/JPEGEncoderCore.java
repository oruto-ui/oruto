package org.glavo.oruto.image.jpeg.internal;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.image.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Baseline {@code SOF0} 8-bit JPEG encoder supporting grayscale, YCbCr {@code 4:4:4}, and {@code 4:2:0}.
@NotNullByDefault
public final class JPEGEncoderCore {
    /// Static encoder helpers only.
    private JPEGEncoderCore() {}

    /// Huffman encode table mapping symbol bytes to {@code (code, bitLength)}.
    @NotNullByDefault
    private static final class HuffEncTable {
        final int[] code = new int[256];
        final int[] size = new int[256];

        HuffEncTable(int[] bits, int[] vals) {
            int c = 0;
            int idx = 0;
            for (int len = 1; len <= 16; len++) {
                int count = bits[len - 1];
                for (int j = 0; j < count; j++) {
                    int sym = vals[idx++];
                    code[sym] = c++;
                    size[sym] = len;
                }
                c <<= 1;
            }
        }
    }

    private static final HuffEncTable DC_LUM = new HuffEncTable(JPEGConstants.STD_DC_LUM_BITS, JPEGConstants.STD_DC_LUM_VALS);
    private static final HuffEncTable DC_CHR = new HuffEncTable(JPEGConstants.STD_DC_CHR_BITS, JPEGConstants.STD_DC_CHR_VALS);
    private static final HuffEncTable AC_LUM = new HuffEncTable(JPEGConstants.STD_AC_LUM_BITS, JPEGConstants.STD_AC_LUM_VALS);
    private static final HuffEncTable AC_CHR = new HuffEncTable(JPEGConstants.STD_AC_CHR_BITS, JPEGConstants.STD_AC_CHR_VALS);

    /// Byte-stuffing bit writer for entropy-coded JPEG scan data.
    @NotNullByDefault
    private static final class BitWriter {
        private final OutputStream out;
        private int buf;
        private int count;

        BitWriter(OutputStream out) { this.out = out; }

        void writeBits(int value, int nBits) throws IOException {
            buf = (buf << nBits) | (value & ((1 << nBits) - 1));
            count += nBits;
            while (count >= 8) {
                count -= 8;
                int b = (buf >>> count) & 0xFF;
                out.write(b);
                if (b == 0xFF) out.write(0x00);
            }
        }

        void flush() throws IOException {
            if (count > 0) {
                writeBits((1 << (8 - count)) - 1, 8 - count);
            }
        }
    }

    /// Computes a quality-scaled quantization table in natural order (Annex K.1 scaling formula).
    public static int[] scaleQuant(int[] base, int quality) {
        int q = Math.clamp(quality, 1, 100);
        int scale = q < 50 ? 5000 / q : 200 - q * 2;
        int[] out = new int[64];
        for (int i = 0; i < 64; i++) {
            int val = (base[i] * scale + 50) / 100;
            out[i] = Math.clamp(val, 1, 255);
        }
        return out;
    }

    /// Encodes {@code source} as a baseline JPEG stream into {@code output}.
    public static void encode(PixelBuffer source, EncodeOptions options, OutputStream output,
                              boolean subsample420, byte @Nullable [] iccProfile) throws IOException {
        var fmt = source.pixelFormat();
        if (fmt == PixelFormat.RGBA16_FLOAT || fmt == PixelFormat.RGBA16_UNORM) {
            throw new UnsupportedImageFormatException("JPEG encoder requires 8-bit pixel format");
        }
        int width = source.width();
        int height = source.height();
        boolean gray = fmt == PixelFormat.R8_UNORM;
        int quality = options.quality();
        int[] qLum = scaleQuant(JPEGConstants.STD_LUM_QUANT, quality);
        int[] qChr = scaleQuant(JPEGConstants.STD_CHR_QUANT, quality);

        // SOI
        writeMarker(output, JPEGConstants.SOI);
        // APP0 JFIF
        writeMarker(output, JPEGConstants.APP0);
        writeU16(output, 16);
        output.write(new byte[]{'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0, 0});

        // Optional chunked ICC_PROFILE APP2 segments.
        if (iccProfile != null && iccProfile.length > 0) {
            int maxChunk = 65519;
            int totalChunks = (iccProfile.length + maxChunk - 1) / maxChunk;
            for (int i = 0; i < totalChunks; i++) {
                int start = i * maxChunk;
                int len = Math.min(maxChunk, iccProfile.length - start);
                writeMarker(output, JPEGConstants.APP2);
                writeU16(output, 2 + 14 + len);
                output.write(new byte[]{'I', 'C', 'C', '_', 'P', 'R', 'O', 'F', 'I', 'L', 'E', 0,
                        (byte) (i + 1), (byte) totalChunks});
                output.write(iccProfile, start, len);
            }
        }

        // DQT
        writeDQT(output, 0, qLum);
        if (!gray) writeDQT(output, 1, qChr);

        // SOF0
        int numComps = gray ? 1 : 3;
        writeMarker(output, JPEGConstants.SOF0);
        writeU16(output, 8 + numComps * 3);
        output.write(8);
        writeU16(output, height);
        writeU16(output, width);
        output.write(numComps);
        if (gray) {
            output.write(new byte[]{1, 0x11, 0});
        } else {
            output.write(new byte[]{1, subsample420 ? (byte) 0x22 : (byte) 0x11, 0});
            output.write(new byte[]{2, 0x11, 1});
            output.write(new byte[]{3, 0x11, 1});
        }

        // DHT
        writeDHT(output, 0, 0, JPEGConstants.STD_DC_LUM_BITS, JPEGConstants.STD_DC_LUM_VALS);
        writeDHT(output, 1, 0, JPEGConstants.STD_AC_LUM_BITS, JPEGConstants.STD_AC_LUM_VALS);
        if (!gray) {
            writeDHT(output, 0, 1, JPEGConstants.STD_DC_CHR_BITS, JPEGConstants.STD_DC_CHR_VALS);
            writeDHT(output, 1, 1, JPEGConstants.STD_AC_CHR_BITS, JPEGConstants.STD_AC_CHR_VALS);
        }

        // SOS
        writeMarker(output, JPEGConstants.SOS);
        writeU16(output, 6 + numComps * 2);
        output.write(numComps);
        output.write(1); output.write(0x00);
        if (!gray) {
            output.write(2); output.write(0x11);
            output.write(3); output.write(0x11);
        }
        output.write(0); output.write(63); output.write(0);

        // Prepare color planes.
        int blueFirst = fmt == PixelFormat.BGRA8_UNORM ? 2 : 0;
        var seg = source.segment();
        float[] yPlane = new float[width * height];
        float[] cbPlane = gray ? new float[0] : new float[width * height];
        float[] crPlane = gray ? new float[0] : new float[width * height];
        for (int y = 0; y < height; y++) {
            long row = source.rowOffset(y);
            int dstRow = y * width;
            for (int x = 0; x < width; x++) {
                if (gray) {
                    yPlane[dstRow + x] = (seg.get(ValueLayout.JAVA_BYTE, row + x) & 0xFF) - 128f;
                } else {
                    long off = row + x * 4L;
                    int r = seg.get(ValueLayout.JAVA_BYTE, off + blueFirst) & 0xFF;
                    int g = seg.get(ValueLayout.JAVA_BYTE, off + 1) & 0xFF;
                    int b = seg.get(ValueLayout.JAVA_BYTE, off + 2 - blueFirst) & 0xFF;
                    yPlane[dstRow + x] = (float) (0.299 * r + 0.587 * g + 0.114 * b - 128.0);
                    cbPlane[dstRow + x] = (float) (-0.168736 * r - 0.331264 * g + 0.5 * b);
                    crPlane[dstRow + x] = (float) (0.5 * r - 0.418688 * g - 0.081312 * b);
                }
            }
        }

        // Entropy encode MCUs.
        var bw = new BitWriter(output);
        double[] inBlock = new double[64];
        double[] dctBlock = new double[64];
        int[] zz = new int[64];
        int[] prevDc = new int[3];
        int hFact = (!gray && subsample420) ? 2 : 1;
        int vFact = (!gray && subsample420) ? 2 : 1;
        int mcuW = 8 * hFact;
        int mcuH = 8 * vFact;
        int mcusX = (width + mcuW - 1) / mcuW;
        int mcusY = (height + mcuH - 1) / mcuH;

        for (int my = 0; my < mcusY; my++) {
            options.cancellationToken().throwIfCancelled();
            for (int mx = 0; mx < mcusX; mx++) {
                // Y blocks
                for (int v = 0; v < vFact; v++) {
                    for (int h = 0; h < hFact; h++) {
                        sampleBlock(yPlane, width, height, mx * mcuW + h * 8, my * mcuH + v * 8, 1, inBlock);
                        encodeBlock(bw, inBlock, dctBlock, qLum, DC_LUM, AC_LUM, 0, prevDc, zz);
                    }
                }
                if (!gray) {
                    sampleBlock(cbPlane, width, height, mx * mcuW, my * mcuH, hFact, inBlock);
                    encodeBlock(bw, inBlock, dctBlock, qChr, DC_CHR, AC_CHR, 1, prevDc, zz);
                    sampleBlock(crPlane, width, height, mx * mcuW, my * mcuH, hFact, inBlock);
                    encodeBlock(bw, inBlock, dctBlock, qChr, DC_CHR, AC_CHR, 2, prevDc, zz);
                }
            }
        }
        bw.flush();
        writeMarker(output, JPEGConstants.EOI);
    }

    /// Extracts an 8×8 block with edge clamping (averaging 2×2 blocks when {@code step == 2}).
    private static void sampleBlock(float[] plane, int w, int h, int x0, int y0, int step, double[] dst) {
        if (step == 1) {
            for (int y = 0; y < 8; y++) {
                int sy = Math.min(y0 + y, h - 1) * w;
                int dy = y * 8;
                for (int x = 0; x < 8; x++) {
                    dst[dy + x] = plane[sy + Math.min(x0 + x, w - 1)];
                }
            }
        } else {
            for (int y = 0; y < 8; y++) {
                int dy = y * 8;
                int sy0 = Math.min(y0 + y * 2, h - 1) * w;
                int sy1 = Math.min(y0 + y * 2 + 1, h - 1) * w;
                for (int x = 0; x < 8; x++) {
                    int sx0 = Math.min(x0 + x * 2, w - 1);
                    int sx1 = Math.min(x0 + x * 2 + 1, w - 1);
                    dst[dy + x] = (plane[sy0 + sx0] + plane[sy0 + sx1]
                            + plane[sy1 + sx0] + plane[sy1 + sx1]) * 0.25;
                }
            }
        }
    }

    /// Runs FDCT, quantization, zigzag reorder, and Huffman coding for one 8×8 block.
    private static void encodeBlock(BitWriter bw, double[] in, double[] dct, int[] quant,
                                    HuffEncTable dcTab, HuffEncTable acTab, int ci, int[] prevDc, int[] zz)
            throws IOException {
        JPEGIDCT.forward8x8(in, dct);
        for (int i = 0; i < 64; i++) {
            int nat = JPEGConstants.ZIGZAG[i];
            zz[i] = (int) Math.round(dct[nat] / quant[nat]);
        }
        int diff = zz[0] - prevDc[ci];
        prevDc[ci] = zz[0];
        int dcCat = category(diff);
        bw.writeBits(dcTab.code[dcCat], dcTab.size[dcCat]);
        if (dcCat > 0) bw.writeBits(encodeMagnitude(diff, dcCat), dcCat);

        int lastNonZero = 63;
        while (lastNonZero > 0 && zz[lastNonZero] == 0) lastNonZero--;
        int zeroRun = 0;
        for (int i = 1; i <= lastNonZero; i++) {
            int val = zz[i];
            if (val == 0) {
                zeroRun++;
                if (zeroRun == 16) {
                    bw.writeBits(acTab.code[0xF0], acTab.size[0xF0]);
                    zeroRun = 0;
                }
            } else {
                int cat = category(val);
                int sym = (zeroRun << 4) | cat;
                bw.writeBits(acTab.code[sym], acTab.size[sym]);
                bw.writeBits(encodeMagnitude(val, cat), cat);
                zeroRun = 0;
            }
        }
        if (lastNonZero < 63) {
            bw.writeBits(acTab.code[0x00], acTab.size[0x00]); // EOB
        }
    }

    /// Computes JPEG Huffman magnitude category for a signed coefficient.
    private static int category(int val) {
        int abs = Math.abs(val);
        int cat = 0;
        while (abs > 0) {
            abs >>>= 1;
            cat++;
        }
        return cat;
    }

    /// Encodes signed magnitude bits matching ITU-T T.81 Table F.2.
    private static int encodeMagnitude(int val, int cat) {
        return val > 0 ? val : val + (1 << cat) - 1;
    }

    private static void writeMarker(OutputStream out, int marker) throws IOException {
        out.write(0xFF);
        out.write(marker);
    }

    private static void writeU16(OutputStream out, int v) throws IOException {
        out.write((v >>> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    private static void writeDQT(OutputStream out, int id, int[] naturalQuant) throws IOException {
        writeMarker(out, JPEGConstants.DQT);
        writeU16(out, 67);
        out.write(id);
        for (int i = 0; i < 64; i++) {
            out.write(naturalQuant[JPEGConstants.ZIGZAG[i]]);
        }
    }

    private static void writeDHT(OutputStream out, int tableClass, int id, int[] bits, int[] vals) throws IOException {
        writeMarker(out, JPEGConstants.DHT);
        writeU16(out, 2 + 1 + 16 + vals.length);
        out.write((tableClass << 4) | id);
        for (int b : bits) out.write(b);
        for (int v : vals) out.write(v);
    }
}
