package org.glavo.oruto.image.jpeg.internal;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Pure-Java JPEG decoder supporting Baseline ({@code SOF0}), Extended ({@code SOF1}),
/// Progressive ({@code SOF2}), restart markers, multi-scale IDCT, CMYK/YCCK, and EXIF orientation.
@NotNullByDefault
public final class JPEGDecoderCore {
    /// Safety cap on progressive scans to prevent crafted scan-loop DoS.
    private static final int MAX_SCANS = 64;
    /// Big-endian 16-bit layout.
    private static final ValueLayout.OfShort U16_BE =
            ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(java.nio.ByteOrder.BIG_ENDIAN);

    /// Static decoder helpers only.
    private JPEGDecoderCore() {}

    /// Chooses an integer IDCT output block size (8, 4, 2, or 1) honoring target dimensions.
    public static int chooseScale(int width, int height, DecodeOptions options) {
        if (options.downscaleMode() == DownscaleMode.NONE
                || (options.targetWidth() == 0 && options.targetHeight() == 0)) {
            return 8;
        }
        int tw = options.targetWidth() > 0 ? options.targetWidth() : width;
        int th = options.targetHeight() > 0 ? options.targetHeight() : height;
        int best = 8;
        for (int s : new int[]{4, 2, 1}) {
            int sw = Math.max(1, (width * s + 7) / 8);
            int sh = Math.max(1, (height * s + 7) / 8);
            if (sw >= tw && sh >= th) {
                best = s;
            }
        }
        return best;
    }

