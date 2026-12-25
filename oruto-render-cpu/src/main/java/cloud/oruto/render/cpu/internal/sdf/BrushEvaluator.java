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

    /// Builds a 1025-sample table only when the immutable gradient changes.
    private void ramp(@Unmodifiable List<ColorStop> stops, GradientInterpolation mode) {
        if (samples.length < 4100) samples = new float[4100];
        int index = 0;
        for (int i = 0; i <= 1024; i++) {
            float t = i / 1024f;
            while (index + 1 < stops.size() && stops.get(index + 1).offset() <= t) index++;
            var a = stops.get(index);
            if (index + 1 == stops.size() || t <= a.offset()) {
                store(i * 4, a.color().toLinearSrgb());
                continue;
            }
            var b = stops.get(index + 1);
            float u = (t - a.offset()) / (b.offset() - a.offset());
            if (mode == GradientInterpolation.OKLAB) {
                var l = a.color().toOklab();
                var r = b.color().toOklab();
                float la = a.color().alpha(), ra = b.color().alpha();
                float alpha = Math.clamp(la + u * (ra - la), 0f, 1f);
                if (alpha <= 1e-8f) {
                    samples[i * 4] = samples[i * 4 + 1] = samples[i * 4 + 2] = samples[i * 4 + 3] = 0;
                } else {
                    float L = (l.l() * la + u * (r.l() * ra - l.l() * la)) / alpha;
                    float A = (l.a() * la + u * (r.a() * ra - l.a() * la)) / alpha;
                    float B = (l.b() * la + u * (r.b() * ra - l.b() * la)) / alpha;
                    store(i * 4, Color.oklab(L, A, B, alpha));
                }
            } else {
                boolean encoded = mode == GradientInterpolation.SRGB;
                var l = encoded ? a.color().toSrgb() : a.color().toLinearSrgb();
                var r = encoded ? b.color().toSrgb() : b.color().toLinearSrgb();
                float la = l.alpha(), ra = r.alpha();
                float alpha = Math.clamp(la + u * (ra - la), 0f, 1f);
                if (alpha <= 1e-8f) {
                    samples[i * 4] = samples[i * 4 + 1] = samples[i * 4 + 2] = samples[i * 4 + 3] = 0;
                } else {
                    // Interpolate in premultiplied alpha so transparent stops never bleed RGB tint.
                    float c0 = (l.c0() * la + u * (r.c0() * ra - l.c0() * la));
                    float c1 = (l.c1() * la + u * (r.c1() * ra - l.c1() * la));
                    float c2 = (l.c2() * la + u * (r.c2() * ra - l.c2() * la));
                    if (encoded) {
                        store(i * 4, Color.of(l.space(), c0 / alpha, c1 / alpha, c2 / alpha, alpha).toLinearSrgb());
                    } else {
                        samples[i * 4] = c0;
                        samples[i * 4 + 1] = c1;
                        samples[i * 4 + 2] = c2;
                        samples[i * 4 + 3] = alpha;
                    }
                }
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
