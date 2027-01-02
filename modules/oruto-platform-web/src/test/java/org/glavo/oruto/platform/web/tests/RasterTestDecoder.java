package org.glavo.oruto.platform.web.tests;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.platform.web.internal.protocol.WebRasterEncoder;
import org.glavo.oruto.spi.surface.SoftwareCopyRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.junit.jupiter.api.Assertions.*;

/// Independent test decoder for unified Opcode 1 binary raster packets.
@NotNullByDefault
final class RasterTestDecoder {
    /// Decoded dirty rectangle entry with reconstructed RGBA8 bytes.
    @NotNullByDefault
    record DecodedRect(IntRect rect, int encoding, byte @Unmodifiable [] rgba) {
        /// Reads a packed little-endian RGBA pixel at {@code (x, y)}.
        int pixel(int x, int y) {
            int off = (y * rect.width() + x) * 4;
            return (rgba[off] & 0xFF)
                    | ((rgba[off + 1] & 0xFF) << 8)
                    | ((rgba[off + 2] & 0xFF) << 16)
                    | ((rgba[off + 3] & 0xFF) << 24);
        }
    }

    /// Decoded unified Opcode 1 raster packet.
    @NotNullByDefault
    record DecodedPacket(long surfaceId, long frameId, int width, int height, boolean reset,
                         @Unmodifiable List<SoftwareCopyRect> copyRects,
                         @Unmodifiable List<DecodedRect> rects) {
        /// Sends a frame acknowledgment for this packet.
        void ack(WebProbe tab) {
            tab.send("""
                    {"type":"frame_ack","surfaceId":%d,"frameId":%d}
                    """.formatted(surfaceId, frameId));
        }
    }

    /// No instances.
    private RasterTestDecoder() {}

    /// Parses and fully decodes a unified Opcode 1 packet, asserting strict bounds and exact lengths.
    static DecodedPacket decode(byte[] packet) {
        assertTrue(packet.length >= WebRasterEncoder.FRAME_HEADER_BYTES, "Truncated header");
        var b = ByteBuffer.wrap(packet);
        assertEquals(WebRasterEncoder.OPCODE_RASTER, b.get(), "Expected unified Opcode 1");
        long surfaceId = b.getLong();
        long frameId = b.getLong();
        int width = b.getInt();
        int height = b.getInt();
        int flags = Byte.toUnsignedInt(b.get());
        assertEquals(0, flags & ~1, "Unexpected frame flags");
        boolean reset = (flags & 1) != 0;
        int copyCount = Short.toUnsignedInt(b.getShort());
        int rectCount = Short.toUnsignedInt(b.getShort());
        assertTrue(width > 0 && height > 0);
        assertTrue(copyCount > 0 || rectCount > 0, "Empty raster packet");

        var copies = new ArrayList<SoftwareCopyRect>(copyCount);
        for (int i = 0; i < copyCount; i++) {
            var cr = new SoftwareCopyRect(b.getInt(), b.getInt(), b.getInt(), b.getInt(), b.getInt(), b.getInt());
            assertTrue(cr.within(width, height), "CopyRect out of bounds: " + cr);
            copies.add(cr);
        }

        var rects = new ArrayList<DecodedRect>(rectCount);
        for (int i = 0; i < rectCount; i++) {
            var rect = new IntRect(b.getInt(), b.getInt(), b.getInt(), b.getInt());
            assertTrue(rect.width() > 0 && rect.height() > 0);
            assertTrue(rect.right() <= width && rect.bottom() <= height, "Rect out of bounds: " + rect);
            int encoding = Byte.toUnsignedInt(b.get());
            int payloadLen = b.getInt();
            assertTrue(payloadLen > 0 && b.remaining() >= payloadLen);
            int payloadStart = b.position();
            byte[] rgba = decodeRectPayload(packet, payloadStart, payloadLen, rect.width(), rect.height(), encoding);
            b.position(payloadStart + payloadLen);
            rects.add(new DecodedRect(rect, encoding, rgba));
        }
        assertEquals(packet.length, b.position(), "Trailing garbage bytes");
        return new DecodedPacket(surfaceId, frameId, width, height, reset, List.copyOf(copies), List.copyOf(rects));
    }

