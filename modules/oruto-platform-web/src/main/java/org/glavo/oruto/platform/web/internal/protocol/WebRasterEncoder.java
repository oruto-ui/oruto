package org.glavo.oruto.platform.web.internal.protocol;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.zip.Deflater;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.SoftwareCopyRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reusable per-worker encoder for the unified Opcode 1 binary raster frame protocol.
///
/// Reads strided RGBA8 pixels directly from a {@link MemorySegment}, applies an optional planar
/// preprocessor (opaque-alpha elision, reversible green-channel decorrelation, and byte delta
/// prediction), and encodes each rectangle using {@code RAW_RGBA}, standard raw LZ4 block
/// compression ({@code PLANAR_LZ4}), or raw RFC 1951 deflate ({@code PLANAR_DEFLATE}).
@NotNullByDefault
public final class WebRasterEncoder implements AutoCloseable {
    /// Unified binary raster frame opcode.
    public static final byte OPCODE_RASTER = 1;
    /// Fixed Opcode 1 frame header length in bytes.
    public static final int FRAME_HEADER_BYTES = 1 + 2 * Long.BYTES + 2 * Integer.BYTES + 1 + 2 * Short.BYTES;
    /// Fixed CopyRect record length in bytes.
    public static final int COPY_RECT_BYTES = 6 * Integer.BYTES;
    /// Fixed dirty-rectangle entry header length in bytes.
    public static final int RECT_ENTRY_HEADER_BYTES = 4 * Integer.BYTES + 1 + Integer.BYTES;
    /// Fixed prefix length (`planarFlags` + `uncompressedBytes`) for planar-compressed payloads.
    public static final int PLANAR_HEADER_BYTES = 1 + Integer.BYTES;
    /// Frame header flag indicating a full baseline reset.
    public static final byte FRAME_FLAG_RESET = 1;

    /// Tightly packed uncompressed RGBA8 pixel bytes.
    public static final int ENCODING_RAW_RGBA = 0;
    /// Planar preprocessed payload compressed with a standard raw LZ4 block.
    public static final int ENCODING_PLANAR_LZ4 = 1;
    /// Planar preprocessed payload compressed with raw RFC 1951 deflate.
    public static final int ENCODING_PLANAR_DEFLATE = 2;

    /// Planar flag indicating all pixels have alpha 255 and the alpha plane is omitted.
    public static final int PLANAR_FLAG_OPAQUE = 0x01;
    /// Planar flag indicating reversible `(G, R - G, B - G)` channel decorrelation.
    public static final int PLANAR_FLAG_GREEN_DECORRELATE = 0x02;
    /// Bit shift of the 2-bit predictor field inside `planarFlags`.
    public static final int PLANAR_PREDICTOR_SHIFT = 2;
    /// No spatial delta prediction.
    public static final int PREDICTOR_NONE = 0;
    /// Horizontal per-plane byte delta prediction.
    public static final int PREDICTOR_SUB_LEFT = 1;
    /// Vertical per-plane byte delta prediction.
    public static final int PREDICTOR_UP_PREV_ROW = 2;

    /// Pixel-count ceiling at or below which rectangles use the `RAW_RGBA` fast path.
    public static final int TINY_RECT_MAX_PIXELS = 256;
    /// Pixel-count floor at which adaptive `AUTO` mode may step down to `PLANAR_DEFLATE`.
    public static final int DEFLATE_MIN_PIXELS = 4096;

    /// Number of bits used to index the LZ4 hash table (4096 entries).
    private static final int LZ4_HASH_LOG = 12;
    /// Number of entries in the reusable LZ4 hash table.
    private static final int LZ4_HASH_SIZE = 1 << LZ4_HASH_LOG;
    /// Multiplicative hash constant for 32-bit LZ4 sequence hashing.
    private static final int LZ4_HASH_MULT = 0x9E3779B1;
    /// Minimum match length encoded by standard LZ4 blocks.
    private static final int LZ4_MIN_MATCH = 4;
    /// Standard LZ4 trailing incompressible margin before end of block.
    private static final int LZ4_MFLIMIT = 12;
    /// Standard LZ4 final literal run count required at the end of a block.
    private static final int LZ4_LAST_LITERALS = 5;
    /// Maximum representable 16-bit LZ4 match offset.
    private static final int LZ4_MAX_OFFSET = 65_535;
    /// Extra compression-output headroom requested for deflate scratch storage.
    private static final int DEFLATE_SCRATCH_MARGIN = 64;

