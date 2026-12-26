package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.scene.composition.*;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.widgets.theme.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Indeterminate circular activity indicator.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Spinner extends Indicator<Spinner> {
    /// Stable decorator for this mount.
    private long slot;
    /// Origin retained across unrelated commits.
    private long rotationStartNanos;
    /// Whether the last projection enabled whole-control rotation.
    private boolean rotating;

    /// Assigns a fresh identity on each mount.
    @Override protected void onMount() {
        super.onMount();
        slot = CompositionSlot.allocate().id();
        rotating = false;
    }

    /// Custom skins retain UI-driven phase updates unless they opt in.
    @Override boolean usesIndependentRotation() {
        return motionEnabled() && skin() instanceof WholeControlRotationSkin;
    }

    /// Starts a new cycle only when motion becomes enabled.
    @Override protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (!usesIndependentRotation()) {
            rotating = false;
            return null;
        }
        if (!rotating) rotationStartNanos = nowNanos;
        rotating = true;
        return new CompositionBinding(new RotationTrack(slot, bounds.centerX(), bounds.centerY(), 0, (float) Math.TAU,
                rotationStartNanos, 1_000_000_000L, new CompositionCurve.Linear(), CompositionRepeat.LOOP), null);
    }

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
    private static final class Skin implements ControlSkin<Spinner>, WholeControlRotationSkin {
        /// Prebuilt unit-radius quarter-turn arc centered at the origin.
        private static final Path UNIT_ARC = buildUnitArc();

        /// Tessellates the unit arc once for reuse across all spinners and frames.
        private static Path buildUnitArc() {
            var arc = Path.builder();
            for (int i = 0; i <= 24; i++) {
                double a = (i / 64d) * Math.PI * 2;
                float x = (float) Math.cos(a);
                float y = (float) Math.sin(a);
                if (i == 0) arc.moveTo(x, y);
                else arc.lineTo(x, y);
            }
            return arc.build();
        }

        /// Reserves a square matching control density.
        @Override public LayoutMetrics measure(Spinner c, LayoutContext cx, BoxConstraints limits) {
            float h = c.theme().height(ControlSize.M);
            var size = limits.constrain(new Size(h, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws a partial stroked circle without per-frame path allocation.
        @Override public void paint(Spinner c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            float r = Math.min(box.width(), box.height()) * .37f;
            if (r <= 0f) return;
            float width = r * .25f;
            canvas.strokeCircle(box.centerX(), box.centerY(), r, width, Brush.solid(p.surfaceActive()));
            var transform = Affine.translate(box.centerX(), box.centerY())
                    .multiply(Affine.rotate((float) (c.phase() * Math.PI * 2)))
                    .multiply(Affine.scale(r, r));
            var stroke = Stroke.width(width / r).capRound();
            var ink = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
            canvas.withTransform(transform, rotated -> rotated.strokePath(UNIT_ARC, stroke, ink));
        }
    }
}