    /// Decodes a validated JPEG stream into a newly allocated {@link PixelBuffer}.
    public static PixelBuffer decode(MemorySegment data, JPEGMetadata meta, DecodeOptions options) {
        int numComps = meta.components.size();
        int mcusX = meta.mcusX();
        int mcusY = meta.mcusY();

        // Check full-image safety bounds before allocating coefficient arrays.
        if (meta.width > options.maxDimension() || meta.height > options.maxDimension()) {
            throw new ImageLimitExceededException("JPEG dimensions exceed limit");
        }
        long fullBytes = (long) meta.width * meta.height * 4L;
        if (fullBytes > options.maxPixelBytes()) {
            throw new ImageLimitExceededException("JPEG pixel buffer exceeds limit");
        }

        // Allocate quantized DCT coefficient blocks per component.
        int[][][] coeffs = new int[numComps][][];
        int[] bXs = new int[numComps];
        int[] bYs = new int[numComps];
        for (int i = 0; i < numComps; i++) {
            bXs[i] = meta.blocksX(i);
            bYs[i] = meta.blocksY(i);
            long total = (long) bXs[i] * bYs[i];
            if (total > options.maxPixelBytes() / 16) {
                throw new ImageLimitExceededException("JPEG coefficient buffer exceeds limit");
            }
            coeffs[i] = new int[(int) total][64];
        }

        // Parse all scans starting from firstSosOffset until EOI.
        long pos = meta.firstSosOffset;
        long size = data.byteSize();
        int scans = 0;
        while (pos < size) {
            if (options.cancellationToken().isCancelled()) {
                throw new ImageDecodeCancelledException("JPEG decode cancelled");
            }
            int b = data.get(JAVA_BYTE, pos++) & 0xFF;
            if (b != 0xFF) throw new CorruptImageException("Expected JPEG marker after scan");
            while (pos < size && (data.get(JAVA_BYTE, pos) & 0xFF) == 0xFF) pos++;
            if (pos >= size) break;
            int marker = data.get(JAVA_BYTE, pos++) & 0xFF;
            if (marker == JPEGConstants.EOI) break;
            if (marker >= JPEGConstants.RST0 && marker <= JPEGConstants.RST7) continue;
            if (pos + 2 > size) throw new CorruptImageException("Truncated JPEG marker segment");
            int segLen = Short.toUnsignedInt(data.get(U16_BE, pos));
            if (segLen < 2 || pos + segLen > size) {
                throw new CorruptImageException("Invalid JPEG marker segment length");
            }
            long payloadOff = pos + 2;
            int payloadLen = segLen - 2;
            if (marker == JPEGConstants.DQT) {
                meta.parseDQT(data, payloadOff, payloadLen);
                pos += segLen;
            } else if (marker == JPEGConstants.DHT) {
                meta.parseDHT(data, payloadOff, payloadLen);
                pos += segLen;
            } else if (marker == JPEGConstants.DRI) {
                if (payloadLen != 2) throw new CorruptImageException("Invalid JPEG DRI length");
                meta.restartInterval = Short.toUnsignedInt(data.get(U16_BE, payloadOff));
                pos += segLen;
            } else if (marker == JPEGConstants.SOS) {
                if (++scans > MAX_SCANS) {
                    throw new ImageLimitExceededException("JPEG exceeds maximum progressive scan count");
                }
                pos = decodeScan(data, payloadOff, payloadLen, meta, coeffs, bXs, mcusX, mcusY, options);
            } else {
                pos += segLen;
            }
        }

        // Choose IDCT output scale (8 = 1/1, 4 = 1/2, 2 = 1/4, 1 = 1/8).
        int blockOut = chooseScale(meta.width, meta.height, options);
        int outW = Math.max(1, (meta.width * blockOut + 7) / 8);
        int outH = Math.max(1, (meta.height * blockOut + 7) / 8);

        // Inverse DCT each component plane into unsigned bytes [0..255].
        byte[][] planes = new byte[numComps][];
        int[] planeW = new int[numComps];
        int[] planeH = new int[numComps];
        double[] tmp = new double[64];
        int[] blockPx = new int[blockOut * blockOut];
        for (int c = 0; c < numComps; c++) {
            int qtId = meta.components.get(c).quantTableId();
            int @Nullable [] qt = meta.quantTables[qtId];
            if (qt == null) throw new CorruptImageException("Missing JPEG quantization table " + qtId);
            int pw = bXs[c] * blockOut;
            int ph = bYs[c] * blockOut;
            byte[] plane = new byte[pw * ph];
            int bxCount = bXs[c];
            int byCount = bYs[c];
            int[][] cBlocks = coeffs[c];
            for (int by = 0; by < byCount; by++) {
                if (options.cancellationToken().isCancelled()) {
                    throw new ImageDecodeCancelledException("JPEG decode cancelled");
                }
                int dstY0 = by * blockOut;
                for (int bx = 0; bx < bxCount; bx++) {
                    JPEGIDCT.inverseScaled(cBlocks[by * bxCount + bx], qt, blockOut, blockPx, tmp);
                    int dstX0 = bx * blockOut;
                    for (int sy = 0; sy < blockOut; sy++) {
                        int dRow = (dstY0 + sy) * pw + dstX0;
                        int sRow = sy * blockOut;
                        for (int sx = 0; sx < blockOut; sx++) {
                            plane[dRow + sx] = (byte) blockPx[sRow + sx];
                        }
                    }
                }
            }
            planes[c] = plane;
            planeW[c] = pw;
            planeH[c] = ph;
        }

        // Convert color space and optionally apply EXIF orientation.
        var reqFmt = options.preferredPixelFormat();
        var outFmt = reqFmt == PixelFormat.R8_UNORM && numComps == 1
                ? PixelFormat.R8_UNORM
                : reqFmt == PixelFormat.BGRA8_UNORM ? PixelFormat.BGRA8_UNORM : PixelFormat.RGBA8_UNORM;

        var ori = options.applyOrientation() ? meta.orientation : ImageOrientation.NORMAL;
        int finalW = ori.swapsDimensions() ? outH : outW;
        int finalH = ori.swapsDimensions() ? outW : outH;
        var buffer = options.allocator().allocate(finalW, finalH, outFmt, AlphaMode.OPAQUE, ColorSpace.SRGB);
        try {
            var seg = buffer.segment();
            int red = outFmt == PixelFormat.BGRA8_UNORM ? 2 : 0;
            boolean isGray = numComps == 1;
            boolean isAdobeRgb = numComps == 3 && meta.adobeTransform == 0
                    && meta.components.get(0).id() == 'R'
                    && meta.components.get(1).id() == 'G'
                    && meta.components.get(2).id() == 'B';
            boolean isCmyk = numComps == 4;
            boolean isYcck = numComps == 4 && meta.adobeTransform == 2;

            for (int y = 0; y < outH; y++) {
                for (int x = 0; x < outW; x++) {
                    int r, g, b;
                    if (isGray) {
                        int luma = samplePlane(planes[0], planeW[0], planeH[0], x, y, meta, 0, blockOut);
                        r = g = b = luma;
                    } else if (isCmyk) {
                        int c0 = samplePlane(planes[0], planeW[0], planeH[0], x, y, meta, 0, blockOut);
                        int c1 = samplePlane(planes[1], planeW[1], planeH[1], x, y, meta, 1, blockOut);
                        int c2 = samplePlane(planes[2], planeW[2], planeH[2], x, y, meta, 2, blockOut);
                        int c3 = samplePlane(planes[3], planeW[3], planeH[3], x, y, meta, 3, blockOut);
                        int cc, mm, yy, kk = c3;
                        if (isYcck) {
                            int yv = c0, cb = c1 - 128, cr = c2 - 128;
                            cc = clamp255(yv + 1.402 * cr);
                            mm = clamp255(yv - 0.344136 * cb - 0.714136 * cr);
                            yy = clamp255(yv + 1.772 * cb);
                            // Adobe YCCK stores inverted CMY and K.
                            r = (cc * kk + 127) / 255;
                            g = (mm * kk + 127) / 255;
                            b = (yy * kk + 127) / 255;
                        } else {
                            r = (c0 * kk + 127) / 255;
                            g = (c1 * kk + 127) / 255;
                            b = (c2 * kk + 127) / 255;
                        }
                    } else if (isAdobeRgb) {
                        r = samplePlane(planes[0], planeW[0], planeH[0], x, y, meta, 0, blockOut);
                        g = samplePlane(planes[1], planeW[1], planeH[1], x, y, meta, 1, blockOut);
                        b = samplePlane(planes[2], planeW[2], planeH[2], x, y, meta, 2, blockOut);
                    } else {
                        int yv = samplePlane(planes[0], planeW[0], planeH[0], x, y, meta, 0, blockOut);
                        int cb = samplePlane(planes[1], planeW[1], planeH[1], x, y, meta, 1, blockOut) - 128;
                        int cr = samplePlane(planes[2], planeW[2], planeH[2], x, y, meta, 2, blockOut) - 128;
                        r = clamp255(yv + 1.402 * cr);
                        g = clamp255(yv - 0.344136 * cb - 0.714136 * cr);
                        b = clamp255(yv + 1.772 * cb);
                    }

                    int dx = x, dy = y;
                    switch (ori) {
                        case FLIP_HORIZONTAL -> dx = outW - 1 - x;
                        case ROTATE_180 -> { dx = outW - 1 - x; dy = outH - 1 - y; }
                        case FLIP_VERTICAL -> dy = outH - 1 - y;
                        case TRANSPOSE -> { dx = y; dy = x; }
                        case ROTATE_90_CW -> { dx = outH - 1 - y; dy = x; }
                        case TRANSVERSE -> { dx = outH - 1 - y; dy = outW - 1 - x; }
                        case ROTATE_270_CW -> { dx = y; dy = outW - 1 - x; }
                        default -> {}
                    }
                    if (outFmt == PixelFormat.R8_UNORM) {
                        seg.set(JAVA_BYTE, buffer.rowOffset(dy) + dx, (byte) r);
                    } else {
                        long off = buffer.rowOffset(dy) + dx * 4L;
                        seg.set(JAVA_BYTE, off + red, (byte) r);
                        seg.set(JAVA_BYTE, off + 1, (byte) g);
                        seg.set(JAVA_BYTE, off + 2 - red, (byte) b);
                        seg.set(JAVA_BYTE, off + 3, (byte) 255);
                    }
                }
            }
            return buffer;
        } catch (RuntimeException | Error ex) {
            buffer.close();
            throw ex;
        }
    }