    /// Decodes a single rectangle payload into tightly packed RGBA8 bytes.
    private static byte[] decodeRectPayload(byte[] packet, int offset, int length,
                                            int width, int height, int encoding) {
        int rawBytes = width * height * 4;
        if (encoding == WebRasterEncoder.ENCODING_RAW_RGBA) {
            assertEquals(rawBytes, length);
            var out = new byte[rawBytes];
            System.arraycopy(packet, offset, out, 0, rawBytes);
            return out;
        }
        assertTrue(length >= WebRasterEncoder.PLANAR_HEADER_BYTES);
        int planarFlags = packet[offset] & 0xFF;
        int uncompressedBytes = ByteBuffer.wrap(packet, offset + 1, 4).getInt();
        boolean opaque = (planarFlags & WebRasterEncoder.PLANAR_FLAG_OPAQUE) != 0;
        int expectedPlanar = width * height * (opaque ? 3 : 4);
        assertEquals(expectedPlanar, uncompressedBytes);
        byte[] planar = new byte[uncompressedBytes];
        int dataOffset = offset + WebRasterEncoder.PLANAR_HEADER_BYTES;
        int dataLen = length - WebRasterEncoder.PLANAR_HEADER_BYTES;
        if (encoding == WebRasterEncoder.ENCODING_PLANAR_LZ4) {
            decodeLZ4(packet, dataOffset, dataLen, planar);
        } else if (encoding == WebRasterEncoder.ENCODING_PLANAR_DEFLATE) {
            inflateRaw(packet, dataOffset, dataLen, planar);
        } else {
            fail("Unsupported encoding: " + encoding);
        }
        return unfilterPlanar(planar, width, height, planarFlags);
    }

    /// Decodes a standard raw LZ4 block into {@code dst}.
    private static void decodeLZ4(byte[] src, int offset, int length, byte[] dst) {
        int srcPos = offset;
        int srcEnd = offset + length;
        int dstPos = 0;
        while (srcPos < srcEnd) {
            int token = src[srcPos++] & 0xFF;
            int litLen = token >>> 4;
            if (litLen == 15) {
                int ext;
                do {
                    assertTrue(srcPos < srcEnd);
                    ext = src[srcPos++] & 0xFF;
                    litLen += ext;
                } while (ext == 255);
            }
            assertTrue(srcPos + litLen <= srcEnd && dstPos + litLen <= dst.length);
            System.arraycopy(src, srcPos, dst, dstPos, litLen);
            srcPos += litLen;
            dstPos += litLen;
            if (srcPos == srcEnd) break;
            assertTrue(srcPos + 2 <= srcEnd);
            int matchOffset = (src[srcPos] & 0xFF) | ((src[srcPos + 1] & 0xFF) << 8);
            srcPos += 2;
            assertTrue(matchOffset > 0 && matchOffset <= dstPos);
            int matchLen = (token & 0x0F) + 4;
            if ((token & 0x0F) == 15) {
                int ext;
                do {
                    assertTrue(srcPos < srcEnd);
                    ext = src[srcPos++] & 0xFF;
                    matchLen += ext;
                } while (ext == 255);
            }
            assertTrue(dstPos + matchLen <= dst.length);
            int ref = dstPos - matchOffset;
            for (int i = 0; i < matchLen; i++) {
                dst[dstPos++] = dst[ref++];
            }
        }
        assertEquals(dst.length, dstPos);
    }

    /// Inflates a raw RFC 1951 deflate payload into {@code dst}.
    private static void inflateRaw(byte[] src, int offset, int length, byte[] dst) {
        var inflater = new Inflater(true);
        try {
            inflater.setInput(src, offset, length);
            int produced = inflater.inflate(dst);
            assertEquals(dst.length, produced);
            assertTrue(inflater.finished());
        } catch (DataFormatException ex) {
            throw new AssertionError("Invalid deflate payload", ex);
        } finally {
            inflater.end();
        }
    }

