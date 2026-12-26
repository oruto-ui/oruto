package cloud.oruto.render.cpu.internal.sdf;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene.GradientSpread;
import cloud.oruto.scene.LinearGradient;
import cloud.oruto.scene.RadialGradient;
import cloud.oruto.scene.SolidBrush;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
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
            radial = true;
            x = gradient.center().x();
            y = gradient.center().y();
            // Negative reciprocal flags zero-radius radial gradients so they evaluate to t = 1.
            dx = gradient.radius() == 0 ? -1 : 1.0 / gradient.radius();
            spread = gradient.spread();
            samples = gradients.samples(gradient.stops(), gradient.interpolation());
        }
        key = paint;
    }

    /// Stores a color in linear premultiplied form without allocating for sRGB or linear inputs.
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
            default -> store(samples, i, color.toLinearSrgb());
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
