package org.glavo.oruto.render.cpu.internal.tile;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorMapping;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.render.cpu.internal.kernel.TileKernels;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Encodes composited linear RGBA tile planes into 8-bit, FP16, or packed target formats with
/// optional color management, Bayer dithering, and L1-resident rotated scanout writeback.
@NotNullByDefault
final class TilePixelOutput {
    /// Centered thresholds in units of one output code.
    private static final float @Unmodifiable [] BAYER4 = thresholds();

    /// One encoded output row scratch buffer.
    private byte[] row = new byte[128];
    /// L1-resident scratch buffer used to transpose a single tile before flushing rotated scanlines.
    private byte[] rotatedTile = new byte[0];
    /// Reusable RGB triplet for zero-allocation color-managed output encoding.
    private final float[] rgbScratch = new float[3];
    /// Reusable planar 32x32 tile buffer allocated lazily only when SIMD packing is active.
    private float[] planarScratch = new float[0];

    /// Builds a zero-mean 4 by 4 Bayer matrix.
    private static float @Unmodifiable [] thresholds() {
        float[] matrix = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};
        for (int i = 0; i < matrix.length; i++) matrix[i] = (matrix[i] + 0.5f) / 16 - 0.5f;
        return matrix;
    }

    /// Fills a uniform-color tile directly into the destination segment.
    void writeUniform(TileOutput target, float[] color, int x, int y, int right, int bottom) {
        if (target.format.isSubByte()) {
            writeUniformSubByte(target, color, x, y, right, bottom);
            return;
        }
        int bpp = target.format.bytesPerPixel();
        if (bpp == 8) encodeFloat16Row(target, color, 0, 8);
        else encodeRow(target, color, 0, 4);
        int bytes = (right - x) * bpp;
        if (row.length < bytes) {
            byte[] grown = new byte[bytes];
            System.arraycopy(row, 0, grown, 0, bpp);
            row = grown;
        }
        for (int n = bpp; n < bytes; n *= 2) System.arraycopy(row, 0, row, n, Math.min(n, bytes - n));
        long offset = target.offset + (long) y * target.stride + (long) x * bpp;
        for (int j = y; j < bottom; j++, offset += target.stride) {
            MemorySegment.copy(row, 0, target.storage, JAVA_BYTE, offset, bytes);
        }
    }

    /// Packs a solid-color tile into repeated MSB-first bit patterns for {@code I1}, {@code I2}, or {@code I4}.
    private void writeUniformSubByte(TileOutput target, float[] color, int x, int y, int right, int bottom) {
        int startX = Math.max(x, target.left);
        int endX = Math.min(right, target.right);
        int startY = Math.max(y, target.top);
        int endY = Math.min(bottom, target.bottom);
        if (endX <= startX || endY <= startY) return;
        int bits = target.format.bitsPerPixel();
        int max = (1 << bits) - 1;
        float luma = 0.2126f * color[0] + 0.7152f * color[1] + 0.0722f * color[2];
        int q = quantize(luma, target.srgb, max, 0f);
        byte fill = switch (bits) {
            case 1 -> q == 0 ? (byte) 0x00 : (byte) 0xFF;
            case 2 -> (byte) (q * 0x55);
            case 4 -> (byte) ((q << 4) | q);
            default -> throw new AssertionError("Unsupported sub-byte bits: " + bits);
        };
        int pixelCount = endX - startX;
        int byteCount = target.format.packedRowBytes(pixelCount);
        if (row.length < byteCount) row = new byte[byteCount];
        java.util.Arrays.fill(row, 0, byteCount, fill);
        int remBits = (pixelCount * bits) & 7;
        if (remBits != 0) {
            // Clear unused trailing bits in the final partial byte at the right frame edge.
            row[byteCount - 1] &= (byte) (0xFF << (8 - remBits));
        }
        long offset = target.offset + (long) startY * target.stride + ((long) startX * bits) / 8L;
        for (int j = startY; j < endY; j++, offset += target.stride) {
            MemorySegment.copy(row, 0, target.storage, JAVA_BYTE, offset, byteCount);
        }
    }

    /// Copies only the central output rectangle to the borrowed strided target.
    void write(TileOutput target, float[] data, int x0, int y0, int tileWidth, int x, int y, int w, int h) {
        if (!target.format.hasAlpha() && target.damage != null && target.damage.size() > 1) {
            for (var clip : target.damage.rects()) {
                int l = Math.max(x, clip.x()), a = Math.max(y, clip.y());
                int r = Math.min(x + w, clip.right()), b = Math.min(y + h, clip.bottom());
                if (l < r && a < b) writeRect(target, data, x0, y0, tileWidth, l, a, r - l, b - a);
            }
        } else {
            writeRect(target, data, x0, y0, tileWidth, x, y, w, h);
        }
    }

    /// Encodes one contiguous portion of the central output.
    private void writeRect(TileOutput target, float[] data, int x0, int y0, int tileWidth,
                           int x, int y, int w, int h) {
        if (target.format.isSubByte()) {
            if (target.rotation != SurfaceRotation.DEGREES_0) {
                writeRotatedSubByteRect(target, data, x0, y0, tileWidth, x, y, w, h);
            } else {
                writeSubByteRect(target, data, x0, y0, tileWidth, x, y, w, h);
            }
            return;
        }
        if (target.rotation != SurfaceRotation.DEGREES_0) {
            writeRotatedRect(target, data, x0, y0, tileWidth, x, y, w, h);
            return;
        }
        int bpp = target.format.bytesPerPixel();
        int end = Math.min(x + w, target.right);
        x = Math.max(x, target.left);
        if (end <= x) return;
        int startY = Math.max(y, target.top);
        int endY = Math.min(y + h, target.bottom);
        if (endY <= startY) return;
        if (bpp == 4 && !target.needsColorResolve && target.srgb
                && target.alpha == SceneAlphaMode.PREMULTIPLIED
                && end - x == 32 && endY - startY == 32
                && TileKernels.isSIMDActive()) {
            long outOff = target.offset + (long) startY * target.stride + (long) x * 4L;
            if (outOff <= Integer.MAX_VALUE && target.stride <= Integer.MAX_VALUE) {
                if (planarScratch.length < 4096) planarScratch = new float[4096];
                for (int ty = 0; ty < 32; ty++) {
                    int p = 4 * ((startY + ty - y0) * tileWidth + x - x0);
                    int dstIdx = ty << 5;
                    for (int tx = 0; tx < 32; tx++, p += 4, dstIdx++) {
                        planarScratch[dstIdx] = data[p];
                        planarScratch[dstIdx + 1024] = data[p + 1];
                        planarScratch[dstIdx + 2048] = data[p + 2];
                        planarScratch[dstIdx + 3072] = data[p + 3];
                    }
                }
                TileKernels.active().packLinearTileToSRGB8(
                        planarScratch, target.storage, (int) outOff, target.stride, target.red != 0);
                return;
            }
        }
        int bytes = (end - x) * bpp;
        if (row.length < bytes) row = new byte[bytes];
        for (int j = startY; j < endY; j++) {
            int p = 4 * ((j - y0) * tileWidth + x - x0);
            if (bpp == 8) encodeFloat16Row(target, data, p, bytes);
            else if (bpp == 4) encodeRow(target, data, p, bytes);
            else packedRow(target, data, p, x, j, bytes);
            MemorySegment.copy(row, 0, target.storage, JAVA_BYTE,
                    target.offset + (long) j * target.stride + (long) x * bpp, bytes);
        }
    }

    /// Transposes or flips a rendered tile inside L1-resident scratch storage before copying scanout rows.
    private void writeRotatedRect(TileOutput target, float[] data, int x0, int y0, int tileWidth,
                                  int x, int y, int w, int h) {
        int bpp = target.format.bytesPerPixel();
        int startX = Math.max(x, target.left);
        int endX = Math.min(x + w, target.right);
        int startY = Math.max(y, target.top);
        int endY = Math.min(y + h, target.bottom);
        if (endX <= startX || endY <= startY) return;
        int rw = endX - startX;
        int rh = endY - startY;
        int rowBytes = rw * bpp;
        if (row.length < rowBytes) row = new byte[rowBytes];
        int totalBytes = rowBytes * rh;
        if (rotatedTile.length < totalBytes) rotatedTile = new byte[totalBytes];
        var rot = target.rotation;
        int scanRowBytes;
        int scanRows;
        int scanX;
        int scanY;
        switch (rot) {
            case DEGREES_90 -> {
                scanRowBytes = rh * bpp;
                scanRows = rw;
                scanX = target.height - endY;
                scanY = startX;
                for (int j = startY; j < endY; j++) {
                    encodeOutputRow(target, data, x0, y0, tileWidth, startX, j, rowBytes, bpp);
                    int dstColByte = (endY - 1 - j) * bpp;
                    copyColumn(row, rotatedTile, rw, bpp, scanRowBytes, dstColByte, false);
                }
            }
            case DEGREES_180 -> {
                scanRowBytes = rowBytes;
                scanRows = rh;
                scanX = target.width - endX;
                scanY = target.height - endY;
                for (int j = startY; j < endY; j++) {
                    encodeOutputRow(target, data, x0, y0, tileWidth, startX, j, rowBytes, bpp);
                    int dstRowOffset = (endY - 1 - j) * scanRowBytes;
                    copyReversedRow(row, rotatedTile, rw, bpp, dstRowOffset);
                }
            }
            case DEGREES_270 -> {
                scanRowBytes = rh * bpp;
                scanRows = rw;
                scanX = startY;
                scanY = target.width - endX;
                for (int j = startY; j < endY; j++) {
                    encodeOutputRow(target, data, x0, y0, tileWidth, startX, j, rowBytes, bpp);
                    int dstColByte = (j - startY) * bpp;
                    copyColumn(row, rotatedTile, rw, bpp, scanRowBytes, dstColByte, true);
                }
            }
            default -> throw new AssertionError(rot);
        }
        long base = target.offset + (long) scanY * target.stride + (long) scanX * bpp;
        for (int r = 0; r < scanRows; r++) {
            MemorySegment.copy(rotatedTile, r * scanRowBytes, target.storage, JAVA_BYTE,
                    base + (long) r * target.stride, scanRowBytes);
        }
    }

    /// Writes unrotated MSB-first packed rows for {@code I1}, {@code I2}, or {@code I4}.
    private void writeSubByteRect(TileOutput target, float[] data, int x0, int y0, int tileWidth,
                                  int x, int y, int w, int h) {
        int end = Math.min(x + w, target.right);
        x = Math.max(x, target.left);
        if (end <= x) return;
        int startY = Math.max(y, target.top);
        int endY = Math.min(y + h, target.bottom);
        if (endY <= startY) return;
        int bits = target.format.bitsPerPixel();
        int pixelCount = end - x;
        int byteCount = target.format.packedRowBytes(pixelCount);
        if (row.length < byteCount) row = new byte[byteCount];
        long xByteOffset = ((long) x * bits) / 8L;
        for (int j = startY; j < endY; j++) {
            int p = 4 * ((j - y0) * tileWidth + x - x0);
            encodeSubByteRow(target, data, p, x, j, pixelCount);
            MemorySegment.copy(row, 0, target.storage, JAVA_BYTE,
                    target.offset + (long) j * target.stride + xByteOffset, byteCount);
        }
    }

    /// Quantizes and packs {@code pixelCount} pixels MSB-first into {@link #row} with zero allocations.
    private void encodeSubByteRow(TileOutput target, float[] data, int p, int x, int y, int pixelCount) {
        int bits = target.format.bitsPerPixel();
        boolean srgb = target.srgb;
        boolean dither = target.dither;
        int rowMask = (y & 3) << 2;
        if (bits == 1) {
            int b = 0;
            for (int k = 0; k < pixelCount; k += 8) {
                int packed = 0;
                int count = Math.min(8, pixelCount - k);
                for (int bit = 0; bit < count; bit++, p += 4, x++) {
                    float d = dither ? BAYER4[rowMask | (x & 3)] : 0f;
                    float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                    packed |= quantize(luma, srgb, 1, d) << (7 - bit);
                }
                row[b++] = (byte) packed;
            }
        } else if (bits == 2) {
            int b = 0;
            for (int k = 0; k < pixelCount; k += 4) {
                int packed = 0;
                int count = Math.min(4, pixelCount - k);
                for (int s = 0; s < count; s++, p += 4, x++) {
                    float d = dither ? BAYER4[rowMask | (x & 3)] : 0f;
                    float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                    packed |= quantize(luma, srgb, 3, d) << (6 - (s << 1));
                }
                row[b++] = (byte) packed;
            }
        } else {
            int b = 0;
            for (int k = 0; k < pixelCount; k += 2) {
                int packed = 0;
                int count = Math.min(2, pixelCount - k);
                for (int n = 0; n < count; n++, p += 4, x++) {
                    float d = dither ? BAYER4[rowMask | (x & 3)] : 0f;
                    float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                    packed |= quantize(luma, srgb, 15, d) << (4 - (n << 2));
                }
                row[b++] = (byte) packed;
            }
        }
    }

    /// Quantizes, rotates inside L1-resident scratch storage, and packs MSB-first sub-byte scanout rows.
    /// Partial leading/trailing bytes created by unaligned rotated frame dimensions are updated safely
    /// via masked read-modify-write so neighboring tile pixels remain intact.
    private void writeRotatedSubByteRect(TileOutput target, float[] data, int x0, int y0, int tileWidth,
                                         int x, int y, int w, int h) {
        int startX = Math.max(x, target.left);
        int endX = Math.min(x + w, target.right);
        int startY = Math.max(y, target.top);
        int endY = Math.min(y + h, target.bottom);
        if (endX <= startX || endY <= startY) return;
        int rw = endX - startX;
        int rh = endY - startY;
        int bits = target.format.bitsPerPixel();
        int ppb = target.format.requiredXAlignment();
        int max = (1 << bits) - 1;
        boolean srgb = target.srgb;
        boolean dither = target.dither;
        int totalPixels = rw * rh;
        if (rotatedTile.length < totalPixels) rotatedTile = new byte[totalPixels];
        var rot = target.rotation;
        int scanW;
        int scanH;
        int scanX;
        int scanY;
        switch (rot) {
            case DEGREES_90 -> {
                scanW = rh;
                scanH = rw;
                scanX = target.height - endY;
                scanY = startX;
                for (int j = startY; j < endY; j++) {
                    int p = 4 * ((j - y0) * tileWidth + startX - x0);
                    int rowMask = (j & 3) << 2;
                    int dstCol = endY - 1 - j;
                    for (int k = 0; k < rw; k++, p += 4) {
                        float d = dither ? BAYER4[rowMask | ((startX + k) & 3)] : 0f;
                        float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                        rotatedTile[k * scanW + dstCol] = (byte) quantize(luma, srgb, max, d);
                    }
                }
            }
            case DEGREES_180 -> {
                scanW = rw;
                scanH = rh;
                scanX = target.width - endX;
                scanY = target.height - endY;
                for (int j = startY; j < endY; j++) {
                    int p = 4 * ((j - y0) * tileWidth + startX - x0);
                    int rowMask = (j & 3) << 2;
                    int dstRow = (endY - 1 - j) * scanW;
                    for (int k = 0; k < rw; k++, p += 4) {
                        float d = dither ? BAYER4[rowMask | ((startX + k) & 3)] : 0f;
                        float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                        rotatedTile[dstRow + (rw - 1 - k)] = (byte) quantize(luma, srgb, max, d);
                    }
                }
            }
            case DEGREES_270 -> {
                scanW = rh;
                scanH = rw;
                scanX = startY;
                scanY = target.width - endX;
                for (int j = startY; j < endY; j++) {
                    int p = 4 * ((j - y0) * tileWidth + startX - x0);
                    int rowMask = (j & 3) << 2;
                    int dstCol = j - startY;
                    for (int k = 0; k < rw; k++, p += 4) {
                        float d = dither ? BAYER4[rowMask | ((startX + k) & 3)] : 0f;
                        float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                        rotatedTile[(rw - 1 - k) * scanW + dstCol] = (byte) quantize(luma, srgb, max, d);
                    }
                }
            }
            default -> throw new AssertionError(rot);
        }

        int leadOffset = scanX & (ppb - 1);
        int endXScan = scanX + scanW;
        int firstByte = scanX / ppb;
        int fullStart = leadOffset == 0 ? scanX : scanX + (ppb - leadOffset);
        int fullEnd = (endXScan / ppb) * ppb;
        int fullBytes = Math.max(0, (fullEnd - fullStart) / ppb);
        if (row.length < fullBytes) row = new byte[fullBytes];
        long base = target.offset + (long) scanY * target.stride;

        for (int r = 0; r < scanH; r++) {
            long rowOff = base + (long) r * target.stride;
            int srcBase = r * scanW;
            if (leadOffset != 0) {
                int count = Math.min(scanW, ppb - leadOffset);
                int mask = 0;
                int val = 0;
                for (int i = 0; i < count; i++) {
                    int shift = (ppb - 1 - (leadOffset + i)) * bits;
                    mask |= max << shift;
                    val |= (rotatedTile[srcBase + i] & max) << shift;
                }
                long addr = rowOff + firstByte;
                int prev = target.storage.get(JAVA_BYTE, addr) & 0xFF;
                target.storage.set(JAVA_BYTE, addr, (byte) ((prev & ~mask) | val));
            }
            if (fullBytes > 0) {
                int src = srcBase + (fullStart - scanX);
                for (int b = 0; b < fullBytes; b++) {
                    int packed = 0;
                    for (int i = 0; i < ppb; i++) {
                        packed |= (rotatedTile[src++] & max) << ((ppb - 1 - i) * bits);
                    }
                    row[b] = (byte) packed;
                }
                MemorySegment.copy(row, 0, target.storage, JAVA_BYTE, rowOff + (fullStart / ppb), fullBytes);
            }
            if (fullEnd < endXScan && fullEnd >= fullStart) {
                int count = endXScan - fullEnd;
                int mask = 0;
                int val = 0;
                int src = srcBase + (fullEnd - scanX);
                for (int i = 0; i < count; i++) {
                    int shift = (ppb - 1 - i) * bits;
                    mask |= max << shift;
                    val |= (rotatedTile[src + i] & max) << shift;
                }
                long addr = rowOff + (fullEnd / ppb);
                int prev = target.storage.get(JAVA_BYTE, addr) & 0xFF;
                target.storage.set(JAVA_BYTE, addr, (byte) ((prev & ~mask) | val));
            }
        }
    }

    /// Encodes one rendered scanline segment into {@link #row}.
    private void encodeOutputRow(TileOutput target, float[] data, int x0, int y0, int tileWidth,
                                 int x, int y, int bytes, int bpp) {
        int p = 4 * ((y - y0) * tileWidth + x - x0);
        if (bpp == 8) encodeFloat16Row(target, data, p, bytes);
        else if (bpp == 4) encodeRow(target, data, p, bytes);
        else packedRow(target, data, p, x, y, bytes);
    }

    /// Encodes additive excess separately from the associated contribution.
    private static byte encodePremul(float premul, float alpha) {
        if (alpha == 1 || alpha == 0) return (byte) Color.linearToSRGB8(premul);
        if (premul <= alpha) return (byte) Color.linearToPremultipliedSRGB8(premul / alpha, alpha);
        return (byte) Math.round(Math.min(1f, alpha + Color.linearToSRGB(premul - alpha)) * 255);
    }

    /// Quantizes a linear channel, saturating out-of-gamut output.
    private static byte linear(float v) {
        return (byte) Math.round(Math.clamp(v, 0f, 1f) * 255);
    }

    /// Encodes one opaque row without consulting the alpha plane.
    private void opaqueRow(float[] data, int p, int bytes, int red, boolean srgb) {
        int blue = 2 - red;
        for (int i = 0; i < bytes; i += 4, p += 4) {
            row[i] = srgb ? (byte) Color.linearToSRGB8(data[p + red]) : linear(data[p + red]);
            row[i + 1] = srgb ? (byte) Color.linearToSRGB8(data[p + 1]) : linear(data[p + 1]);
            row[i + 2] = srgb ? (byte) Color.linearToSRGB8(data[p + blue]) : linear(data[p + blue]);
            row[i + 3] = (byte) 255;
        }
    }

    /// Preserves premultiplication in the target transfer space.
    private void associatedRow(float[] data, int p, int bytes, int red, boolean srgb) {
        int blue = 2 - red;
        if (!srgb) {
            for (int i = 0; i < bytes; i += 4, p += 4) {
                row[i] = linear(data[p + red]);
                row[i + 1] = linear(data[p + 1]);
                row[i + 2] = linear(data[p + blue]);
                row[i + 3] = linear(data[p + 3]);
            }
            return;
        }
        for (int i = 0; i < bytes; i += 4, p += 4) {
            float alpha = Math.clamp(data[p + 3], 0f, 1f);
            row[i] = encodePremul(data[p + red], alpha);
            row[i + 1] = encodePremul(data[p + 1], alpha);
            row[i + 2] = encodePremul(data[p + blue], alpha);
            row[i + 3] = (byte) Math.round(alpha * 255);
        }
    }

    /// Removes linear premultiplication before converting to the output color space.
    private void straightRow(float[] data, int p, int bytes, int red, boolean srgb) {
        int blue = 2 - red;
        for (int i = 0; i < bytes; i += 4, p += 4) {
            float alpha = Math.clamp(data[p + 3], 0f, 1f);
            float k = alpha == 0 ? 0 : 1 / alpha;
            float r = data[p + red] * k, g = data[p + 1] * k, b = data[p + blue] * k;
            row[i] = srgb ? (byte) Color.linearToSRGB8(r) : linear(r);
            row[i + 1] = srgb ? (byte) Color.linearToSRGB8(g) : linear(g);
            row[i + 2] = srgb ? (byte) Color.linearToSRGB8(b) : linear(b);
            row[i + 3] = (byte) Math.round(alpha * 255);
        }
    }

    /// Encodes the requested number of 4-byte pixels in the target layout.
    private void encodeRow(TileOutput target, float[] data, int p, int bytes) {
        if (target.needsColorResolve) {
            managedRow8(target, data, p, bytes);
            return;
        }
        switch (target.alpha) {
            case OPAQUE -> opaqueRow(data, p, bytes, target.red, target.srgb);
            case PREMULTIPLIED -> associatedRow(data, p, bytes, target.red, target.srgb);
            case STRAIGHT -> straightRow(data, p, bytes, target.red, target.srgb);
        }
    }

    /// Encodes 4-byte rows through {@link ColorMapping} for wide-gamut, HDR, or bypass targets.
    private void managedRow8(TileOutput target, float[] data, int p, int bytes) {
        int red = target.red;
        boolean opaque = target.alpha == SceneAlphaMode.OPAQUE;
        boolean premul = target.alpha == SceneAlphaMode.PREMULTIPLIED;
        float headroom = target.targetHeadroom;
        float peak = target.contentPeak;
        float whiteNits = target.sdrWhiteNits;
        var mode = target.toneMapping;
        var policy = target.policy;
        var space = target.colorSpace;
        for (int i = 0; i < bytes; i += 4, p += 4) {
            float a = opaque ? 1f : Math.clamp(data[p + 3], 0f, 1f);
            float invA = (opaque || a == 1f) ? 1f : (a > 0f ? 1f / a : 0f);
            float r = data[p] * invA;
            float g = data[p + 1] * invA;
            float b = data[p + 2] * invA;
            ColorMapping.encodeExtendedLinearToTarget(r, g, b, space, headroom, peak, whiteNits,
                    mode, policy, rgbScratch, 0);
            float outR = rgbScratch[0], outG = rgbScratch[1], outB = rgbScratch[2];
            if (policy == ColorManagementPolicy.EXACT_BYPASS
                    && (space == ColorSpace.SRGB || space == ColorSpace.DISPLAY_P3)) {
                outR = Color.linearToSRGB(Math.clamp(outR, 0f, 1f));
                outG = Color.linearToSRGB(Math.clamp(outG, 0f, 1f));
                outB = Color.linearToSRGB(Math.clamp(outB, 0f, 1f));
            }
            if (premul && a < 1f) {
                outR *= a;
                outG *= a;
                outB *= a;
            }
            if (red == 0) {
                row[i] = linear(outR);
                row[i + 1] = linear(outG);
                row[i + 2] = linear(outB);
            } else {
                row[i] = linear(outB);
                row[i + 1] = linear(outG);
                row[i + 2] = linear(outR);
            }
            row[i + 3] = opaque ? (byte) 255 : (byte) Math.round(a * 255);
        }
    }

    /// Encodes IEEE 754 binary16 RGBA rows without clamping extended-range channels to [0, 1].
    private void encodeFloat16Row(TileOutput target, float[] data, int p, int bytes) {
        boolean opaque = target.alpha == SceneAlphaMode.OPAQUE;
        boolean premul = target.alpha == SceneAlphaMode.PREMULTIPLIED;
        float headroom = target.targetHeadroom;
        float peak = target.contentPeak;
        float whiteNits = target.sdrWhiteNits;
        var mode = target.toneMapping;
        var policy = target.policy;
        var space = target.colorSpace;
        for (int i = 0; i < bytes; i += 8, p += 4) {
            float a = opaque ? 1f : Math.clamp(data[p + 3], 0f, 1f);
            float invA = (opaque || a == 1f) ? 1f : (a > 0f ? 1f / a : 0f);
            float r = data[p] * invA;
            float g = data[p + 1] * invA;
            float b = data[p + 2] * invA;
            if (policy == ColorManagementPolicy.MANAGED || space != ColorSpace.EXTENDED_LINEAR_SRGB) {
                ColorMapping.encodeExtendedLinearToTarget(r, g, b, space, headroom, peak, whiteNits,
                        mode, policy, rgbScratch, 0);
                r = rgbScratch[0];
                g = rgbScratch[1];
                b = rgbScratch[2];
            }
            if (premul && a < 1f) {
                r *= a;
                g *= a;
                b *= a;
            }
            short hr = Float.floatToFloat16(r);
            short hg = Float.floatToFloat16(g);
            short hb = Float.floatToFloat16(b);
            short ha = Float.floatToFloat16(a);
            row[i] = (byte) hr;
            row[i + 1] = (byte) (hr >>> 8);
            row[i + 2] = (byte) hg;
            row[i + 3] = (byte) (hg >>> 8);
            row[i + 4] = (byte) hb;
            row[i + 5] = (byte) (hb >>> 8);
            row[i + 6] = (byte) ha;
            row[i + 7] = (byte) (ha >>> 8);
        }
    }

    /// Quantizes in the destination transfer space.
    private static int quantize(float linear, boolean srgb, int max, float dither) {
        float value = Math.clamp(linear, 0f, 1f);
        if (srgb) value = Color.linearToSRGB(value);
        return Math.clamp(Math.round(value * max + dither), 0, max);
    }

    /// Keeps dither phase anchored to the physical display across damage and tile boundaries.
    private void packedRow(TileOutput target, float[] data, int p, int x, int y, int bytes) {
        for (int i = 0; i < bytes; x++, p += 4) {
            float d = target.dither ? BAYER4[((y & 3) << 2) | (x & 3)] : 0;
            if (target.format == ScenePixelFormat.RGB565 || target.format == ScenePixelFormat.RGB565_SWAPPED) {
                int packed = quantize(data[p], target.srgb, 31, d) << 11
                        | quantize(data[p + 1], target.srgb, 63, d) << 5
                        | quantize(data[p + 2], target.srgb, 31, d);
                if (target.format == ScenePixelFormat.RGB565_SWAPPED) {
                    row[i++] = (byte) (packed >>> 8);
                    row[i++] = (byte) packed;
                } else {
                    row[i++] = (byte) packed;
                    row[i++] = (byte) (packed >>> 8);
                }
            } else {
                float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                row[i++] = (byte) quantize(luma, target.srgb, 255, d);
            }
        }
    }

    /// Scatters one encoded horizontal row into a transposed column of the L1 tile buffer.
    private static void copyColumn(byte[] src, byte[] dst, int pixels, int bpp,
                                   int dstStride, int dstColByte, boolean reverseRows) {
        if (bpp == 4) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 2;
                int d = (reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte;
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
                dst[d + 2] = src[s + 2];
                dst[d + 3] = src[s + 3];
            }
        } else if (bpp == 2) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 1;
                int d = (reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte;
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
            }
        } else if (bpp == 1) {
            for (int k = 0; k < pixels; k++) {
                dst[(reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte] = src[k];
            }
        } else {
            for (int k = 0; k < pixels; k++) {
                System.arraycopy(src, k * bpp, dst, (reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte, bpp);
            }
        }
    }

    /// Reverses one encoded row horizontally into the rotated L1 tile buffer.
    private static void copyReversedRow(byte[] src, byte[] dst, int pixels, int bpp, int dstRowOffset) {
        if (bpp == 4) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 2;
                int d = dstRowOffset + ((pixels - 1 - k) << 2);
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
                dst[d + 2] = src[s + 2];
                dst[d + 3] = src[s + 3];
            }
        } else if (bpp == 2) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 1;
                int d = dstRowOffset + ((pixels - 1 - k) << 1);
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
            }
        } else if (bpp == 1) {
            for (int k = 0; k < pixels; k++) {
                dst[dstRowOffset + (pixels - 1 - k)] = src[k];
            }
        } else {
            for (int k = 0; k < pixels; k++) {
                System.arraycopy(src, k * bpp, dst, dstRowOffset + (pixels - 1 - k) * bpp, bpp);
            }
        }
    }
}
