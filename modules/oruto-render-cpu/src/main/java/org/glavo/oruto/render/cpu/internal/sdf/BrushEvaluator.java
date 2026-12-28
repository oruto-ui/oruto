package org.glavo.oruto.render.cpu.internal.sdf;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.SolidBrush;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.UnmodifiableView;

/// Prepared paint with a reusable premultiplied linear color ramp.
@NotNullByDefault
public final class BrushEvaluator {
    /// Last immutable paint associated with this slot.
    private @Nullable Object key;
    /// Dedicated storage prevents a solid draw from overwriting a shared gradient.
    private final float[] solid = new float[4];
    /// Linear premultiplied RGBA for this frame.
    public float @UnmodifiableView [] samples = solid;
    /// Gradient origin and projection.
    private double x, y, dx, dy;
    /// True when every sample in the current ramp has unit alpha.
    private boolean opaque;
    /// Radial distance replaces linear projection.
    private boolean radial;
    /// Outside-interval behavior or null for a constant.
    private @Nullable GradientSpread spread;

    /// Prepares either a brush or a constant shadow/background color.
    public void prepare(Object paint, GradientCache gradients) {
        if (paint == key && samples == solid) return;
        key = null;
        spread = null;
        samples = solid;
        if (paint instanceof Color color) {
            storeLinear(solid, 0, color);
        } else if (paint instanceof SolidBrush brush) {
            storeLinear(solid, 0, brush.color());
        } else if (paint instanceof LinearGradient linear) {
            opaque = allOpaque(linear.stops());
            radial = false;
            x = linear.start().x();
            y = linear.start().y();
            dx = linear.end().x() - x;
            dy = linear.end().y() - y;
            double norm = dx*dx + dy*dy;
            if (norm > 0) {
                dx /= norm;
                dy /= norm;
            }
            spread = linear.spread();
            samples = gradients.samples(linear.stops(), linear.interpolation());
        } else {
            var gradient = (RadialGradient) paint;
            opaque = allOpaque(gradient.stops());
            radial = true;
            x = gradient.center().x();
            y = gradient.center().y();
            // Negative reciprocal flags zero-radius radial gradients so they evaluate to t = 1.
            dx = gradient.radius() == 0 ? -1 : 1.0 / gradient.radius();
            spread = gradient.spread();
            samples = gradients.samples(gradient.stops(), gradient.interpolation());
        }
        if (samples == solid) opaque = solid[3] == 1;
        key = paint;
    }

    /// Whether the brush replaces an unmasked destination at full coverage.
    public boolean opaque() {
        return opaque;
    }

    /// Whether this span is a candidate for incremental projection.
    public boolean canStep(int width) {
        return spread != null && !radial && width >= 8 && width <= 256;
    }

    /// Whether every column samples the same color along a local row.
    public boolean constantAcrossRow() {
        return spread == null || (!radial && dx == 0);
    }

    /// Whether consecutive local rows sample identical ramps.
    public boolean identicalRows() {
        return spread == null || (!radial && dy == 0);
    }

    /// Unit alpha at both ends of every interval guarantees an opaque ramp.
    private static boolean allOpaque(@Unmodifiable List<ColorStop> stops) {
        for (int i = 0; i < stops.size(); i++) if (stops.get(i).color().alpha() != 1) return false;
        return true;
    }

