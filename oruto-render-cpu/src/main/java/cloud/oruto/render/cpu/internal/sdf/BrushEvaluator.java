package cloud.oruto.render.cpu.internal.sdf;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene.ColorStop;
import cloud.oruto.scene.GradientInterpolation;
import cloud.oruto.scene.GradientSpread;
import cloud.oruto.scene.LinearGradient;
import cloud.oruto.scene.RadialGradient;
import cloud.oruto.scene.SolidBrush;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Prepared paint with a reusable premultiplied linear color ramp.
@NotNullByDefault
public final class BrushEvaluator {
    /// Last immutable paint associated with this slot.
    private @Nullable Object key;
    /// Ramp entries in linear premultiplied RGBA order.
    public float[] samples = new float[4];
    /// Gradient origin and projection.
    private double x, y, dx, dy;
    /// Radial distance replaces linear projection.
    private boolean radial;
    /// Outside-interval behavior or null for a constant.
    private @Nullable GradientSpread spread;

    /// Prepares either a brush or a constant shadow/background color.
    public void prepare(Object paint) {
        if (paint == key) return;
        key = null;
        spread = null;
        if (paint instanceof Color color) {
            storeLinear(0, color);
        } else if (paint instanceof SolidBrush solid) {
            storeLinear(0, solid.color());
        } else if (paint instanceof LinearGradient linear) {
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
            ramp(linear.stops(), linear.interpolation());
        } else {
            var gradient = (RadialGradient) paint;
            radial = true;
            x = gradient.center().x();
            y = gradient.center().y();
            // Negative reciprocal flags zero-radius radial gradients so they evaluate to t = 1.
            dx = gradient.radius() == 0 ? -1 : 1.0 / gradient.radius();
            spread = gradient.spread();
            ramp(gradient.stops(), gradient.interpolation());
        }
        key = paint;
    }

    /// Stores a color in linear premultiplied form without allocating for sRGB or linear inputs.
    private void storeLinear(int i, Color color) {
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
            default -> store(i, color.toLinearSrgb());
        }
    }

    /// Premultiplies after interpolation.
    private void store(int i, Color color) {
        float a = color.alpha();
        samples[i] = a * color.c0();
        samples[i + 1] = a * color.c1();
        samples[i + 2] = a * color.c2();
        samples[i + 3] = a;
    }

    /// Builds a 1025-sample table, converting each pair of stops once per interval.
    private void ramp(@Unmodifiable List<ColorStop> stops, GradientInterpolation mode) {
        if (samples.length < 4100) samples = new float[4100];
        int index = 0, i = 0;
        while (i <= 1024) {
            float t = i / 1024f;
            while (index + 1 < stops.size() && stops.get(index + 1).offset() <= t) index++;
            var a = stops.get(index);
            if (index + 1 == stops.size() || t <= a.offset()) {
                // Exact stops use their original color, including the last of coincident stops.
                int end = index + 1 == stops.size() ? 1025 : (int) (a.offset() * 1024) + 1;
                if (index + 1 < stops.size()) end = Math.min(end, (int) Math.ceil(stops.get(index + 1).offset() * 1024));
                storeLinear(i * 4, a.color());
                for (int k = i + 1; k < end; k++) System.arraycopy(samples, i * 4, samples, k * 4, 4);
                i = end;
            } else {
                var b = stops.get(index + 1);
                int end = (int) Math.ceil(b.offset() * 1024);
                interval(i, end, a, b, mode);
                i = end;
            }
        }
    }

    /// Interpolates premultiplied channels so transparent stops never bleed their tint.
    private void interval(int first, int end, ColorStop a, ColorStop b, GradientInterpolation mode) {
        float la = a.color().alpha(), ra = b.color().alpha();
        float l0, l1, l2, r0, r1, r2;
        if (mode == GradientInterpolation.OKLAB) {
            var l = a.color().toOklab();
            var r = b.color().toOklab();
            l0 = l.l() * la;
            l1 = l.a() * la;
            l2 = l.b() * la;
            r0 = r.l() * ra;
            r1 = r.a() * ra;
            r2 = r.b() * ra;
        } else {
            var l = mode == GradientInterpolation.SRGB ? a.color().toSrgb() : a.color().toLinearSrgb();
            var r = mode == GradientInterpolation.SRGB ? b.color().toSrgb() : b.color().toLinearSrgb();
            l0 = l.c0() * la;
            l1 = l.c1() * la;
            l2 = l.c2() * la;
            r0 = r.c0() * ra;
            r1 = r.c1() * ra;
            r2 = r.c2() * ra;
        }
        for (int i = first; i < end; i++) {
            float u = (i / 1024f - a.offset()) / (b.offset() - a.offset());
            float alpha = Math.clamp(la + u * (ra - la), 0f, 1f);
            int p = i * 4;
            if (alpha <= 1e-8f) {
                samples[p] = samples[p + 1] = samples[p + 2] = samples[p + 3] = 0;
                continue;
            }
            float c0 = l0 + u * (r0 - l0);
            float c1 = l1 + u * (r1 - l1);
            float c2 = l2 + u * (r2 - l2);
            if (mode == GradientInterpolation.OKLAB) {
                store(p, Color.oklab(c0 / alpha, c1 / alpha, c2 / alpha, alpha));
            } else {
                boolean encoded = mode == GradientInterpolation.SRGB;
                samples[p] = encoded ? Color.srgbToLinear(c0 / alpha) * alpha : c0;
                samples[p + 1] = encoded ? Color.srgbToLinear(c1 / alpha) * alpha : c1;
                samples[p + 2] = encoded ? Color.srgbToLinear(c2 / alpha) * alpha : c2;
                samples[p + 3] = alpha;
            }
        }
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