    /// Bilinearly samples a possibly subsampled component plane at output pixel {@code (x, y)}.
    private static int samplePlane(byte[] plane, int pw, int ph, int x, int y,
                                   JPEGMetadata meta, int compIdx, int blockOut) {
        var c = meta.components.get(compIdx);
        if (c.hFactor() == meta.maxH && c.vFactor() == meta.maxV) {
            int cx = Math.min(x, pw - 1);
            int cy = Math.min(y, ph - 1);
            return plane[cy * pw + cx] & 0xFF;
        }
        double fx = (x + 0.5) * c.hFactor() / meta.maxH - 0.5;
        double fy = (y + 0.5) * c.vFactor() / meta.maxV - 0.5;
        int x0 = Math.clamp((int) Math.floor(fx), 0, pw - 1);
        int x1 = Math.min(x0 + 1, pw - 1);
        int y0 = Math.clamp((int) Math.floor(fy), 0, ph - 1);
        int y1 = Math.min(y0 + 1, ph - 1);
        double tx = Math.clamp(fx - x0, 0.0, 1.0);
        double ty = Math.clamp(fy - y0, 0.0, 1.0);
        int p00 = plane[y0 * pw + x0] & 0xFF;
        int p10 = plane[y0 * pw + x1] & 0xFF;
        int p01 = plane[y1 * pw + x0] & 0xFF;
        int p11 = plane[y1 * pw + x1] & 0xFF;
        double top = p00 + (p10 - p00) * tx;
        double bot = p01 + (p11 - p01) * tx;
        return clamp255(top + (bot - top) * ty);
    }

