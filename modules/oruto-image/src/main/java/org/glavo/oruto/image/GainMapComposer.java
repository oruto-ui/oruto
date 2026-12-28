package org.glavo.oruto.image;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.jetbrains.annotations.NotNullByDefault;

/// Composes an SDR (or HDR) base image and an ISO 21496-1 / UltraHDR gain map into extended linear RGBA16F.
@NotNullByDefault
public final class GainMapComposer {
    /// Native little-endian unaligned binary16 storage layout.
    private static final ValueLayout.OfShort HALF_LE = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Natural logarithm of 2 for log2 headroom interpolation.
    private static final double LN2 = Math.log(2.0);

    /// Utility class.
    private GainMapComposer() {}

    /// Reconstructs an {@code EXTENDED_LINEAR_SRGB} {@code RGBA16_FLOAT} buffer at {@code targetHeadroom}.
    public static PixelBuffer compose(PixelBuffer base, PixelBuffer gainMap, HdrGainMapMetadata metadata,
                                      float targetHeadroom, PixelBufferAllocator allocator) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(gainMap, "gainMap");
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(allocator, "allocator");
        if (base.isClosed() || gainMap.isClosed()) {
            throw new IllegalStateException("Input PixelBuffer is closed");
        }
        if (!Float.isFinite(targetHeadroom) || targetHeadroom < 1.0f) {
            throw new IllegalArgumentException("targetHeadroom must be finite and >= 1.0");
        }

        int width = base.width();
        int height = base.height();
        int gmWidth = gainMap.width();
        int gmHeight = gainMap.height();
        double logHeadroom = Math.log(targetHeadroom) / LN2;
        double capSpan = metadata.hdrCapacityMax() - metadata.hdrCapacityMin();
        double rawWeight = capSpan <= 0.0
                ? (logHeadroom >= metadata.hdrCapacityMax() ? 1.0 : 0.0)
                : Math.clamp((logHeadroom - metadata.hdrCapacityMin()) / capSpan, 0.0, 1.0);
        double weight = metadata.baseIsHdr() ? rawWeight - 1.0 : rawWeight;

