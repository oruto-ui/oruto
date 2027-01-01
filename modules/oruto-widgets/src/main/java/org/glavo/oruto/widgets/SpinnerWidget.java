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

    /// Circular progress track with a rotating round-capped arc on an independent layer.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<SpinnerWidget> {
        /// Normalized three-eighths-turn arc shared by every frame and density.
        private static final Path UNIT_ARC = buildUnitArc();

        /// Tessellates the unit arc once for reuse across all spinners and frames.
        private static Path buildUnitArc() {
            var arc = Path.builder();
            arc.moveTo(1, 0);
            for (int i = 1; i <= 36; i++) {
                double theta = i * Math.TAU / 96;
                arc.lineTo((float) Math.cos(theta), (float) Math.sin(theta));
            }
            return arc.build();
        }

        /// Matches the standard square target.
        @Override public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
            float side = c.theme().height(ControlSize.M);
            return SkinDrawing.measureBox(c, limits, side, side);
        }

        /// Keeps the background circle stationary and includes the arc when motion is disabled.
        @Override public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
            float radius = Math.min(box.width(), box.height()) / 2 - 2;
            if (radius <= 0) return;
            var p = c.theme().palette();
            float width = Math.min(2.5f, radius);
            var track = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.surfaceActive();
            canvas.strokeCircle(box.centerX(), box.centerY(), radius, width, Brush.solid(track));
            if (c.skin() != this || !c.usesIndependentComposition()) paintArc(c, canvas, box, radius, width);
        }

        /// Lifts only the foreground arc into a rotating layer.
        @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                SpinnerWidget c, Rect bounds, float scale, long nowNanos) {
            if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
            var local = new Rect(0, 0, bounds.width(), bounds.height());
            float radius = Math.min(local.width(), local.height()) / 2 - 2;
            if (radius <= 0) return List.of();
            float width = Math.min(2.5f, radius);
            return List.of(new CompositionSubLayer(1, canvas -> paintArc(c, canvas, local, radius, width),
                    c.rotation(bounds, nowNanos)));
        }

        /// Draws the partial round-capped arc without per-frame path allocation.
        private static void paintArc(SpinnerWidget c, Canvas canvas, Rect box, float radius, float width) {
            var p = c.theme().palette();
            var transform = Affine.translate(box.centerX(), box.centerY())
                    .multiply(Affine.rotate((float) (Math.TAU * c.phase())))
                    .multiply(Affine.scale(radius, radius));
            var ink = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
            canvas.withTransform(transform, rotated -> rotated.strokePath(UNIT_ARC, Stroke.width(width / radius).capRound(), ink));
        }
    }
}