    /// Decodes one {@code SOS} entropy scan into {@code coeffs} and returns the offset of the next marker.
    private static long decodeScan(MemorySegment data, long off, int len, JPEGMetadata meta,
                                   int[][][] coeffs, int[] bXs, int mcusX, int mcusY,
                                   DecodeOptions options) {
        if (len < 4) throw new CorruptImageException("Truncated JPEG SOS header");
        int ns = data.get(JAVA_BYTE, off) & 0xFF;
        if (ns < 1 || ns > meta.components.size() || len != 4 + ns * 2) {
            throw new CorruptImageException("Invalid JPEG SOS component count");
        }
        int[] compIdx = new int[ns];
        int[] dcId = new int[ns];
        int[] acId = new int[ns];
        for (int i = 0; i < ns; i++) {
            int cs = data.get(JAVA_BYTE, off + 1 + i * 2L) & 0xFF;
            int tdTa = data.get(JAVA_BYTE, off + 2 + i * 2L) & 0xFF;
            int found = -1;
            for (int c = 0; c < meta.components.size(); c++) {
                if (meta.components.get(c).id() == cs) {
                    found = c;
                    break;
                }
            }
            if (found < 0) throw new CorruptImageException("Unknown JPEG SOS component ID: " + cs);
            compIdx[i] = found;
            dcId[i] = (tdTa >>> 4) & 0xF;
            acId[i] = tdTa & 0xF;
            if (dcId[i] > 3 || acId[i] > 3) throw new CorruptImageException("Invalid JPEG Huffman table selector");
        }
        int ss = data.get(JAVA_BYTE, off + 1 + ns * 2L) & 0xFF;
        int se = data.get(JAVA_BYTE, off + 2 + ns * 2L) & 0xFF;
        int ahAl = data.get(JAVA_BYTE, off + 3 + ns * 2L) & 0xFF;
        int ah = (ahAl >>> 4) & 0xF;
        int al = ahAl & 0xF;
        if (ss > se || se > 63) throw new CorruptImageException("Invalid JPEG spectral selection");

        var reader = new JPEGBitReader(data, off + len);
        int[] prevDc = new int[meta.components.size()];
        int[] eobRun = {0};
        int mcuCount = 0;
        int rstIndex = 0;
        boolean interleaved = ns > 1;
        int outerX = interleaved ? mcusX : (meta.width * meta.components.get(compIdx[0]).hFactor() + 8 * meta.maxH - 1)
                / (8 * meta.maxH);
        int outerY = interleaved ? mcusY : (meta.height * meta.components.get(compIdx[0]).vFactor() + 8 * meta.maxV - 1)
                / (8 * meta.maxV);

        if (!interleaved) {
            // Convert pixel count to 8x8 block count for non-interleaved scan.
            var c = meta.components.get(compIdx[0]);
            int cw = (int) Math.ceil((double) meta.width * c.hFactor() / meta.maxH);
            int ch = (int) Math.ceil((double) meta.height * c.vFactor() / meta.maxV);
            outerX = (cw + 7) / 8;
            outerY = (ch + 7) / 8;
        }

        for (int my = 0; my < outerY; my++) {
            if (options.cancellationToken().isCancelled()) {
                throw new ImageDecodeCancelledException("JPEG decode cancelled");
            }
            for (int mx = 0; mx < outerX; mx++) {
                if (meta.restartInterval > 0 && mcuCount > 0 && mcuCount % meta.restartInterval == 0) {
                    reader.consumeRestart(rstIndex++);
                    for (int k = 0; k < prevDc.length; k++) prevDc[k] = 0;
                    eobRun[0] = 0;
                }
                for (int si = 0; si < ns; si++) {
                    int ci = compIdx[si];
                    var comp = meta.components.get(ci);
                    int vh = interleaved ? comp.vFactor() : 1;
                    int hh = interleaved ? comp.hFactor() : 1;
                    for (int v = 0; v < vh; v++) {
                        for (int h = 0; h < hh; h++) {
                            int bx = interleaved ? mx * hh + h : mx;
                            int by = interleaved ? my * vh + v : my;
                            int[] block = coeffs[ci][by * bXs[ci] + bx];
                            if (!meta.progressive) {
                                decodeBaselineBlock(reader, meta, dcId[si], acId[si], ci, prevDc, block);
                            } else if (ss == 0 && se == 0) {
                                decodeProgressiveDC(reader, meta, dcId[si], ci, ah, al, prevDc, block);
                            } else {
                                decodeProgressiveAC(reader, meta, acId[si], ss, se, ah, al, eobRun, block);
                            }
                        }
                    }
                }
                mcuCount++;
            }
        }
        return reader.alignToNextMarker();
    }