    /// Reverses planar delta prediction, green decorrelation, and opaque alpha elision.
    private static byte[] unfilterPlanar(byte[] planar, int width, int height, int flags) {
        boolean opaque = (flags & WebRasterEncoder.PLANAR_FLAG_OPAQUE) != 0;
        boolean greenDec = (flags & WebRasterEncoder.PLANAR_FLAG_GREEN_DECORRELATE) != 0;
        int predictor = (flags >>> WebRasterEncoder.PLANAR_PREDICTOR_SHIFT) & 3;
        int px = width * height;
        var out = new byte[px * 4];
        int outPos = 0;
        int idx = 0;
        for (int y = 0; y < height; y++) {
            int v0 = 0;
            int v1 = 0;
            int v2 = 0;
            int v3 = 0;
            for (int x = 0; x < width; x++) {
                if (predictor == WebRasterEncoder.PREDICTOR_NONE) {
                    v0 = planar[idx] & 0xFF;
                    v1 = planar[px + idx] & 0xFF;
                    v2 = planar[2 * px + idx] & 0xFF;
                    v3 = opaque ? 255 : (planar[3 * px + idx] & 0xFF);
                } else if (predictor == WebRasterEncoder.PREDICTOR_SUB_LEFT) {
                    v0 = (v0 + (planar[idx] & 0xFF)) & 0xFF;
                    v1 = (v1 + (planar[px + idx] & 0xFF)) & 0xFF;
                    v2 = (v2 + (planar[2 * px + idx] & 0xFF)) & 0xFF;
                    v3 = opaque ? 255 : ((v3 + (planar[3 * px + idx] & 0xFF)) & 0xFF);
                } else if (predictor == WebRasterEncoder.PREDICTOR_UP_PREV_ROW) {
                    if (y == 0) {
                        v0 = planar[idx] & 0xFF;
                        v1 = planar[px + idx] & 0xFF;
                        v2 = planar[2 * px + idx] & 0xFF;
                        v3 = opaque ? 255 : (planar[3 * px + idx] & 0xFF);
                    } else {
                        int prev = outPos - width * 4;
                        if (greenDec) {
                            int pg = out[prev + 1] & 0xFF;
                            v0 = (pg + (planar[idx] & 0xFF)) & 0xFF;
                            v1 = ((((out[prev] & 0xFF) - pg) & 0xFF) + (planar[px + idx] & 0xFF)) & 0xFF;
                            v2 = ((((out[prev + 2] & 0xFF) - pg) & 0xFF) + (planar[2 * px + idx] & 0xFF)) & 0xFF;
                        } else {
                            v0 = ((out[prev] & 0xFF) + (planar[idx] & 0xFF)) & 0xFF;
                            v1 = ((out[prev + 1] & 0xFF) + (planar[px + idx] & 0xFF)) & 0xFF;
                            v2 = ((out[prev + 2] & 0xFF) + (planar[2 * px + idx] & 0xFF)) & 0xFF;
                        }
                        v3 = opaque ? 255 : (((out[prev + 3] & 0xFF) + (planar[3 * px + idx] & 0xFF)) & 0xFF);
                    }
                } else {
                    fail("Invalid predictor: " + predictor);
                }
                if (greenDec) {
                    out[outPos] = (byte) (v1 + v0);
                    out[outPos + 1] = (byte) v0;
                    out[outPos + 2] = (byte) (v2 + v0);
                } else {
                    out[outPos] = (byte) v0;
                    out[outPos + 1] = (byte) v1;
                    out[outPos + 2] = (byte) v2;
                }
                out[outPos + 3] = (byte) v3;
                outPos += 4;
                idx++;
            }
        }
        return out;
    }

    /// Applies {@code copyRects} and dirty rectangles onto a full-frame RGBA8 canvas array.
    static void applyToCanvas(byte[] canvas, int width, int height, DecodedPacket packet) {
        int stride = width * 4;
        for (var cr : packet.copyRects()) {
            int rowBytes = cr.width() * 4;
            if (cr.dstY() > cr.srcY()) {
                for (int row = cr.height() - 1; row >= 0; row--) {
                    int srcOff = (cr.srcY() + row) * stride + cr.srcX() * 4;
                    int dstOff = (cr.dstY() + row) * stride + cr.dstX() * 4;
                    System.arraycopy(canvas, srcOff, canvas, dstOff, rowBytes);
                }
            } else {
                for (int row = 0; row < cr.height(); row++) {
                    int srcOff = (cr.srcY() + row) * stride + cr.srcX() * 4;
                    int dstOff = (cr.dstY() + row) * stride + cr.dstX() * 4;
                    System.arraycopy(canvas, srcOff, canvas, dstOff, rowBytes);
                }
            }
        }
        for (var dr : packet.rects()) {
            var r = dr.rect();
            int rowBytes = r.width() * 4;
            for (int row = 0; row < r.height(); row++) {
                System.arraycopy(dr.rgba(), row * rowBytes, canvas,
                        (r.y() + row) * stride + r.x() * 4, rowBytes);
            }
        }
    }
}
