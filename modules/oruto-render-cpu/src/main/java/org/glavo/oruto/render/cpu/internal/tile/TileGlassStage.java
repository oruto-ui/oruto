package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.render.cpu.internal.sdf.SDF;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.render.cpu.internal.tile.CommandTable.ROUNDED;

/// Optical glass backdrop snapshot, separable tent blur, convex lens refraction,
/// chromatic dispersion, and dual-lobe specular highlights.
@NotNullByDefault
final class TileGlassStage {
    /// Bilinear footprint shared by the channels sampled at the current lens coordinate.
    @NotNullByDefault
    private static final class Footprint {
        /// Upper left channel and clamped neighbor offsets.
        private int p, dx, dy;
        /// Horizontal and vertical fractions.
        private float fx, fy;

        /// Clamps a sample once for every participating channel.
        void at(float x, float y, int width, int height) {
            x = Math.clamp(x, 0f, width - 1f);
            y = Math.clamp(y, 0f, height - 1f);
            p = ((int) y * width + (int) x) * 4;
            dx = (int) x == width - 1 ? 0 : 4;
            dy = (int) y == height - 1 ? 0 : width * 4;
            fx = x - (int) x;
            fy = y - (int) y;
        }

        /// Filters one premultiplied channel.
        float channel(float[] data, int channel) {
            int q = p + channel;
            return (data[q] * (1 - fx) + data[q + dx] * fx) * (1 - fy)
                    + (data[q + dy] * (1 - fx) + data[q + dy + dx] * fx) * fy;
        }
    }

    /// Scratch footprint for lens dispersion sampling.
    private final Footprint tap = new Footprint();
    /// Secondary blur ping-pong buffer.
    private float[] scratch2 = new float[0];
    /// Reusable per-worker scratch pyramid storage for large-radius downsampled glass blur.
    private final Blender.BlurWorkspace blurWorkspace = new Blender.BlurWorkspace();
    /// Exclusive end and four horizontal tap offsets per contiguous range.
    private int[] glassRuns = new int[0];
    /// Fractional parts of the two horizontal offsets.
    private float[] glassWeights = new float[0];
    /// Determinant of the inverse affine transform for the current lens.
    private double lensDet;
    /// Normalization distance for the radial bend.
    private float lensExtent;
    /// Refraction, dispersion, and bevel reach in device pixels.
    private float lensBend, lensDispersion, lensBevel;
    /// Interior strips in which the normal stencil cannot intersect a rounded corner.
    private double lensLeft, lensRight, lensTop, lensBottom;
    /// Whether an axis-aligned unit normal is safe under the inverse transform.
    private boolean axisNormals;

    /// Partitions the row where clamping or float rounding changes the sampling weights.
    private int glassRanges(int width, float r) {
        if (glassRuns.length < width * 5) {
            glassRuns = new int[width * 5];
            glassWeights = new float[width * 2];
        }
        int count = 0;
        for (int x = 0; x < width; x++) {
            float xm = Math.clamp(x - r, 0f, width - 1f);
            float xp = Math.clamp(x + r, 0f, width - 1f);
            float fxm = xm - (int) xm, fxp = xp - (int) xp;
            int lo = ((int) xm - x) * 4, hi = ((int) xp - x) * 4;
            int lo1 = (int) xm == width - 1 ? lo : lo + 4;
            int hi1 = (int) xp == width - 1 ? hi : hi + 4;
            int last = count * 5 - 5;
            if (count == 0 || glassRuns[last + 1] != lo || glassRuns[last + 2] != lo1
                    || glassRuns[last + 3] != hi || glassRuns[last + 4] != hi1
                    || glassWeights[count * 2 - 2] != fxm || glassWeights[count * 2 - 1] != fxp) {
                last += 5;
                glassRuns[last + 1] = lo;
                glassRuns[last + 2] = lo1;
                glassRuns[last + 3] = hi;
                glassRuns[last + 4] = hi1;
                glassWeights[count * 2] = fxm;
                glassWeights[count * 2 + 1] = fxp;
                count++;
            }
            glassRuns[last] = (x + 1) * 4;
        }
        return count;
    }