    /// Decodes one baseline sequential 8×8 block into zigzag coefficients.
    private static void decodeBaselineBlock(JPEGBitReader r, JPEGMetadata meta, int dcId, int acId,
                                            int ci, int[] prevDc, int[] block) {
        var dcTab = meta.dcTables[dcId];
        var acTab = meta.acTables[acId];
        if (dcTab == null || acTab == null) throw new CorruptImageException("Missing JPEG Huffman table");
        int s = dcTab.decode(r);
        if (s > 11) throw new CorruptImageException("Invalid JPEG DC category");
        prevDc[ci] += r.receiveExtend(s);
        block[0] = prevDc[ci];

        int k = 1;
        while (k < 64) {
            int rs = acTab.decode(r);
            int run = (rs >>> 4) & 0xF;
            int size = rs & 0xF;
            if (size == 0) {
                if (run == 0) break; // EOB
                if (run == 15) {
                    k += 16; // ZRL
                    continue;
                }
                throw new CorruptImageException("Invalid baseline JPEG AC symbol");
            }
            k += run;
            if (k >= 64) throw new CorruptImageException("JPEG AC coefficient overflow");
            block[k++] = r.receiveExtend(size);
        }
    }

    /// Decodes a progressive DC initial or refinement sample.
    private static void decodeProgressiveDC(JPEGBitReader r, JPEGMetadata meta, int dcId,
                                            int ci, int ah, int al, int[] prevDc, int[] block) {
        if (ah == 0) {
            var dcTab = meta.dcTables[dcId];
            if (dcTab == null) throw new CorruptImageException("Missing JPEG DC Huffman table");
            int s = dcTab.decode(r);
            if (s > 11) throw new CorruptImageException("Invalid JPEG DC category");
            prevDc[ci] += r.receiveExtend(s);
            block[0] = prevDc[ci] << al;
        } else {
            block[0] |= r.readBit() << al;
        }
    }

    /// Decodes a progressive AC initial or successive-approximation refinement block.
    private static void decodeProgressiveAC(JPEGBitReader r, JPEGMetadata meta, int acId,
                                            int ss, int se, int ah, int al, int[] eobRun, int[] block) {
        var acTab = meta.acTables[acId];
        if (acTab == null) throw new CorruptImageException("Missing JPEG AC Huffman table");
        if (ah == 0) {
            if (eobRun[0] > 0) {
                eobRun[0]--;
                return;
            }
            for (int k = ss; k <= se; ) {
                int rs = acTab.decode(r);
                int run = (rs >>> 4) & 0xF;
                int size = rs & 0xF;
                if (size == 0) {
                    if (run < 15) {
                        eobRun[0] = (1 << run) + r.readBits(run) - 1;
                        return;
                    }
                    k += 16;
                } else {
                    k += run;
                    if (k > se) throw new CorruptImageException("Progressive JPEG AC overflow");
                    block[k++] = r.receiveExtend(size) << al;
                }
            }
        } else {
            int p1 = 1 << al;
            int m1 = (-1) << al;
            int k = ss;
            if (eobRun[0] == 0) {
                for (; k <= se; k++) {
                    int rs = acTab.decode(r);
                    int run = (rs >>> 4) & 0xF;
                    int size = rs & 0xF;
                    int newVal = 0;
                    if (size == 0) {
                        if (run < 15) {
                            eobRun[0] = (1 << run) + r.readBits(run);
                            break;
                        }
                    } else if (size == 1) {
                        newVal = r.readBit() == 1 ? p1 : m1;
                    } else {
                        throw new CorruptImageException("Invalid progressive AC refinement size");
                    }
                    do {
                        int coef = block[k];
                        if (coef != 0) {
                            if (r.readBit() == 1 && (coef & p1) == 0) {
                                block[k] = coef >= 0 ? coef + p1 : coef + m1;
                            }
                        } else if (--run < 0) {
                            break;
                        }
                        k++;
                    } while (k <= se);
                    if (newVal != 0 && k <= se) {
                        block[k] = newVal;
                    }
                }
            }
            if (eobRun[0] > 0) {
                for (; k <= se; k++) {
                    int coef = block[k];
                    if (coef != 0 && r.readBit() == 1 && (coef & p1) == 0) {
                        block[k] = coef >= 0 ? coef + p1 : coef + m1;
                    }
                }
                eobRun[0]--;
            }
        }
    }

    /// Clamps a floating-point value to unsigned 8-bit {@code [0, 255]}.
    private static int clamp255(double value) {
        int r = (int) Math.round(value);
        return r < 0 ? 0 : Math.min(255, r);
    }
}
