package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.theme.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Binary setting with a reversible thumb transition.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ToggleSwitch extends FormControl<ToggleSwitch> implements FrameTicker {
    /// Track supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH and CORNER_RADII.
    public static final PartId TRACK = PartId.of("Track");
    /// Thumb supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH, and SHADOW.
    public static final PartId THUMB = PartId.of("Thumb");
    /// Label supports FOREGROUND.
    public static final PartId LABEL = PartId.of("Label");

    /// Visible label.
    private final String label;
    /// Authoritative value, local or application-owned.
    private final ReadableBooleanSignal source;
    /// Writable only in uncontrolled mode.
    private final @Nullable BooleanSignal local;
    /// Change request sent after user interaction.
    private Consumer<Boolean> change = ignored -> {};

    /// Neutral constant motion channel.
    private static final ScalarMotion ZERO = new ScalarMotion.Constant(0);
    /// Unit constant motion channel.
    private static final ScalarMotion ONE = new ScalarMotion.Constant(1);

    /// Current thumb position for fallback skins.
    private float position;
    /// Presented value when the target last changed.
    private float from;
    /// End of the current transition.
    private float target;
    /// Timestamp of the first frame for fallback skins.
    private long start;
    /// Stable compositor slot for the sliding thumb of this mount.
    private long thumbSlot;
    /// Normalized `[0, 1]` thumb trajectory sampled by independent composition skins.
    private ScalarMotion thumbMotion = ZERO;

    /// Creates a locally owned choice.
    public ToggleSwitch(String label, boolean initial) {
        super(new Skin());
        this.label = Objects.requireNonNull(label);
        local = Signal.ofBoolean(initial);
        source = local;
        semanticName(label);
    }

    /// Binds the source without writing to it.
    private ToggleSwitch(String label, ReadableBooleanSignal source, Consumer<Boolean> listener) {
        super(new Skin());
        this.label = Objects.requireNonNull(label);
        this.source = Objects.requireNonNull(source);
        local = null;
        change = Objects.requireNonNull(listener);
        semanticName(label);
    }

    /// Creates an initially unchecked choice.
    public static ToggleSwitch of(String label) {
        return of(label, false);
    }

    /// Creates a locally owned choice.
    public static ToggleSwitch of(String label, boolean initial) {
        return new ToggleSwitch(label, initial);
    }

    /// Reports requested changes while the application retains ownership.
    public static ToggleSwitch controlled(String label, ReadableBooleanSignal source, Consumer<Boolean> listener) {
        return new ToggleSwitch(label, source, listener);
    }

    /// Installs the change callback.
    public ToggleSwitch onChange(Consumer<Boolean> listener) {
        checkMutation();
        change = Objects.requireNonNull(listener);
        return this;
    }

    /// Current authoritative selection.
    public boolean checked() {
        return source.peek();
    }

    /// Visible option text.
    public String label() {
        return label;
    }

    /// Publishes the control type.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.SWITCH;
    }

    /// Exposes the authoritative selection.
    @Override public int semanticFlags(@Nullable PartId part) {
        return checked() ? SemanticFlag.CHECKED.mask() : 0;
    }

    /// Tracks the model for this mount without relayout.
    @Override protected void onMount() {
        super.onMount();
        thumbSlot = CompositionSlot.allocate().id();
        position = target = checked() ? 1 : 0;
        thumbMotion = new ScalarMotion.Constant(target);
        watchPseudoState(PseudoState.CHECKED, () -> {
            float next = source.get() ? 1 : 0;
            if (next != target) {
                long now = runtime().deadlines().nowNanos();
                from = thumbPosition();
                target = next;
                start = Long.MIN_VALUE;
                var tween = theme().motion().tween();
                @Nullable var curve = tween.easing().toCompositionCurve();
                if (environment().get(Environment.REDUCED_MOTION) || tween.durationNanos() == 0) {
                    position = target;
                    thumbMotion = new ScalarMotion.Constant(target);
                } else if (curve != null) {
                    thumbMotion = thumbMotion.redirectToTween(target, now, tween.durationNanos(), curve);
                    position = usesIndependentComposition() ? target : from;
                } else {
                    thumbMotion = new ScalarMotion.Constant(target);
                    position = from;
                }
            }
            return next != 0;
        });
        runtime().addTicker(mountScope(), this);
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }

    /// Whether the active skin animates the thumb via {@code compositionSubLayers} without frame ticks.
    public boolean usesIndependentComposition() {
        return isMounted()
                && (skin() instanceof Skin || skin() instanceof IndependentCompositionSkin)
                && theme().motion().tween().easing().toCompositionCurve() != null;
    }

    /// Builds a compositor transform binding translating the thumb by {@code (dx, dy)} between states.
    public CompositionBinding thumbCompositionBinding(float dx, float dy, long nowNanos) {
        return thumbCompositionBinding(dx, dy, 1f, 1f, 0f, 0f, nowNanos);
    }

    /// Builds a compositor transform binding translating and uniformly scaling the thumb between states.
    public CompositionBinding thumbCompositionBinding(float dx, float dy, float fromScale, float toScale,
                                                      float pivotX, float pivotY, long nowNanos) {
        var active = thumbMotion.isActiveAt(nowNanos)
                ? thumbMotion
                : new ScalarMotion.Constant(thumbMotion.endpointValue());
        var tx = scaleMotion(active, 0f, dx);
        var ty = scaleMotion(active, 0f, dy);
        var scale = fromScale == toScale
                ? (fromScale == 1f ? ONE : new ScalarMotion.Constant(fromScale))
                : scaleMotion(active, fromScale, toScale - fromScale);
        return new CompositionBinding(new MotionTransformTrack(thumbSlot, tx, ty, scale, scale, ZERO, pivotX, pivotY), null);
    }

    /// Maps a normalized scalar trajectory onto an affine range {@code offset + factor * value}.
    private static ScalarMotion scaleMotion(ScalarMotion motion, float offset, float factor) {
        if (factor == 0f) return new ScalarMotion.Constant(offset);
        return switch (motion) {
            case ScalarMotion.Constant(float value) -> new ScalarMotion.Constant(offset + value * factor);
            case ScalarMotion.Tween(float f, float t, long st, long dur, var curve, var repeat, float tangent) ->
                    new ScalarMotion.Tween(offset + f * factor, offset + t * factor, st, dur, curve, repeat,
                            f == t ? tangent * factor : tangent);
            case ScalarMotion.Spring(float f, float t, float velocity, long st, var physics, long ignored) ->
                    new ScalarMotion.Spring(offset + f * factor, offset + t * factor, velocity * factor, st, physics);
            case ScalarMotion.Keyframes keyframes -> {
                var stops = new ArrayList<ScalarMotion.Keyframe>(keyframes.stops().size());
                for (var stop : keyframes.stops()) {
                    stops.add(new ScalarMotion.Keyframe(stop.fraction(), offset + stop.value() * factor,
                            stop.curveToNext()));
                }
                yield new ScalarMotion.Keyframes(stops, keyframes.startTimeNanos(), keyframes.durationNanos(),
                        keyframes.repeat());
            }
        };
    }

    /// Normalized thumb position available to replacement skins.
    public float thumbPosition() {
        return usesIndependentComposition() ? thumbMotion.sample(runtime().deadlines().nowNanos()) : position;
    }

    /// Stops requesting frames once the target is reached or when offloaded to composition.
    @Override public boolean isActive() {
        return !usesIndependentComposition() && position != target;
    }

    /// Retargets from the presented position without jumping.
    @Override public void tick(long time) {
        if (start == Long.MIN_VALUE) start = time;
        float previous = position;
        var tween = theme().motion().tween();
        float t = tween.durationNanos() == 0 ? 1 : Math.clamp((time - start) / (float) tween.durationNanos(), 0, 1);
        position = t == 1 ? target : from + (target - from) * tween.easing().apply(t);
        if (position != previous) runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
    }

    /// Proposes one state transition.
    @Override void activate(@Nullable PartId part) {
        boolean next = !checked();
        if (local != null) local.set(next);
        change.accept(next);
    }

    /// Inline indicator and label.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ToggleSwitch>, IndependentCompositionSkin {
        /// Shaped label for the active font chain.
        private @Nullable TextLayoutResult text;

        /// Aligns the indicator and label along the writing axis.
        @Override public LayoutMetrics measure(ToggleSwitch c, LayoutContext cx, BoxConstraints limits) {
            text = c.labelLayout(c.label, ControlSize.M);
            return c.preferred(limits, 32 + (c.label.isEmpty() ? 0 : 8 + c.advance(text)), c.theme().height(ControlSize.M));
        }

        /// Highlights the indicator independently of the caption.
        @Override public void paint(ToggleSwitch c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean pressed = !disabled && c.state(PseudoState.PRESSED);
            boolean hover = !disabled && c.state(PseudoState.HOVERED);
            var active = disabled ? p.textDisabled() : pressed ? p.accentActive()
                    : hover ? p.accentHover() : p.accent();
            var inactive = disabled ? p.surfaceSubtle() : pressed ? p.textSecondary()
                    : hover ? p.textSecondary() : p.borderStrong();
            var slot = c.slot(box, 0, 32, 18);
            var track = c.partShape(TRACK, RoundedRect.of(slot.x(), slot.y(), slot.width(), slot.height(), 9));
            canvas.fillRoundedRect(track, c.partBrush(TRACK, c.checked() ? active : inactive));
            c.strokePart(TRACK, canvas, track, c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST && disabled,
                    p.border());
            if (c.skin() != this || !c.usesIndependentComposition()) {
                var center = c.slot(box, 2 + 14 * c.position, 14, 14);
                c.paintPartCircle(THUMB, canvas, center,
                        c.checked() ? p.onAccent() : disabled ? p.surfaceActive() : p.surface(), 0, p.border(), null);
            }
            var labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
            canvas.withClip(box, clip -> c.text(clip, box, 40, text, labelInk));
            c.ring(canvas, slot, 9, null);
        }

        /// Lifts the sliding thumb onto an independent compositor transform layer.
        @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                ToggleSwitch c, Rect bounds, float scale, long nowNanos) {
            if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            var local = new Rect(0, 0, bounds.width(), bounds.height());
            var startRect = c.slot(local, 2, 14, 14);
            var endRect = c.slot(local, 16, 14, 14);
            var fill = c.checked() ? p.onAccent() : disabled ? p.surfaceActive() : p.surface();
            var border = p.border();
            return List.of(new CompositionSubLayer(1,
                    canvas -> c.paintPartCircle(THUMB, canvas, startRect, fill, 0, border, null),
                    c.thumbCompositionBinding(endRect.x() - startRect.x(), endRect.y() - startRect.y(), nowNanos)));
        }
    }
}