    /// Reusable planar-channel scratch buffer.
    private byte[] planarScratch = new byte[0];
    /// Reusable compression output scratch buffer.
    private byte[] compressScratch = new byte[0];
    /// Reusable 4096-entry LZ4 hash table storing last-seen source offsets.
    private final int[] hashTable = new int[LZ4_HASH_SIZE];
    /// Lazily allocated raw RFC 1951 deflater reused across rectangles.
    private @Nullable Deflater deflater;
    /// Compression level currently configured on {@link #deflater}.
    private int deflaterLevel = -1;

    /// Encoded rectangle payload paired with its coordinates and chosen wire encoding.
    @NotNullByDefault
    public record EncodedRect(int x, int y, int width, int height, int encoding, byte @Unmodifiable [] payload) {
        /// Returns the total encoded wire entry size including its 21-byte entry header.
        public int wireBytes() {
            return Math.addExact(RECT_ENTRY_HEADER_BYTES, payload.length);
        }
    }

    /// Creates a reusable encoder with empty scratch buffers.
    public WebRasterEncoder() {}

    /// Encodes one strided RGBA8 rectangle with default planar settings (`greenDecorrelate = true`,
    /// `SUB_LEFT` predictor), automatically falling back to `RAW_RGBA` for tiny or incompressible input.
    public EncodedRect encodeRect(MemorySegment pixels, long baseOffset, int strideBytes,
                                  int x, int y, int width, int height,
                                  int requestedEncoding, int deflateLevel) {
        return encodeRect(pixels, baseOffset, strideBytes, x, y, width, height,
                requestedEncoding, true, PREDICTOR_SUB_LEFT, deflateLevel);
    }