    /// Multi-pass separable [1, 2, 1] / 4 snapshot for small radii, or global phase-aligned
    /// multi-level downsampled Gaussian blur for radii above 8 device pixels.
    private float[] snapshot(TileCompositor owner, float[] dst, int x0, int y0,
                             int width, int height, int imgWidth, int imgHeight, int channels, float radius) {
        float[] scratch = owner.ensureScratch(channels);
        float[] source = dst;
        if (radius <= 0.05f) {
            System.arraycopy(source, 0, scratch, 0, channels);
            return scratch;
        }
        if (radius > Blender.FULL_RES_BLUR_MAX_RADIUS) {
            Blender.blurDownsampled(blurWorkspace, dst, scratch, x0, y0, width, height, imgWidth, imgHeight, radius, true);
            return scratch;
        }
        if (scratch2.length < channels) scratch2 = new float[channels];
        int stride = width * 4;
        for (float weight : OpticalGlassSpec.glassBlurSchedule(radius)) {
            float r = radius * weight;
            int count = glassRanges(width, r);
            for (int row = 0; row < channels; row += stride) {
                int p = row;
                for (int j = 0; j < count; j++) {
                    int k = j * 5, end = row + glassRuns[k];
                    int lm = glassRuns[k + 1], lm1 = glassRuns[k + 2];
                    int lp = glassRuns[k + 3], lp1 = glassRuns[k + 4];
                    float fm = glassWeights[2 * j], fp = glassWeights[2 * j + 1];
                    for (; p < end; p++) {
                        float left = source[p + lm] * (1f - fm) + source[p + lm1] * fm;
                        float right = source[p + lp] * (1f - fp) + source[p + lp1] * fp;
                        scratch2[p] = (source[p] * 2f + left + right) * 0.25f;
                    }
                }
            }
            for (int y = 0; y < height; y++) {
                float ym = Math.clamp(y - r, 0f, height - 1f);
                float yp = Math.clamp(y + r, 0f, height - 1f);
                float fym = ym - (int) ym, fyp = yp - (int) yp;
                int pm0 = (int) ym * stride, pm1 = Math.min((int) ym + 1, height - 1) * stride;
                int pp0 = (int) yp * stride, pp1 = Math.min((int) yp + 1, height - 1) * stride;
                int row = y * stride;
                for (int k = 0; k < stride; k++) {
                    float up = scratch2[pm0 + k] * (1f - fym) + scratch2[pm1 + k] * fym;
                    float down = scratch2[pp0 + k] * (1f - fyp) + scratch2[pp1 + k] * fyp;
                    scratch[row + k] = (scratch2[row + k] * 2f + up + down) * 0.25f;
                }
            }
            source = scratch;
        }
        return scratch;
    }

