package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.scene.composition.*;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import java.util.List;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Indeterminate circular activity indicator.
@NotNullByDefault
public final class SpinnerWidget extends Indicator<SpinnerWidget> {
    /// Stable decorator for this mount.
    private long slot;
    /// Origin retained across unrelated commits.
    private long rotationStartNanos;
    /// Whether the last projection enabled independent rotation.
    private boolean rotating;

    /// Assigns a fresh identity on each mount.
    @Override protected void onMount() {
        super.onMount();
        slot = CompositionSlot.allocate().id();
        rotating = false;
    }

    /// Custom skins retain UI-driven phase updates unless they opt in.
    @Override boolean usesIndependentComposition() {
        return motionEnabled() && (skin() instanceof Skin || skin() instanceof WholeControlRotationSkin);
    }

    /// Starts a new cycle only when motion becomes enabled.
    @Override protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (!usesIndependentComposition()) {
            rotating = false;
            return null;
        }
        return skin() instanceof Skin ? null : rotation(bounds, nowNanos);
    }

    /// Preserves phase across projections of either a local arc or a custom whole-control skin.
    private CompositionBinding rotation(Rect bounds, long nowNanos) {
        if (!rotating) rotationStartNanos = nowNanos;
        rotating = true;
        return new CompositionBinding(
                MotionTransformTrack.rotation(slot,
                        new ScalarMotion.Tween(0f, (float) Math.TAU, rotationStartNanos, 1_000_000_000L,
                                new CompositionCurve.Linear(), CompositionRepeat.LOOP),
                        bounds.centerX(), bounds.centerY()),
                null);
    }

    /// Creates a spinner driven by the mount's frame clock.
    public SpinnerWidget() {
        super(new Skin(), true);
    }

    /// Creates a standard spinner.
    public static SpinnerWidget create() {
        return new SpinnerWidget();
    }

    /// Rotating arc with a stationary track.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<SpinnerWidget> {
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
        @Override public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
            float h = c.theme().height(ControlSize.M);
            var size = limits.constrain(new Size(h, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Keeps the background circle stationary and includes the arc when motion is disabled.
        @Override public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            float r = Math.min(box.width(), box.height()) * .37f;
            if (r <= 0f) return;
            float width = r * .25f;
            canvas.strokeCircle(box.centerX(), box.centerY(), r, width, Brush.solid(p.surfaceActive()));
            if (c.skin() != this || !c.usesIndependentComposition()) paintArc(c, canvas, box, r);
        }

        /// Lifts only the foreground arc into a rotating layer.
        @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                SpinnerWidget c, Rect bounds, float scale, long nowNanos) {
            if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
            var local = new Rect(0, 0, bounds.width(), bounds.height());
            float r = Math.min(local.width(), local.height()) * .37f;
            return List.of(new CompositionSubLayer(1, canvas -> paintArc(c, canvas, local, r),
                    c.rotation(bounds, nowNanos)));
        }

        /// Draws a partial stroked circle without per-frame path allocation.
        private static void paintArc(SpinnerWidget c, Canvas canvas, Rect box, float r) {
            var p = c.theme().palette();
            var transform = Affine.translate(box.centerX(), box.centerY())
                    .multiply(Affine.rotate((float) (c.phase() * Math.PI * 2)))
                    .multiply(Affine.scale(r, r));
            var stroke = Stroke.width(.25f).capRound();
            var ink = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
            canvas.withTransform(transform, rotated -> rotated.strokePath(UNIT_ARC, stroke, ink));
        }
    }
}
