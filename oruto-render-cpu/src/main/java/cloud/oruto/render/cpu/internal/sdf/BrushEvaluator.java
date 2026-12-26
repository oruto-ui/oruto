package cloud.oruto.render.cpu.internal.sdf;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene.ColorStop;
import cloud.oruto.scene.GradientSpread;
import cloud.oruto.scene.LinearGradient;
import cloud.oruto.scene.RadialGradient;
import cloud.oruto.scene.SolidBrush;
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
