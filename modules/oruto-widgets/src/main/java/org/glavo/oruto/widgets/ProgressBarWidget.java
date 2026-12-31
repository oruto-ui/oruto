package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.theme.*;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Determinate or animated inline progress track.
@NotNullByDefault
public final class ProgressBarWidget extends Indicator<ProgressBarWidget> {
    /// Track supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH and CORNER_RADII.
    public static final PartId TRACK = PartId.of("Track");
    /// Indicator supports BACKGROUND and CORNER_RADII.
    public static final PartId INDICATOR = PartId.of("Indicator");

    /// Application-owned or local fraction.
    private final ReadableFloatSignal source;
    /// Writable only for local progress.
    private final @Nullable FloatSignal local;
    /// Stable compositor translation slot for the indeterminate indicator.
    private long indicatorSlot;
    /// Stable compositor clip slot matching the rounded track silhouette.
    private long clipSlot;
    /// Origin retained across unrelated commits while indeterminate motion runs.
    private long motionStartNanos;
    /// Whether the last projection enabled independent indeterminate motion.
    private boolean animating;

    /// Creates a progress track with a fixed ownership policy.
    private ProgressBarWidget(float initial, @Nullable ReadableFloatSignal source, boolean cycles) {
        super(new Skin(), cycles);
        local = source == null ? Signal.ofFloat(validate(initial)) : null;
        this.source = source == null ? Objects.requireNonNull(local) : source;
    }

    /// Rejects values outside the unit interval.
    private static float validate(float value) {
        if (!(value >= 0 && value <= 1)) throw new IllegalArgumentException("Expected progress in [0, 1]");
        return value;
    }

    /// Creates determinate progress.
    public static ProgressBarWidget of(float value) {
        return new ProgressBarWidget(value, null, false);
    }

    /// Observes external progress without writing to it.
    public static ProgressBarWidget controlled(ReadableFloatSignal source) {
        return new ProgressBarWidget(0, Objects.requireNonNull(source), false);
    }

    /// Creates an indefinitely moving indicator.
    public static ProgressBarWidget indeterminate() {
        return new ProgressBarWidget(0, null, true);
    }

    /// Tracks progress while attached, invalidating only paint and semantics on value changes.
    @Override protected void onMount() {
        super.onMount();
        indicatorSlot = CompositionSlot.allocate().id();
        clipSlot = CompositionSlot.allocate().id();
        animating = false;
        if (!cycles) {
            float[] last = {validate(source.peek())};
            watchPaintChange(() -> {
                float next = validate(source.get());
                if (next == last[0]) return false;
                last[0] = next;
                return true;
            });
        }
    }

    /// Custom skins retain UI-driven phase updates unless they opt in.
    @Override boolean usesIndependentComposition() {
        return motionEnabled() && (skin() instanceof Skin || skin() instanceof IndependentCompositionSkin);
    }

    /// Whether the active skin drives indeterminate motion via {@code compositionSubLayers}.
    public boolean usesIndependentIndicator() {
        return usesIndependentComposition();
    }