    /// Evaluates coverage and the central lens distance together over the clipped glass.
    void render(TileCompositor owner, Commands t, float[] dst, float[] coverage,
                int x0, int y0, int width, int height, int channels,
                int i, int l, int a, int r, int b, float @Nullable [] mask) {
        boolean vector = t.first[i] >= 0;
        if (vector) t.strips.copy(t.first[i], t.last[i], x0, y0, width, height, coverage);
        lensDet = t.xx(i) * t.yy(i) - t.xy(i) * t.yx(i);
        lensExtent = Math.max(Math.max(t.w[i], t.h[i]) * 0.5f * t.scale[i], 1f);
        double half = 0.5 / t.scale[i];
        lensLeft = Math.max(t.tl[i], t.bl[i]) + half;
        lensRight = (double) t.w[i] - Math.max(t.tr[i], t.br[i]) - half;
        lensTop = Math.max(t.tl[i], t.tr[i]) + half;
        lensBottom = (double) t.h[i] - Math.max(t.bl[i], t.br[i]) - half;
        axisNormals = !vector && Math.abs(t.xx(i)) >= 1e-4 && Math.abs(t.yy(i)) >= 1e-4;
        int offset = t.payload[i];
        lensBend = t.effects[offset];
        lensDispersion = t.effects[offset + 1];
        lensBevel = Math.max(1f, t.effects[offset + 3]);
        float[] scratch = snapshot(owner, dst, x0, y0, width, height, t.width, t.height, channels, t.effects[offset + 2]);
        for (int y = a; y < b; y++) {
            int p = (y - y0) * width + l - x0;
            double px = t.xy(i) * (y + 0.5) + t.tx[i], py = t.yy(i) * (y + 0.5) + t.ty[i];
            for (int x = l; x < r; x++, p++) {
                float cov = mask == null ? 1 : mask[p];
                if (vector) cov *= coverage[p];
                if (cov == 0) continue;
                double u = t.xx(i) * (x + 0.5) + px - t.x[i], v = t.yx(i) * (x + 0.5) + py - t.y[i];
                double d = SDF.distance(u, v, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i]);
                if (!vector) {
                    cov *= t.has(i, ROUNDED)
                            ? SDF.coverage(u, v, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i],
                                    Math.abs(t.xx(i)), Math.abs(t.yy(i)), d)
                            : TileSDFRasterizer.box(t, i, u, v);
                }
                if (cov > 0) lens(t, dst, scratch, width, height, i, p, x - x0, y - y0, u, v, cov, (float) d * t.scale[i]);
            }
        }
    }

    /// Signed distance in physical pixels.
    private static float distance(Commands t, int i, double x, double y) {
        return (float) SDF.distance(x, y, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i]) * t.scale[i];
    }

    /// Evaluates 3D convex squircle bevel refraction, continuous dispersion, vibrancy, and dual-lobe specular.
    private void lens(Commands t, float[] dst, float[] scratch, int width, int height,
                      int i, int p, int x, int y, double u, double v, float coverage, float d) {
        float bevelT = SDF.cover(1f + d / lensBevel);
        float nx = 0, ny = 0, invLen = 1, refract = 0;
        if (bevelT > 0 || d > -2.1f) {
            double h = 0.5 / t.scale[i];
            boolean straight = axisNormals && ((u >= lensLeft && u <= lensRight)
                    || (v >= lensTop && v <= lensBottom));
            double sx = Math.max(-u, u - t.w[i]), sy = Math.max(-v, v - t.h[i]);
            if (straight && sx > sy + h && Math.abs(2 * u - t.w[i]) > h) {
                nx = (2 * u > t.w[i]) == (t.xx(i) > 0) ? 1 : -1;
            } else if (straight && sy > sx + h && Math.abs(2 * v - t.h[i]) > h) {
                ny = (2 * v > t.h[i]) == (t.yy(i) > 0) ? 1 : -1;
            } else {
                float gx = distance(t, i, u + h, v) - distance(t, i, u - h, v);
                float gy = distance(t, i, u, v + h) - distance(t, i, u, v - h);
                nx = (float) (gx * t.xx(i) + gy * t.yx(i));
                ny = (float) (gx * t.xy(i) + gy * t.yy(i));
                float len = Math.max(1e-5f, (float) Math.sqrt(nx * nx + ny * ny));
                nx /= len;
                ny /= len;
            }
            float t2 = bevelT * bevelT;
            float t4 = t2 * t2;
            float slope = t2 / (float) Math.sqrt(Math.max(0.10f, 1f - 0.90f * t4));
            float sg = 0.68f * slope;
            invLen = 1f / (float) Math.sqrt(1f + sg * sg);
            float sinT = sg * invLen * 0.6578947f;
            float cosT = (float) Math.sqrt(Math.max(1e-4f, 1f - sinT * sinT));
            refract = SDF.cover((sinT / cosT) * 1.346f);
        }
        double det = lensDet;
        double du = u - t.w[i] * 0.5, dv = v - t.h[i] * 0.5;
        float rx = det == 0 ? 0f : (float) ((du * t.yy(i) - dv * t.xy(i)) / det);
        float ry = det == 0 ? 0f : (float) ((dv * t.xx(i) - du * t.yx(i)) / det);
        float cDenom = Math.max((float) Math.sqrt((double) rx * rx + (double) ry * ry), lensExtent);
        float cVecX = rx / cDenom, cVecY = ry / cDenom;
        float bendX = (-nx * refract - cVecX * 0.14f * (1f - refract)) * lensBend;
        float bendY = (-ny * refract - cVecY * 0.14f * (1f - refract)) * lensBend;
        float bx = x + bendX;
        float by = y + bendY;
        tap.at(bx, by, width, height);
        float sr = tap.channel(scratch, 0), sgC = tap.channel(scratch, 1);
        float sb = tap.channel(scratch, 2), sa = tap.channel(scratch, 3);
        if (lensDispersion > 0f && refract == 0) {
            sr = 0.55f * sr + 0.35f * sr + 0.10f * sr;
            sgC = 0.25f * sgC + 0.50f * sgC + 0.25f * sgC;
            sb = 0.10f * sb + 0.35f * sb + 0.55f * sb;
            sa = 0.25f * sa + 0.50f * sa + 0.25f * sa;
        } else if (lensDispersion > 0f) {
            float dispScale = refract * (0.45f + 0.55f * refract);
            float dispX = -nx * (dispScale * lensDispersion), dispY = -ny * (dispScale * lensDispersion);
            float hDispX = dispX * 0.5f, hDispY = dispY * 0.5f;
            tap.at(bx + hDispX, by + hDispY, width, height);
            float pr = tap.channel(scratch, 0), pg = tap.channel(scratch, 1), pa = tap.channel(scratch, 3);
            tap.at(bx - hDispX, by - hDispY, width, height);
            float mg = tap.channel(scratch, 1), mb = tap.channel(scratch, 2), ma = tap.channel(scratch, 3);
            tap.at(bx + dispX, by + dispY, width, height);
            sr = 0.55f * tap.channel(scratch, 0) + 0.35f * pr + 0.10f * sr;
            tap.at(bx - dispX, by - dispY, width, height);
            sgC = 0.25f * pg + 0.50f * sgC + 0.25f * mg;
            sb = 0.10f * sb + 0.35f * mb + 0.55f * tap.channel(scratch, 2);
            sa = 0.25f * pa + 0.50f * sa + 0.25f * ma;
        }
        float lum = sr * 0.2126f + sgC * 0.7152f + sb * 0.0722f;
        float sat = 1.18f + 0.14f * refract;
        float vr = Math.clamp(lum + (sr - lum) * sat, 0f, sa);
        float vg = Math.clamp(lum + (sgC - lum) * sat, 0f, sa);
        float vb = Math.clamp(lum + (sb - lum) * sat, 0f, sa);
        float fresnelBase = 1f - invLen;
        float fresnel = fresnelBase * fresnelBase;
        float fresnel2 = fresnel * fresnel;
        float align = nx * -0.6f + ny * -0.8f;
        float rimStrength = t.opacity[i];
        float rimDepth = fresnel * (0.24f + 0.28f * SDF.cover(-align)) * rimStrength;
        float bodyScale = 1f - rimDepth;
        float[] tint = t.paint[i].samples;
        float invTintA = 1f - tint[3];
        float tintedR = tint[0] + vr * bodyScale * invTintA;
        float tintedG = tint[1] + vg * bodyScale * invTintA;
        float tintedB = tint[2] + vb * bodyScale * invTintA;
        float tintedA = tint[3] + sa * invTintA;
        float top = SDF.cover(align);
        float top2 = top * top;
        float top3 = top2 * top;
        float bot = SDF.cover(-align);
        float bot2 = bot * bot;
        float bot3 = bot2 * bot;
        float edgeBand = SDF.cover(1f - Math.abs(d + 0.85f) / 1.25f);
        float edgeCurve = edgeBand * edgeBand * (3f - 2f * edgeBand);
        float rimSpec = edgeCurve * (0.025f + 0.975f * top3 + 0.65f * bot3);
        float bevelSheen = fresnel2 * (0.18f + 0.95f * top2 + 0.45f * bot2);
        float topSlope = SDF.cover(0.42f - (float) (v * t.scale[i]) / Math.max(t.h[i] * t.scale[i], 1f));
        float domeGloss = topSlope * topSlope * 0.045f * (1f - fresnel);
        float spec = (rimSpec * 0.85f + bevelSheen * 0.42f + domeGloss) * rimStrength;
        float litR = Math.clamp(tintedR + spec * (1f - tintedR * 0.48f), 0f, 1f);
        float litG = Math.clamp(tintedG + spec * (1f - tintedG * 0.48f), 0f, 1f);
        float litB = Math.clamp(tintedB + spec * (1f - tintedB * 0.48f), 0f, 1f);
        float outA = SDF.cover(tintedA + spec * 0.35f * (1f - tintedA));
        int o = p * 4;
        float inv = 1f - coverage;
        dst[o] = dst[o] * inv + litR * coverage;
        dst[o + 1] = dst[o + 1] * inv + litG * coverage;
        dst[o + 2] = dst[o + 2] * inv + litB * coverage;
        dst[o + 3] = dst[o + 3] * inv + outA * coverage;
    }
}