    /// Encodes one strided RGBA8 rectangle with explicit planar preprocessor options, falling back to
    /// `RAW_RGBA` when compression does not reduce size below the raw pixel byte count.
    public EncodedRect encodeRect(MemorySegment pixels, long baseOffset, int strideBytes,
                                  int x, int y, int width, int height,
                                  int requestedEncoding, boolean greenDecorrelate,
                                  int predictor, int deflateLevel) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Rectangle dimensions must be positive");
        }
        if (strideBytes < width * 4) {
            throw new IllegalArgumentException("Stride smaller than rectangle row bytes");
        }
        if (predictor < PREDICTOR_NONE || predictor > PREDICTOR_UP_PREV_ROW) {
            throw new IllegalArgumentException("Unsupported planar predictor: " + predictor);
        }
        long pixelCountLong = (long) width * height;
        int rawSize = Math.multiplyExact(Math.toIntExact(pixelCountLong), 4);
        if (requestedEncoding == ENCODING_RAW_RGBA || pixelCountLong <= TINY_RECT_MAX_PIXELS) {
            return new EncodedRect(x, y, width, height, ENCODING_RAW_RGBA,
                    packRawRGBA(pixels, baseOffset, strideBytes, width, height, rawSize));
        }

        int pixelCount = (int) pixelCountLong;
        ensurePlanarCapacity(rawSize);
        boolean opaque = preprocessPlanar(pixels, baseOffset, strideBytes, width, height,
                greenDecorrelate, predictor, planarScratch);
        int planeCount = opaque ? 3 : 4;
        int uncompressedBytes = pixelCount * planeCount;
        int planarFlags = (opaque ? PLANAR_FLAG_OPAQUE : 0)
                | (greenDecorrelate ? PLANAR_FLAG_GREEN_DECORRELATE : 0)
                | (predictor << PLANAR_PREDICTOR_SHIFT);

        int maxCompressed = rawSize - PLANAR_HEADER_BYTES - 1;
        if (maxCompressed > 0) {
            int compressedLen = switch (requestedEncoding) {
                case ENCODING_PLANAR_LZ4 -> compressLZ4(planarScratch, uncompressedBytes, maxCompressed);
                case ENCODING_PLANAR_DEFLATE -> compressDeflate(planarScratch, uncompressedBytes, maxCompressed, deflateLevel);
                default -> throw new IllegalArgumentException("Unsupported encoding: " + requestedEncoding);
            };
            if (compressedLen > 0 && PLANAR_HEADER_BYTES + compressedLen < rawSize) {
                byte[] payload = new byte[PLANAR_HEADER_BYTES + compressedLen];
                payload[0] = (byte) planarFlags;
                writeBE32(payload, 1, uncompressedBytes);
                System.arraycopy(compressScratch, 0, payload, PLANAR_HEADER_BYTES, compressedLen);
                return new EncodedRect(x, y, width, height, requestedEncoding, payload);
            }
        }
        return new EncodedRect(x, y, width, height, ENCODING_RAW_RGBA,
                packRawRGBA(pixels, baseOffset, strideBytes, width, height, rawSize));
    }

    /// Encodes a single-rectangle Opcode 1 frame packet directly from a strided RGBA8 segment.
    public byte @Unmodifiable [] encodeSingleFrame(long surfaceId, long frameId, int frameWidth, int frameHeight,
                                                   boolean reset, IntRect rect, MemorySegment pixels,
                                                   long baseOffset, int strideBytes,
                                                   int requestedEncoding, int deflateLevel) {
        EncodedRect encoded = encodeRect(pixels, baseOffset, strideBytes,
                rect.x(), rect.y(), rect.width(), rect.height(), requestedEncoding, deflateLevel);
        return assemblePacket(surfaceId, frameId, frameWidth, frameHeight, reset, List.of(), List.of(encoded));
    }

    /// Assembles a complete unified Opcode 1 frame packet in deterministic order.
    public static byte @Unmodifiable [] assemblePacket(long surfaceId, long frameId,
                                                       int frameWidth, int frameHeight, boolean reset,
                                                       @Unmodifiable List<SoftwareCopyRect> copyRects,
                                                       @Unmodifiable List<EncodedRect> rects) {
        int totalSize = Math.addExact(FRAME_HEADER_BYTES, Math.multiplyExact(copyRects.size(), COPY_RECT_BYTES));
        for (var rect : rects) {
            totalSize = Math.addExact(totalSize, rect.wireBytes());
        }
        var buffer = ByteBuffer.allocate(totalSize);
        buffer.put(OPCODE_RASTER)
                .putLong(surfaceId)
                .putLong(frameId)
                .putInt(frameWidth)
                .putInt(frameHeight)
                .put(reset ? FRAME_FLAG_RESET : 0)
                .putShort((short) copyRects.size())
                .putShort((short) rects.size());
        for (var cr : copyRects) {
            buffer.putInt(cr.srcX())
                    .putInt(cr.srcY())
                    .putInt(cr.width())
                    .putInt(cr.height())
                    .putInt(cr.dstX())
                    .putInt(cr.dstY());
        }
        for (var rect : rects) {
            buffer.putInt(rect.x())
                    .putInt(rect.y())
                    .putInt(rect.width())
                    .putInt(rect.height())
                    .put((byte) rect.encoding())
                    .putInt(rect.payload().length)
                    .put(rect.payload());
        }
        return buffer.array();
    }

    /// Compresses {@code src[0..srcLen)} into a reusable standard raw LZ4 block buffer.
    /// Returns the compressed byte count, or {@code 0} when output would exceed {@code maxOut}.
    public int compressLZ4Block(byte[] src, int srcLen, byte[] dst, int maxOut) {
        if (srcLen < 0 || maxOut <= 0 || src.length < srcLen || dst.length < maxOut) {
            return 0;
        }
        Arrays.fill(hashTable, -1);
        int ip = 0;
        int anchor = 0;
        int op = 0;
        int srcLimit = srcLen - LZ4_MFLIMIT;
        int matchLimit = srcLen - LZ4_LAST_LITERALS;

        if (srcLen >= LZ4_MFLIMIT) {
            while (ip < srcLimit) {
                int step = 1;
                int findMatchAttempts = 1 << 6;
                int ref = -1;
                int matchPos = ip;
                // Search forward until a 4-byte match within the 64 KiB LZ4 window is found.
                while (matchPos < srcLimit) {
                    int h = hash4(readLE32(src, matchPos));
                    ref = hashTable[h];
                    hashTable[h] = matchPos;
                    if (ref >= 0 && matchPos - ref <= LZ4_MAX_OFFSET
                            && readLE32(src, ref) == readLE32(src, matchPos)) {
                        break;
                    }
                    int nextStep = (findMatchAttempts++) >>> 6;
                    matchPos += step;
                    step = nextStep;
                    ref = -1;
                }
                if (ref < 0) {
                    break;
                }
                ip = matchPos;
                // Backtrack match start up to the current literal anchor when preceding bytes match.
                while (ip > anchor && ref > 0 && src[ip - 1] == src[ref - 1]) {
                    ip--;
                    ref--;
                }

                int litLen = ip - anchor;
                if (op + 1 + extraLengthBytes(litLen) + litLen + 2 > maxOut) {
                    return 0;
                }
                int tokenPos = op++;
                int token = Math.min(litLen, 15) << 4;
                if (litLen >= 15) {
                    op = writeLength(dst, op, litLen - 15);
                }
                System.arraycopy(src, anchor, dst, op, litLen);
                op += litLen;

                int offset = ip - ref;
                dst[op++] = (byte) offset;
                dst[op++] = (byte) (offset >>> 8);

                int matchStart = ip;
                ip += LZ4_MIN_MATCH;
                ref += LZ4_MIN_MATCH;
                while (ip < matchLimit && src[ip] == src[ref]) {
                    ip++;
                    ref++;
                }

                int ml = (ip - matchStart) - LZ4_MIN_MATCH;
                if (ml >= 15) {
                    token |= 15;
                    int extra = extraLengthBytes(ml);
                    if (op + extra > maxOut) {
                        return 0;
                    }
                    op = writeLength(dst, op, ml - 15);
                } else {
                    token |= ml;
                }
                dst[tokenPos] = (byte) token;
                anchor = ip;
                if (ip - 2 >= 0 && ip - 2 < srcLimit) {
                    hashTable[hash4(readLE32(src, ip - 2))] = ip - 2;
                }
            }
        }

        int lastLiterals = srcLen - anchor;
        if (op + 1 + extraLengthBytes(lastLiterals) + lastLiterals > maxOut) {
            return 0;
        }
        dst[op++] = (byte) (Math.min(lastLiterals, 15) << 4);
        if (lastLiterals >= 15) {
            op = writeLength(dst, op, lastLiterals - 15);
        }
        System.arraycopy(src, anchor, dst, op, lastLiterals);
        return op + lastLiterals;
    }

    /// Runs the LZ4 block compressor into {@link #compressScratch}.
    private int compressLZ4(byte[] src, int srcLen, int maxOut) {
        ensureCompressCapacity(maxOut);
        return compressLZ4Block(src, srcLen, compressScratch, maxOut);
    }

    /// Runs the reusable raw RFC 1951 deflater into {@link #compressScratch}.
    private int compressDeflate(byte[] src, int srcLen, int maxOut, int level) {
        int scratchNeeded = Math.max(maxOut + 1, DEFLATE_SCRATCH_MARGIN);
        ensureCompressCapacity(scratchNeeded);
        Deflater d = deflater;
        if (d == null) {
            d = new Deflater(level, true);
            deflater = d;
            deflaterLevel = level;
        } else {
            d.reset();
            if (deflaterLevel != level) {
                d.setLevel(level);
                deflaterLevel = level;
            }
        }
        d.setInput(src, 0, srcLen);
        d.finish();
        int total = 0;
        while (!d.finished()) {
            int remaining = maxOut - total;
            if (remaining <= 0) {
                // Probe whether more output remains so exact-limit incompressible input falls back cleanly.
                int extra = d.deflate(compressScratch, total, 1);
                if (extra > 0 || !d.finished()) {
                    return 0;
                }
                break;
            }
            int produced = d.deflate(compressScratch, total, remaining);
            if (produced == 0 && !d.finished()) {
                return 0;
            }
            total += produced;
        }
        return total;
    }

    /// Converts strided RGBA8 pixels into contiguous planar channels with optional green decorrelation
    /// and byte delta prediction, returning {@code true} when every pixel has alpha 255.
    private static boolean preprocessPlanar(MemorySegment pixels, long baseOffset, int strideBytes,
                                            int width, int height, boolean greenDecorrelate,
                                            int predictor, byte[] out) {
        int pixelCount = width * height;
        int p0Base = 0;
        int p1Base = pixelCount;
        int p2Base = pixelCount * 2;
        int p3Base = pixelCount * 3;
        boolean opaque = true;
        int idx = 0;

        if (predictor == PREDICTOR_NONE) {
            for (int y = 0; y < height; y++) {
                long rowOff = baseOffset + (long) y * strideBytes;
                for (int x = 0; x < width; x++) {
                    long px = rowOff + (long) x * 4;
                    int r = pixels.get(ValueLayout.JAVA_BYTE, px) & 0xFF;
                    int g = pixels.get(ValueLayout.JAVA_BYTE, px + 1) & 0xFF;
                    int b = pixels.get(ValueLayout.JAVA_BYTE, px + 2) & 0xFF;
                    int a = pixels.get(ValueLayout.JAVA_BYTE, px + 3) & 0xFF;
                    if (a != 255) opaque = false;
                    if (greenDecorrelate) {
                        out[p0Base + idx] = (byte) g;
                        out[p1Base + idx] = (byte) (r - g);
                        out[p2Base + idx] = (byte) (b - g);
                    } else {
                        out[p0Base + idx] = (byte) r;
                        out[p1Base + idx] = (byte) g;
                        out[p2Base + idx] = (byte) b;
                    }
                    out[p3Base + idx] = (byte) a;
                    idx++;
                }
            }
        } else if (predictor == PREDICTOR_SUB_LEFT) {
            for (int y = 0; y < height; y++) {
                long rowOff = baseOffset + (long) y * strideBytes;
                int prev0 = 0;
                int prev1 = 0;
                int prev2 = 0;
                int prev3 = 0;
                for (int x = 0; x < width; x++) {
                    long px = rowOff + (long) x * 4;
                    int r = pixels.get(ValueLayout.JAVA_BYTE, px) & 0xFF;
                    int g = pixels.get(ValueLayout.JAVA_BYTE, px + 1) & 0xFF;
                    int b = pixels.get(ValueLayout.JAVA_BYTE, px + 2) & 0xFF;
                    int a = pixels.get(ValueLayout.JAVA_BYTE, px + 3) & 0xFF;
                    if (a != 255) opaque = false;
                    int c0 = greenDecorrelate ? g : r;
                    int c1 = greenDecorrelate ? ((r - g) & 0xFF) : g;
                    int c2 = greenDecorrelate ? ((b - g) & 0xFF) : b;
                    out[p0Base + idx] = (byte) (c0 - prev0);
                    out[p1Base + idx] = (byte) (c1 - prev1);
                    out[p2Base + idx] = (byte) (c2 - prev2);
                    out[p3Base + idx] = (byte) (a - prev3);
                    prev0 = c0;
                    prev1 = c1;
                    prev2 = c2;
                    prev3 = a;
                    idx++;
                }
            }
        } else {
            for (int y = 0; y < height; y++) {
                long rowOff = baseOffset + (long) y * strideBytes;
                long prevRowOff = rowOff - strideBytes;
                for (int x = 0; x < width; x++) {
                    long px = rowOff + (long) x * 4;
                    int r = pixels.get(ValueLayout.JAVA_BYTE, px) & 0xFF;
                    int g = pixels.get(ValueLayout.JAVA_BYTE, px + 1) & 0xFF;
                    int b = pixels.get(ValueLayout.JAVA_BYTE, px + 2) & 0xFF;
                    int a = pixels.get(ValueLayout.JAVA_BYTE, px + 3) & 0xFF;
                    if (a != 255) opaque = false;
                    int c0 = greenDecorrelate ? g : r;
                    int c1 = greenDecorrelate ? ((r - g) & 0xFF) : g;
                    int c2 = greenDecorrelate ? ((b - g) & 0xFF) : b;
                    if (y == 0) {
                        out[p0Base + idx] = (byte) c0;
                        out[p1Base + idx] = (byte) c1;
                        out[p2Base + idx] = (byte) c2;
                        out[p3Base + idx] = (byte) a;
                    } else {
                        long up = prevRowOff + (long) x * 4;
                        int ur = pixels.get(ValueLayout.JAVA_BYTE, up) & 0xFF;
                        int ug = pixels.get(ValueLayout.JAVA_BYTE, up + 1) & 0xFF;
                        int ub = pixels.get(ValueLayout.JAVA_BYTE, up + 2) & 0xFF;
                        int ua = pixels.get(ValueLayout.JAVA_BYTE, up + 3) & 0xFF;
                        int u0 = greenDecorrelate ? ug : ur;
                        int u1 = greenDecorrelate ? ((ur - ug) & 0xFF) : ug;
                        int u2 = greenDecorrelate ? ((ub - ug) & 0xFF) : ub;
                        out[p0Base + idx] = (byte) (c0 - u0);
                        out[p1Base + idx] = (byte) (c1 - u1);
                        out[p2Base + idx] = (byte) (c2 - u2);
                        out[p3Base + idx] = (byte) (a - ua);
                    }
                    idx++;
                }
            }
        }
        return opaque;
    }

    /// Copies tightly packed RGBA8 rows directly from {@code pixels} into a fresh byte array.
    private static byte[] packRawRGBA(MemorySegment pixels, long baseOffset, int strideBytes,
                                      int width, int height, int rawSize) {
        byte[] out = new byte[rawSize];
        int rowBytes = width * 4;
        var dst = MemorySegment.ofArray(out);
        if (strideBytes == rowBytes) {
            MemorySegment.copy(pixels, baseOffset, dst, 0L, rawSize);
        } else {
            for (int row = 0; row < height; row++) {
                MemorySegment.copy(pixels, baseOffset + (long) row * strideBytes,
                        dst, (long) row * rowBytes, rowBytes);
            }
        }
        return out;
    }

    /// Grows {@link #planarScratch} when a larger rectangle is encoded.
    private void ensurePlanarCapacity(int needed) {
        if (planarScratch.length < needed) {
            planarScratch = new byte[needed];
        }
    }

    /// Grows {@link #compressScratch} when a larger compression output buffer is needed.
    private void ensureCompressCapacity(int needed) {
        if (compressScratch.length < needed) {
            compressScratch = new byte[needed];
        }
    }

    /// Releases any lazily allocated native {@link Deflater} resources held by this encoder.
    @Override
    public void close() {
        @Nullable Deflater d = deflater;
        if (d != null) {
            deflater = null;
            deflaterLevel = -1;
            d.end();
        }
    }

    /// Reads an unaligned 32-bit little-endian sequence from {@code src}.
    private static int readLE32(byte[] src, int pos) {
        return (src[pos] & 0xFF)
                | ((src[pos + 1] & 0xFF) << 8)
                | ((src[pos + 2] & 0xFF) << 16)
                | ((src[pos + 3] & 0xFF) << 24);
    }

    /// Hashes a 4-byte sequence into the 4096-entry LZ4 hash table.
    private static int hash4(int value) {
        return (value * LZ4_HASH_MULT) >>> (32 - LZ4_HASH_LOG);
    }

    /// Returns the number of extra LZ4 length-extension bytes required for {@code len}.
    private static int extraLengthBytes(int len) {
        return len < 15 ? 0 : (len - 15) / 255 + 1;
    }

    /// Writes an LZ4 extended length (`len >= 15` already reduced by 15).
    private static int writeLength(byte[] dst, int pos, int rem) {
        while (rem >= 255) {
            dst[pos++] = (byte) 255;
            rem -= 255;
        }
        dst[pos++] = (byte) rem;
        return pos;
    }

    /// Writes a big-endian 32-bit integer into {@code dst} at {@code offset}.
    private static void writeBE32(byte[] dst, int offset, int value) {
        dst[offset] = (byte) (value >>> 24);
        dst[offset + 1] = (byte) (value >>> 16);
        dst[offset + 2] = (byte) (value >>> 8);
        dst[offset + 3] = (byte) value;
    }
}
