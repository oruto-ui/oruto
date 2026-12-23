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
            store(0, color.toLinearSrgb());
        } else if (paint instanceof SolidBrush solid) {
            store(0, solid.color().toLinearSrgb());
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
            dx = gradient.radius() == 0 ? 0 : 1.0 / gradient.radius();
            spread = gradient.spread();
            ramp(gradient.stops(), gradient.interpolation());
        }
        key = paint;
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
                store(i * 4, a.color().lerpOklab(b.color(), u));
            } else {
                boolean encoded = mode == GradientInterpolation.SRGB;
                var l = encoded ? a.color().toSrgb() : a.color().toLinearSrgb();
                var r = encoded ? b.color().toSrgb() : b.color().toLinearSrgb();
                store(i * 4, Color.of(l.space(), l.c0() + u*(r.c0()-l.c0()), l.c1() + u*(r.c1()-l.c1()),
                        l.c2() + u*(r.c2()-l.c2()), l.alpha() + u*(r.alpha()-l.alpha())).toLinearSrgb());
            }
        }
    }

    /// Returns a four-channel offset for a local sample.
    public int index(double px, double py) {
        if (spread == null) return 0;
        double u = px - x, v = py - y;
        double t = radial ? Math.sqrt(u*u + v*v)*dx : u*dx + v*dy;
        if (spread == GradientSpread.REPEAT) t -= Math.floor(t);
        if (spread == GradientSpread.REFLECT) t = 1 - Math.abs(t - 2*Math.floor(t/2) - 1);
        return 4 * (int) Math.round(1024 * Math.clamp(t, 0, 1));
    }
}