        PixelBuffer out = allocator.allocate(width, height, PixelFormat.RGBA16_FLOAT,
                base.alphaMode(), ColorSpace.EXTENDED_LINEAR_SRGB);
        try {
            MemorySegment baseSeg = base.segment();
            MemorySegment gmSeg = gainMap.segment();
            MemorySegment outSeg = out.segment();
            float[] basePx = new float[4];
            float[] gmPx = new float[4];
            float[] gm00 = new float[4];
            float[] gm10 = new float[4];
            float[] gm01 = new float[4];
            float[] gm11 = new float[4];
            boolean exactSize = gmWidth == width && gmHeight == height;
            double invGamma = 1.0 / metadata.gamma();
            double logBoostRange = metadata.maxContentBoost() - metadata.minContentBoost();
            double offsetSdr = metadata.offsetSdr();
            double offsetHdr = metadata.offsetHdr();
            AlphaMode alphaMode = base.alphaMode();
            boolean bypassGain = weight == 0.0;

            for (int y = 0; y < height; y++) {
                long baseRow = base.rowOffset(y);
                long outRow = out.rowOffset(y);
                double gy = exactSize ? y : ((y + 0.5) * gmHeight / height) - 0.5;
                int y0 = Math.clamp((int) Math.floor(gy), 0, gmHeight - 1);
                int y1 = Math.min(y0 + 1, gmHeight - 1);
                float fy = (float) Math.clamp(gy - y0, 0.0, 1.0);

                for (int x = 0; x < width; x++) {
                    readLinearPixel(baseSeg, baseRow, x, base.pixelFormat(), base.alphaMode(), base.colorSpace(), basePx);
                    float a = alphaMode == AlphaMode.OPAQUE ? 1.0f : Math.clamp(basePx[3], 0f, 1f);
                    float r = basePx[0];
                    float g = basePx[1];
                    float b = basePx[2];

                    if (!bypassGain) {
                        if (exactSize) {
                            readGainSample(gmSeg, gainMap.rowOffset(y), x, gainMap.pixelFormat(), gmPx);
                        } else {
                            double gx = ((x + 0.5) * gmWidth / width) - 0.5;
                            int x0 = Math.clamp((int) Math.floor(gx), 0, gmWidth - 1);
                            int x1 = Math.min(x0 + 1, gmWidth - 1);
                            float fx = (float) Math.clamp(gx - x0, 0.0, 1.0);
                            long gmRow0 = gainMap.rowOffset(y0);
                            long gmRow1 = gainMap.rowOffset(y1);
                            readGainSample(gmSeg, gmRow0, x0, gainMap.pixelFormat(), gm00);
                            readGainSample(gmSeg, gmRow0, x1, gainMap.pixelFormat(), gm10);
                            readGainSample(gmSeg, gmRow1, x0, gainMap.pixelFormat(), gm01);
                            readGainSample(gmSeg, gmRow1, x1, gainMap.pixelFormat(), gm11);
                            for (int c = 0; c < 3; c++) {
                                float top = gm00[c] + (gm10[c] - gm00[c]) * fx;
                                float bot = gm01[c] + (gm11[c] - gm01[c]) * fx;
                                gmPx[c] = top + (bot - top) * fy;
                            }
                        }
                        r = applyGain(r, gmPx[0], metadata.minContentBoost(), logBoostRange, invGamma,
                                offsetSdr, offsetHdr, weight);
                        g = applyGain(g, gmPx[1], metadata.minContentBoost(), logBoostRange, invGamma,
                                offsetSdr, offsetHdr, weight);
                        b = applyGain(b, gmPx[2], metadata.minContentBoost(), logBoostRange, invGamma,
                                offsetSdr, offsetHdr, weight);
                    }

                    if (alphaMode == AlphaMode.PREMULTIPLIED) {
                        r *= a;
                        g *= a;
                        b *= a;
                    }
                    long dstOff = outRow + x * 8L;
                    outSeg.set(HALF_LE, dstOff, Float.floatToFloat16(r));
                    outSeg.set(HALF_LE, dstOff + 2, Float.floatToFloat16(g));
                    outSeg.set(HALF_LE, dstOff + 4, Float.floatToFloat16(b));
                    outSeg.set(HALF_LE, dstOff + 6, Float.floatToFloat16(a));
                }
            }
            return out;
        } catch (RuntimeException | Error failure) {
            out.close();
            throw failure;
        }
    }

    /// Reconstructs a single channel in extended linear light using the ISO 21496-1 log-domain formula.
    private static float applyGain(float baseLinear, float sample, float minBoost, double logBoostRange,
                                   double invGamma, double offsetSdr, double offsetHdr, double weight) {
        double recovery = sample <= 0f ? 0.0 : (sample >= 1f ? 1.0 : Math.pow(sample, invGamma));
        double logBoost = minBoost + logBoostRange * recovery;
        double scale = Math.pow(2.0, logBoost * weight);
        double value = (baseLinear + offsetSdr) * scale - offsetHdr;
        return Float.isFinite((float) value) ? (float) value : 0f;
    }

    /// Reads an unpremultiplied extended-linear sRGB pixel from any supported {@link PixelFormat}.
    private static void readLinearPixel(MemorySegment seg, long rowOffset, int x,
                                        PixelFormat format, AlphaMode alphaMode, ColorSpace space,
                                        float[] out) {
        float c0 = 0f, c1 = 0f, c2 = 0f, a = 1f;
        switch (format) {
            case R8_UNORM -> {
                float v = (seg.get(ValueLayout.JAVA_BYTE, rowOffset + x) & 0xff) / 255f;
                c0 = v;
                c1 = v;
                c2 = v;
                a = 1f;
            }
            case RGBA8_UNORM, BGRA8_UNORM -> {
                long off = rowOffset + x * 4L;
                int b0 = seg.get(ValueLayout.JAVA_BYTE, off) & 0xff;
                int b1 = seg.get(ValueLayout.JAVA_BYTE, off + 1) & 0xff;
                int b2 = seg.get(ValueLayout.JAVA_BYTE, off + 2) & 0xff;
                int b3 = seg.get(ValueLayout.JAVA_BYTE, off + 3) & 0xff;
                boolean bgra = format == PixelFormat.BGRA8_UNORM;
                c0 = (bgra ? b2 : b0) / 255f;
                c1 = b1 / 255f;
                c2 = (bgra ? b0 : b2) / 255f;
                a = alphaMode == AlphaMode.OPAQUE ? 1f : b3 / 255f;
            }
            case RGBA16_UNORM -> {
                long off = rowOffset + x * 8L;
                c0 = (seg.get(HALF_LE, off) & 0xffff) / 65535f;
                c1 = (seg.get(HALF_LE, off + 2) & 0xffff) / 65535f;
                c2 = (seg.get(HALF_LE, off + 4) & 0xffff) / 65535f;
                a = alphaMode == AlphaMode.OPAQUE ? 1f : (seg.get(HALF_LE, off + 6) & 0xffff) / 65535f;
            }
            case RGBA16_FLOAT -> {
                long off = rowOffset + x * 8L;
                c0 = Float.float16ToFloat(seg.get(HALF_LE, off));
                c1 = Float.float16ToFloat(seg.get(HALF_LE, off + 2));
                c2 = Float.float16ToFloat(seg.get(HALF_LE, off + 4));
                a = alphaMode == AlphaMode.OPAQUE ? 1f : Float.float16ToFloat(seg.get(HALF_LE, off + 6));
            }
        }
        if (alphaMode == AlphaMode.PREMULTIPLIED) {
            if (a > 0f) {
                c0 /= a;
                c1 /= a;
                c2 /= a;
            } else {
                c0 = c1 = c2 = 0f;
            }
        }
        Color linear = Color.of(space, finiteOrZero(c0), finiteOrZero(c1), finiteOrZero(c2),
                Math.clamp(finiteOrZero(a), 0f, 1f)).toExtendedLinearSrgb();
        out[0] = linear.c0();
        out[1] = linear.c1();
        out[2] = linear.c2();
        out[3] = linear.alpha();
    }

    /// Reads normalized [0, 1] gain-map channels, replicating single-channel maps across RGB.
    private static void readGainSample(MemorySegment seg, long rowOffset, int x, PixelFormat format, float[] out) {
        switch (format) {
            case R8_UNORM -> {
                float v = (seg.get(ValueLayout.JAVA_BYTE, rowOffset + x) & 0xff) / 255f;
                out[0] = v;
                out[1] = v;
                out[2] = v;
            }
            case RGBA8_UNORM, BGRA8_UNORM -> {
                long off = rowOffset + x * 4L;
                int b0 = seg.get(ValueLayout.JAVA_BYTE, off) & 0xff;
                int b1 = seg.get(ValueLayout.JAVA_BYTE, off + 1) & 0xff;
                int b2 = seg.get(ValueLayout.JAVA_BYTE, off + 2) & 0xff;
                boolean bgra = format == PixelFormat.BGRA8_UNORM;
                out[0] = (bgra ? b2 : b0) / 255f;
                out[1] = b1 / 255f;
                out[2] = (bgra ? b0 : b2) / 255f;
            }
            case RGBA16_UNORM -> {
                long off = rowOffset + x * 8L;
                out[0] = (seg.get(HALF_LE, off) & 0xffff) / 65535f;
                out[1] = (seg.get(HALF_LE, off + 2) & 0xffff) / 65535f;
                out[2] = (seg.get(HALF_LE, off + 4) & 0xffff) / 65535f;
            }
            case RGBA16_FLOAT -> {
                long off = rowOffset + x * 8L;
                out[0] = Math.clamp(finiteOrZero(Float.float16ToFloat(seg.get(HALF_LE, off))), 0f, 1f);
                out[1] = Math.clamp(finiteOrZero(Float.float16ToFloat(seg.get(HALF_LE, off + 2))), 0f, 1f);
                out[2] = Math.clamp(finiteOrZero(Float.float16ToFloat(seg.get(HALF_LE, off + 4))), 0f, 1f);
            }
        }
    }

    /// Replaces non-finite values with zero.
    private static float finiteOrZero(float v) {
        return Float.isFinite(v) ? v : 0f;
    }
}
