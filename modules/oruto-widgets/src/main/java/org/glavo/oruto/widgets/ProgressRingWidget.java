package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Determinate or indeterminate circular progress ring with optional center content slot.
///
/// Determinate rings keep zero active {@link org.glavo.oruto.core.FrameTicker}s at rest.
/// Indeterminate rings drive rotation via independent compositor layers when eligible.
@NotNullByDefault
public final class ProgressRingWidget extends Indicator<ProgressRingWidget> {
    /// Application-owned or local normalized progress fraction in {@code [0, 1]}.
    private final ReadableFloatSignal source;
    /// Writable backing signal for locally owned determinate rings.
    private final @Nullable FloatSignal local;
    /// Standard size preset used when {@link #diameter} is unspecified.
    private ControlSize size = ControlSize.M;
    /// Explicit outer diameter in logical dp, or {@code Float.NaN} to derive from {@link #size}.
    private float diameter = Float.NaN;
    /// Explicit ring stroke width in logical dp, or {@code Float.NaN} to use the theme default.
    private float strokeWidth = Float.NaN;
    /// Whether the background circular track is painted.
    private boolean trackVisible = true;
    /// Semantic tone tinting the active progress arc.
    private Tone tone = Tone.ACCENT;
    /// Optional accessible name.
    private @Nullable String accessibleLabel;
    /// Optional center content widget displayed inside the ring.
    private @Nullable Widget centerChild;
    /// Stable compositor rotation slot allocated on mount.
    private long slot;
    /// Animation origin retained across unrelated commits.
    private long rotationStartNanos;
    /// Whether the last projection enabled independent rotation.
    private boolean rotating;

    /// Creates a progress ring with fixed ownership semantics.
    private ProgressRingWidget(float initial, @Nullable ReadableFloatSignal source, boolean cycles) {
        super(new Skin(), cycles);
        this.local = source == null ? Signal.ofFloat(validate(initial)) : null;
        this.source = source == null ? Objects.requireNonNull(local) : source;
    }

    /// Validates normalized progress in {@code [0, 1]}.
    private static float validate(float value) {
        if (!(value >= 0f && value <= 1f)) {
            throw new IllegalArgumentException("Expected progress in [0, 1], got " + value);
        }
        return value;
    }

    /// Creates a locally owned determinate progress ring.
    public static ProgressRingWidget of(float value) {
        return new ProgressRingWidget(value, null, false);
    }

    /// Creates a determinate progress ring observing an external signal.
    public static ProgressRingWidget controlled(ReadableFloatSignal source) {
        return new ProgressRingWidget(0f, Objects.requireNonNull(source, "source"), false);
    }

    /// Creates an indeterminate spinning progress ring.
    public static ProgressRingWidget indeterminate() {
        return new ProgressRingWidget(0f, null, true);
    }