    /// Clears the retained cycle start whenever independent motion stops.
    @Override protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (!usesIndependentComposition()) animating = false;
        return null;
    }

    /// Builds a ping-pong translation clipped to the parent-space rounded track rectangle.
    public CompositionBinding indeterminateBinding(Rect trackInParent, float cornerRadius,
                                                   float travelX, float travelY, long nowNanos) {
        if (!animating) {
            motionStartNanos = nowNanos;
            animating = true;
        }
        var clip = new MotionClipTrack(clipSlot,
                new ScalarMotion.Constant(trackInParent.x()),
                new ScalarMotion.Constant(trackInParent.y()),
                new ScalarMotion.Constant(trackInParent.maxX()),
                new ScalarMotion.Constant(trackInParent.maxY()),
                new ScalarMotion.Constant(Math.max(0f, cornerRadius)));
        var xMotion = travelX == 0f
                ? new ScalarMotion.Constant(0f)
                : new ScalarMotion.Tween(0f, travelX, motionStartNanos, 500_000_000L,
                        CompositionCurve.CubicBezier.EASE_IN_OUT, CompositionRepeat.PING_PONG);
        var yMotion = travelY == 0f
                ? new ScalarMotion.Constant(0f)
                : new ScalarMotion.Tween(0f, travelY, motionStartNanos, 500_000_000L,
                        CompositionCurve.CubicBezier.EASE_IN_OUT, CompositionRepeat.PING_PONG);
        var slide = MotionTransformTrack.translation(indicatorSlot, xMotion, yMotion);
        return new CompositionBinding(slide, null, clip);
    }

    /// Changes locally owned determinate progress.
    public void setValue(float value) {
        checkMutation();
        if (local == null || cycles) throw new IllegalStateException("No local progress value");
        local.set(validate(value));
    }

    /// Current fraction, or zero for an indeterminate indicator.
    public float value() {
        return validate(source.peek());
    }

    /// Distinguishes indefinite progress from zero completion.
    public boolean isIndeterminate() {
        return cycles;
    }

    /// Lower endpoint.
    @Override public @Nullable Double semanticValueMin() {
        return cycles ? null : 0d;
    }

    /// Upper endpoint.
    @Override public @Nullable Double semanticValueMax() {
        return cycles ? null : 1d;
    }

    /// Excludes the internal animation phase from accessibility output.
    @Override public @Nullable Double semanticValueNow() {
        return cycles ? null : (double) value();
    }

    /// Compact pill track aligned with the inline axis.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ProgressBarWidget>, IndependentCompositionSkin {
        /// Reserves one standard inline span.
        @Override public LayoutMetrics measure(ProgressBarWidget c, LayoutContext cx, BoxConstraints limits) {
            float h = c.theme().height(ControlSize.M) / 2;
            var size = limits.constrain(c.environment().get(Environment.WRITING_MODE).isVertical()
                    ? new Size(h, 160) : new Size(160, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints a moving segment or an exact fraction clipped to the rounded track.
        @Override public void paint(ProgressBarWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = c.theme();
            var p = theme.palette();
            boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
            boolean rtl = !vertical && c.environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL;
            float h = Math.min(6, vertical ? box.width() : box.height());
            float span = vertical ? box.height() : box.width();
            float offset = c.cycles ? (float) (span * .33 * (1 - Math.cos(2 * Math.PI * c.phase()))) : 0;
            float end = span * (c.cycles ? .34f : c.value());
            float x = box.centerX() - h / 2;
            float y = box.centerY() - h / 2;
            var track = c.partShape(TRACK, vertical ? RoundedRect.of(x, box.y(), h, span, h / 2)
                    : RoundedRect.of(box.x(), y, span, h, h / 2));
            canvas.fillRoundedRect(track, c.partBrush(TRACK, p.surfaceActive()));
            c.strokePart(TRACK, canvas, track, theme.appearance() == ThemeAppearance.HIGH_CONTRAST, p.border());
            if (end > 0 && (!c.cycles || c.skin() != this || !c.usesIndependentComposition())) {
                float fillX = rtl ? box.maxX() - offset - end : box.x() + offset;
                var fill = c.partShape(INDICATOR, vertical ? RoundedRect.of(x, box.y() + offset, h, end, h / 2)
                        : RoundedRect.of(fillX, y, end, h, h / 2));
                var fillBrush = c.partBrush(INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
                canvas.withClip(track, clip -> clip.fillRoundedRect(fill, fillBrush));
            }
        }

        /// Lifts the indeterminate indicator segment onto a track-clipped compositor layer.
        @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                ProgressBarWidget c, Rect bounds, float scale, long nowNanos) {
            if (bounds.isEmpty() || !c.cycles || !c.usesIndependentComposition()) return List.of();
            var p = c.theme().palette();
            var local = new Rect(0, 0, bounds.width(), bounds.height());
            boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
            boolean rtl = !vertical && c.environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL;
            float h = Math.min(6, vertical ? local.width() : local.height());
            float span = vertical ? local.height() : local.width();
            float end = span * .34f;
            if (end <= 0) return List.of();
            float x = local.centerX() - h / 2;
            float y = local.centerY() - h / 2;
            var track = c.partShape(TRACK, vertical ? RoundedRect.of(x, local.y(), h, span, h / 2)
                    : RoundedRect.of(local.x(), y, span, h, h / 2));
            var r = track.normalizedRadii();
            float clipRadius = Math.min(Math.min(r.topLeft(), r.topRight()), Math.min(r.bottomRight(), r.bottomLeft()));
            var trackInParent = new Rect(bounds.x() + track.bounds().x(), bounds.y() + track.bounds().y(),
                    track.bounds().width(), track.bounds().height());
            float fillX = rtl ? local.maxX() - end : local.x();
            var fill = c.partShape(INDICATOR, vertical ? RoundedRect.of(x, local.y(), h, end, h / 2)
                    : RoundedRect.of(fillX, y, end, h, h / 2));
            var fillBrush = c.partBrush(INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent());
            float travelX = vertical ? 0f : (rtl ? -(span - end) : (span - end));
            float travelY = vertical ? (span - end) : 0f;
            return List.of(new CompositionSubLayer(1,
                    canvas -> canvas.fillRoundedRect(fill, fillBrush),
                    c.indeterminateBinding(trackInParent, clipRadius, travelX, travelY, nowNanos)));
        }
    }

    /// Progress changes never move an input target.
    @Override public boolean hasDynamicHitGeometry() { return false; }
}
