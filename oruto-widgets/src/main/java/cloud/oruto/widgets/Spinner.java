package cloud.oruto.widgets;

import cloud.oruto.base.geometry.*;
import cloud.oruto.core.control.*;
import cloud.oruto.core.layout.*;
import cloud.oruto.scene.*;
import cloud.oruto.widgets.theme.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Indeterminate circular activity indicator.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Spinner extends Indicator<Spinner> {
    /// Creates a spinner driven by the mount's frame clock.
    public Spinner() {
        super(new Skin(), true);
    }

    /// Creates a standard spinner.
    public static Spinner create() {
        return new Spinner();
    }

    /// Rotating arc with a stationary track.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<Spinner> {
        /// Reserves a square matching control density.
        @Override public LayoutMetrics measure(Spinner c, LayoutContext cx, BoxConstraints limits) {
            float h = c.theme().height(ControlSize.M);
            var size = limits.constrain(new Size(h, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws a partial stroked circle without external assets.
        @Override public void paint(Spinner c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            float r = Math.min(box.width(), box.height()) * .37f;
            float width = r * .25f;
            canvas.strokeCircle(box.centerX(), box.centerY(), r, width, Brush.solid(p.surfaceActive()));
            var arc = Path.builder();
            for (int i = 0; i <= 24; i++) {
                double a = (c.phase() + i / 64d) * Math.PI * 2;
                float x = box.centerX() + r * (float) Math.cos(a);
                float y = box.centerY() + r * (float) Math.sin(a);
                if (i == 0) arc.moveTo(x, y);
                else arc.lineTo(x, y);
            }
            canvas.strokePath(arc.build(), Stroke.width(width).capRound(),
                    Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent()));
        }
    }
}