    /// Stores a color in extended linear sRGB premultiplied form without allocating.
    static void storeLinear(float[] samples, int i, Color color) {
        float a = color.alpha();
        switch (color.space()) {
            case SRGB -> {
                samples[i] = a * Color.srgbToLinear(color.c0());
                samples[i + 1] = a * Color.srgbToLinear(color.c1());
                samples[i + 2] = a * Color.srgbToLinear(color.c2());
                samples[i + 3] = a;
            }
            case LINEAR_SRGB, EXTENDED_LINEAR_SRGB -> {
                samples[i] = a * color.c0();
                samples[i + 1] = a * color.c1();
                samples[i + 2] = a * color.c2();
                samples[i + 3] = a;
            }
            case DISPLAY_P3 -> {
                double r = Color.srgbToLinear(color.c0());
                double g = Color.srgbToLinear(color.c1());
                double b = Color.srgbToLinear(color.c2());
                samples[i] = a * (float) (1.224940176 * r - 0.224940176 * g);
                samples[i + 1] = a * (float) (-0.042056955 * r + 1.042056955 * g);
                samples[i + 2] = a * (float) (-0.019637555 * r - 0.078636046 * g + 1.098273601 * b);
                samples[i + 3] = a;
            }
            case REC2020 -> {
                double r = Color.rec2020ToLinear(color.c0());
                double g = Color.rec2020ToLinear(color.c1());
                double b = Color.rec2020ToLinear(color.c2());
                samples[i] = a * (float) (1.660491002 * r - 0.587641139 * g - 0.072849863 * b);
                samples[i + 1] = a * (float) (-0.124550475 * r + 1.132899897 * g - 0.008349422 * b);
                samples[i + 2] = a * (float) (-0.018150763 * r - 0.100578898 * g + 1.118729661 * b);
                samples[i + 3] = a;
            }
            case REC2100_PQ -> {
                double invWhite = 1.0 / Color.REFERENCE_SDR_WHITE_NITS;
                double r = Color.pqToNits(color.c0()) * invWhite;
                double g = Color.pqToNits(color.c1()) * invWhite;
                double b = Color.pqToNits(color.c2()) * invWhite;
                samples[i] = a * (float) (1.660491002 * r - 0.587641139 * g - 0.072849863 * b);
                samples[i + 1] = a * (float) (-0.124550475 * r + 1.132899897 * g - 0.008349422 * b);
                samples[i + 2] = a * (float) (-0.018150763 * r - 0.100578898 * g + 1.118729661 * b);
                samples[i + 3] = a;
            }
            case REC2100_HLG -> {
                double sr = Color.hlgToLinear(color.c0());
                double sg = Color.hlgToLinear(color.c1());
                double sb = Color.hlgToLinear(color.c2());
                double ys = 0.2627 * sr + 0.6780 * sg + 0.0593 * sb;
                double scale = ys > 0.0 ? (1000.0 / Color.REFERENCE_SDR_WHITE_NITS) * Math.pow(ys, 0.2) : 0.0;
                double r = sr * scale, g = sg * scale, b = sb * scale;
                samples[i] = a * (float) (1.660491002 * r - 0.587641139 * g - 0.072849863 * b);
                samples[i + 1] = a * (float) (-0.124550475 * r + 1.132899897 * g - 0.008349422 * b);
                samples[i + 2] = a * (float) (-0.018150763 * r - 0.100578898 * g + 1.118729661 * b);
                samples[i + 3] = a;
            }
        }
    }

    /// Premultiplies after interpolation.
    static void store(float[] samples, int i, Color color) {
        float a = color.alpha();
        samples[i] = a * color.c0();
        samples[i + 1] = a * color.c1();
        samples[i + 2] = a * color.c2();
        samples[i + 3] = a;
    }

    /// Steps a fully covered linear ramp, falling back for large or ill-conditioned projections.
    public boolean copyLinearRow(float[] dst, int p, int left, int right, double sx, double tx, double py) {
        if (!canStep(right - left)) return false;
        double vertical = (py - y) * dy;
        double extent = Math.abs(dx) * (Math.abs(sx) * right + Math.abs(tx) + Math.abs(x));
        if (!(extent + Math.abs(vertical) <= 8192)) return false;
        double step = sx * dx * 1024;
        double t = (((left + 0.5) * sx + tx - x) * dx + vertical) * 1024;
        for (int px = left; px < right; px++, t += step, p += 4) {
            double nearest = Math.rint(t);
            int k = (int) nearest;
            int q;
            // At most 256 additions below 2^23 stay within 1e-6 of the original
            // projection. Recompute ties and wrap seams in the original coordinates.
            if (Math.abs(nearest - t) >= 0.499999 || (spread == GradientSpread.REPEAT && (k & 1023) == 0)) {
                q = index((px + 0.5) * sx + tx, py);
            } else if (spread == GradientSpread.REFLECT) {
                q = 4 * (1024 - Math.abs((k & 2047) - 1024));
            } else {
                q = 4 * (spread == GradientSpread.REPEAT ? k & 1023 : Math.clamp(k, 0, 1024));
            }
            dst[p] = samples[q];
            dst[p + 1] = samples[q + 1];
            dst[p + 2] = samples[q + 2];
            dst[p + 3] = samples[q + 3];
        }
        return true;
    }

    /// Returns a four-channel offset for a local sample.
    public int index(double px, double py) {
        if (spread == null) return 0;
        double u = px - x, v = py - y;
        double t = radial ? (dx < 0 ? 1 : Math.sqrt(u*u + v*v)*dx) : u*dx + v*dy;
        if (spread == GradientSpread.REPEAT) t -= Math.floor(t);
        if (spread == GradientSpread.REFLECT) t = 1 - Math.abs(t - 2*Math.floor(t/2) - 1);
        return 4 * (int) Math.round(1024 * Math.clamp(t, 0, 1));
    }
}