    /// Sets the standard size preset used when no explicit diameter is supplied.
    public ProgressRingWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an explicit positive outer diameter in logical dp (or {@code Float.NaN} to follow {@link #size()}).
    public ProgressRingWidget diameter(float value) {
        checkMutation();
        if (!Float.isNaN(value) && (!(value > 0f) || !Float.isFinite(value))) {
            throw new IllegalArgumentException("diameter must be finite and > 0 (or NaN): " + value);
        }
        diameter = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an explicit positive stroke width in logical dp (or {@code Float.NaN} for theme default).
    public ProgressRingWidget strokeWidth(float value) {
        checkMutation();
        if (!Float.isNaN(value) && (!(value > 0f) || !Float.isFinite(value))) {
            throw new IllegalArgumentException("strokeWidth must be finite and > 0 (or NaN): " + value);
        }
        strokeWidth = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Shows or hides the background circular track.
    public ProgressRingWidget trackVisible(boolean value) {
        checkMutation();
        if (trackVisible != value) {
            trackVisible = value;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets the semantic tone used for the active arc.
    public ProgressRingWidget tone(Tone value) {
        checkMutation();
        tone = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an optional accessible label.
    public ProgressRingWidget label(@Nullable String value) {
        checkMutation();
        accessibleLabel = value;
        semanticName(value == null ? "" : value);
        return this;
    }

    /// Sets or clears optional content centered inside the ring.
    public ProgressRingWidget centerContent(@Nullable WidgetSource content) {
        checkBeforeMount();
        centerChild = content == null ? null : content.materialize();
        replaceChildren(centerChild != null ? List.of(centerChild) : List.of());
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Updates locally owned determinate progress.
    public void setValue(float value) {
        checkMutation();
        if (local == null || cycles) {
            throw new IllegalStateException("No local determinate progress value");
        }
        local.set(validate(value));
    }

    /// Returns the current normalized progress fraction (always {@code 0} when indeterminate).
    public float value() {
        return cycles ? 0f : validate(source.peek());
    }

    /// Reports whether the ring spins indefinitely.
    public boolean isIndeterminate() {
        return cycles;
    }

    /// Returns the configured size preset.
    public ControlSize size() {
        return size;
    }

    /// Returns the explicit diameter override, or {@code Float.NaN} when derived from {@link #size()}.
    public float explicitDiameter() {
        return diameter;
    }

    /// Returns the explicit stroke width override, or {@code Float.NaN} when using the theme default.
    public float explicitStrokeWidth() {
        return strokeWidth;
    }

    /// Reports whether the background track is visible.
    public boolean isTrackVisible() {
        return trackVisible;
    }

    /// Returns the configured semantic tone.
    public Tone tone() {
        return tone;
    }

    /// Resolves the effective outer diameter given a skin's medium-size default.
    public float resolvedDiameter(float mediumDefault) {
        if (!Float.isNaN(diameter)) return diameter;
        return switch (size) {
            case XS -> 16f;
            case S -> 20f;
            case M -> mediumDefault;
            case L -> 48f;
            case XL -> 64f;
        };
    }

    /// Resolves the effective stroke width given a skin's default.
    public float resolvedStrokeWidth(float defaultStroke) {
        return Float.isNaN(strokeWidth) ? defaultStroke : strokeWidth;
    }

    /// Shared single-pass layout helper for built-in and theme skins supporting optional center content.
    public LayoutMetrics measureWithCenter(LayoutContext cx, BoxConstraints limits,
                                           float defaultDiameter, float defaultStroke) {
        float d = resolvedDiameter(defaultDiameter);
        Size resolved = limits.constrain(new Size(d, d));
        if (centerChild != null && !children().isEmpty()) {
            float stroke = resolvedStrokeWidth(defaultStroke);
            float inner = Math.max(0f, Math.min(resolved.width(), resolved.height()) - 2f * stroke - 4f);
            var cm = cx.layout(centerChild, BoxConstraints.loose(new Size(inner, inner)), false);
            cx.place(centerChild, (resolved.width() - cm.width()) * 0.5f, (resolved.height() - cm.height()) * 0.5f);
        }
        return LayoutMetrics.of(resolved.width(), resolved.height());
    }

    /// Tessellates a unit-radius circular arc from {@code startAngle} to {@code endAngle} in radians.
    public static Path buildArcPath(double startAngle, double endAngle, int steps) {
        int clamped = Math.max(2, steps);
        var path = Path.builder();
        path.moveTo((float) Math.cos(startAngle), (float) Math.sin(startAngle));
        for (int i = 1; i <= clamped; i++) {
            double theta = startAngle + (endAngle - startAngle) * i / clamped;
            path.lineTo((float) Math.cos(theta), (float) Math.sin(theta));
        }
        return path.build();
    }

    @Override
    protected void onMount() {
        super.onMount();
        slot = CompositionSlot.allocate().id();
        rotating = false;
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

    @Override
    boolean usesIndependentComposition() {
        return motionEnabled() && (skin() instanceof Skin || skin() instanceof WholeControlRotationSkin);
    }

    @Override
    protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (!usesIndependentComposition()) {
            rotating = false;
            return null;
        }
        return skin() instanceof Skin ? null : rotationBinding(bounds, nowNanos);
    }

    /// Builds a continuous compositor rotation centered on {@code bounds}.
    public CompositionBinding rotationBinding(Rect bounds, long nowNanos) {
        if (!rotating) rotationStartNanos = nowNanos;
        rotating = true;
        return new CompositionBinding(
                MotionTransformTrack.rotation(slot,
                        new ScalarMotion.Tween(0f, (float) Math.TAU, rotationStartNanos, 1_000_000_000L,
                                new CompositionCurve.Linear(), CompositionRepeat.LOOP),
                        bounds.centerX(), bounds.centerY()),
                null);
    }

    @Override
    public @Nullable Double semanticValueMin() {
        return cycles ? null : 0d;
    }

    @Override
    public @Nullable Double semanticValueMax() {
        return cycles ? null : 1d;
    }

    @Override
    public @Nullable Double semanticValueNow() {
        return cycles ? null : (double) value();
    }

    /// Progress updates never change hit-test geometry.
    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Built-in default / Spectrum 2 circular progress ring skin.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ProgressRingWidget> {
        /// Normalized 135-degree arc used for indeterminate spinning.
        private static final Path INDETERMINATE_ARC = buildArcPath(-Math.PI * 0.5, Math.PI * 0.25, 32);

        @Override
        public LayoutMetrics measure(ProgressRingWidget c, LayoutContext cx, BoxConstraints limits) {
            return c.measureWithCenter(cx, limits, 32f, 3f);
        }

        @Override
        public void paint(ProgressRingWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float stroke = c.resolvedStrokeWidth(3f);
            float radius = Math.min(box.width(), box.height()) * 0.5f - stroke * 0.5f - 1f;
            if (radius <= 0f) return;
            var p = c.theme().palette();
            if (c.isTrackVisible()) {
                var track = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.surfaceActive();
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, Brush.solid(track));
            }
            if (c.isIndeterminate()) {
                if (c.skin() != this || !c.usesIndependentComposition()) {
                    paintIndeterminateArc(c, canvas, box, radius, stroke);
                }
                return;
            }
            float progress = c.value();
            if (progress <= 0f) return;
            var ink = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : SkinDrawing.tone(c.tone(), p));
            if (progress >= 1f) {
                canvas.strokeCircle(box.centerX(), box.centerY(), radius, stroke, ink);
                return;
            }
            double start = -Math.PI * 0.5;
            double sweep = progress * Math.TAU;
            int steps = Math.max(4, (int) Math.ceil(64 * progress));
            Path arc = buildArcPath(start, start + sweep, steps);
            var transform = Affine.translate(box.centerX(), box.centerY()).multiply(Affine.scale(radius, radius));
            canvas.withTransform(transform, layer -> layer.strokePath(arc, Stroke.width(stroke / radius).capRound(), ink));
        }

        @Override
        public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                ProgressRingWidget c, Rect bounds, float scale, long nowNanos) {
            if (bounds.isEmpty() || !c.isIndeterminate() || !c.usesIndependentComposition()) return List.of();
            var local = new Rect(0f, 0f, bounds.width(), bounds.height());
            float stroke = c.resolvedStrokeWidth(3f);
            float radius = Math.min(local.width(), local.height()) * 0.5f - stroke * 0.5f - 1f;
            if (radius <= 0f) return List.of();
            return List.of(new CompositionSubLayer(1,
                    canvas -> paintIndeterminateArc(c, canvas, local, radius, stroke),
                    c.rotationBinding(bounds, nowNanos)));
        }

        private static void paintIndeterminateArc(ProgressRingWidget c, Canvas canvas, Rect box,
                                                  float radius, float stroke) {
            var p = c.theme().palette();
            var ink = Brush.solid(c.isEffectivelyDisabled() ? p.textDisabled() : SkinDrawing.tone(c.tone(), p));
            var transform = Affine.translate(box.centerX(), box.centerY())
                    .multiply(Affine.rotate((float) (Math.TAU * c.phase())))
                    .multiply(Affine.scale(radius, radius));
            canvas.withTransform(transform, layer -> layer.strokePath(
                    INDETERMINATE_ARC, Stroke.width(stroke / radius).capRound(), ink));
        }
    }
}
