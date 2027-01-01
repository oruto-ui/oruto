package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Binary setting with a reversible thumb transition.
@NotNullByDefault
public final class ToggleSwitchWidget extends FormControl<ToggleSwitchWidget> implements FrameTicker {
    /// Track supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH and CORNER_RADII.
    public static final PartId TRACK = PartId.of("Track");
    /// Thumb supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH, and SHADOW.
    public static final PartId THUMB = PartId.of("Thumb");
    /// Label supports FOREGROUND.
    public static final PartId LABEL = PartId.of("Label");

    /// Optional skin contract supplying exact inline thumb travel distance for drag gestures.
    @NotNullByDefault
    public interface TrackGeometry {
        /// Logical pixel travel distance between the unchecked (`0`) and checked (`1`) thumb centers.
        float thumbTravel(ToggleSwitchWidget control);
    }

    /// Logical inline pointer movement required before a press becomes a thumb drag.
    private static final float DRAG_THRESHOLD = 3f;
    /// Crisp elastic spring used for post-drag snap-back and settle transitions.
    private static final CompositionSpring DRAG_SPRING = new CompositionSpring(560f, 40f, 1f, 0.001f);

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
    /// Whether the pointer is actively dragging the thumb.
    private boolean dragging;
    /// Normalized `[0, 1]` thumb position while dragging.
    private float dragPosition;
    /// Active spring trajectory for fallback skins after drag release.
    private @Nullable ScalarMotion.Spring fallbackSpring;
    /// Release velocity carried by {@link #fallbackSpring}.
    private float fallbackVelocity;

    /// Creates a locally owned choice.
    public ToggleSwitchWidget(String label, boolean initial) {
        super(new ToggleBehavior(), new Skin());
        this.label = Objects.requireNonNull(label);
        local = Signal.ofBoolean(initial);
        source = local;
        semanticName(label);
    }

    /// Binds the source without writing to it.
    private ToggleSwitchWidget(String label, ReadableBooleanSignal source, Consumer<Boolean> listener) {
        super(new ToggleBehavior(), new Skin());
        this.label = Objects.requireNonNull(label);
        this.source = Objects.requireNonNull(source);
        local = null;
        change = Objects.requireNonNull(listener);
        semanticName(label);
    }

    /// Creates an initially unchecked choice.
    public static ToggleSwitchWidget of(String label) {
        return of(label, false);
    }

    /// Creates a locally owned choice.
    public static ToggleSwitchWidget of(String label, boolean initial) {
        return new ToggleSwitchWidget(label, initial);
    }

    /// Reports requested changes while the application retains ownership.
    public static ToggleSwitchWidget controlled(String label, ReadableBooleanSignal source, Consumer<Boolean> listener) {
        return new ToggleSwitchWidget(label, source, listener);
    }

    /// Installs the change callback.
    public ToggleSwitchWidget onChange(Consumer<Boolean> listener) {
        checkMutation();
        change = Objects.requireNonNull(listener);
        return this;
    }

    /// Current authoritative selection.
    public boolean checked() {
        return source.peek();
    }

    /// Whether the thumb is currently being dragged by a pointer.
    public boolean isDragging() {
        return dragging;
    }

    /// Visual checked state reflecting the live thumb position during a drag gesture.
    public boolean visualChecked() {
        return dragging ? dragPosition >= 0.5f : checked();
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
        dragging = false;
        fallbackSpring = null;
        position = target = checked() ? 1 : 0;
        thumbMotion = new ScalarMotion.Constant(target);
        watchPseudoState(PseudoState.CHECKED, () -> {
            boolean checkedNow = source.get();
            if (dragging) return checkedNow;
            float next = checkedNow ? 1 : 0;
            if (next != target) {
                long now = runtime().deadlines().nowNanos();
                from = thumbPosition();
                target = next;
                start = Long.MIN_VALUE;
                fallbackSpring = null;
                var tween = theme().motion().tween();
                @Nullable var curve = tween.easing().toCompositionCurve();
                if (!animationsEnabled() || tween.durationNanos() == 0) {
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

    /// Clears transient drag and spring state when retiring this mount.
    @Override protected void onUnmount() {
        dragging = false;
        fallbackSpring = null;
        if (behavior() instanceof ToggleBehavior tb) tb.armed = false;
        super.onUnmount();
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }

    /// Whether the active skin animates the thumb via {@code compositionSubLayers} without frame ticks.
    public boolean usesIndependentComposition() {
        return isMounted()
                && !dragging
                && (skin() instanceof Skin || skin() instanceof IndependentCompositionSkin)
                && theme().motion().tween().easing().toCompositionCurve() != null;
    }

    /// Returns the active normalized `[0, 1]` thumb trajectory at {@code nowNanos} for synchronized compositor tracks.
    public ScalarMotion thumbMotion(long nowNanos) {
        return thumbMotion.isActiveAt(nowNanos)
                ? thumbMotion
                : new ScalarMotion.Constant(thumbMotion.endpointValue());
    }

    /// Builds a compositor transform binding translating the thumb by {@code (dx, dy)} between states.
    public CompositionBinding thumbCompositionBinding(float dx, float dy, long nowNanos) {
        return thumbCompositionBinding(dx, dy, 1f, 1f, 0f, 0f, nowNanos);
    }

    /// Builds a compositor transform binding translating and uniformly scaling the thumb between states.
    public CompositionBinding thumbCompositionBinding(float dx, float dy, float fromScale, float toScale,
                                                      float pivotX, float pivotY, long nowNanos) {
        var active = thumbMotion(nowNanos);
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
        if (dragging) return dragPosition;
        return usesIndependentComposition() ? thumbMotion.sample(runtime().deadlines().nowNanos()) : position;
    }

    /// Stops requesting frames once the target is reached or when offloaded to composition.
    @Override public boolean isActive() {
        return !usesIndependentComposition() && !dragging && animationsEnabled()
                && (position != target || fallbackSpring != null);
    }

    /// Retargets from the presented position without jumping.
    @Override public void tick(long time) {
        if (start == Long.MIN_VALUE) start = time;
        float previous = position;
        @Nullable var activeSpring = fallbackSpring;
        if (activeSpring != null) {
            long elapsed = Math.max(0L, time - start);
            if (elapsed >= activeSpring.settlingDurationNanos()) {
                position = target;
                fallbackSpring = null;
            } else {
                position = activeSpring.physics().evaluatePosition(from, target, fallbackVelocity, elapsed * 1e-9);
            }
        } else {
            var tween = theme().motion().tween();
            float t = tween.durationNanos() == 0 ? 1 : Math.clamp((time - start) / (float) tween.durationNanos(), 0, 1);
            position = t == 1 ? target : from + (target - from) * tween.easing().apply(t);
        }
        if (position != previous) runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
    }

    /// Moves the thumb immediately during an active pointer drag.
    private void updateDrag(float nextPos) {
        dragPosition = nextPos;
        position = nextPos;
        thumbMotion = new ScalarMotion.Constant(nextPos);
        fallbackSpring = null;
        setPseudoState(PseudoState.PRESSED, true);
        markDirty(DirtyDomain.PAINT);
    }

    /// Commits a crossed-threshold drag if allowed and springs smoothly to the authoritative state.
    private void finishDrag(boolean commit, float releaseVelocity) {
        float releasePos = dragPosition;
        dragging = false;
        if (commit) {
            boolean intended = releasePos >= 0.5f;
            if (intended != checked()) {
                if (local != null) local.set(intended);
                change.accept(intended);
            }
        }
        boolean settledChecked = checked();
        float nextTarget = settledChecked ? 1f : 0f;
        target = nextTarget;
        from = releasePos;
        start = Long.MIN_VALUE;
        fallbackSpring = null;
        if (!animationsEnabled() || theme().motion().tween().durationNanos() == 0) {
            position = nextTarget;
            thumbMotion = new ScalarMotion.Constant(nextTarget);
        } else {
            long now = runtime().deadlines().nowNanos();
            float delta = nextTarget - releasePos;
            float initialVelocity = delta * releaseVelocity > 0f ? Math.clamp(releaseVelocity, -3f, 3f) : 0f;
            var spring = new ScalarMotion.Spring(releasePos, nextTarget, initialVelocity, now, DRAG_SPRING);
            thumbMotion = spring.settlingDurationNanos() == 0 ? new ScalarMotion.Constant(nextTarget) : spring;
            if (usesIndependentComposition()) {
                position = nextTarget;
            } else if (thumbMotion instanceof ScalarMotion.Spring activeSpring) {
                position = releasePos;
                fallbackSpring = activeSpring;
                fallbackVelocity = initialVelocity;
                runtime().notifyTickerActive();
            } else {
                position = nextTarget;
            }
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Proposes one state transition.
    @Override void activate(@Nullable PartId part) {
        boolean next = !checked();
        if (local != null) local.set(next);
        change.accept(next);
    }

    /// Supports both tap-to-toggle and continuous inline thumb dragging with elastic spring-back.
    @NotNullByDefault
    private static final class ToggleBehavior implements ControlBehavior<ToggleSwitchWidget> {
        /// Whether a primary pointer press is currently active.
        private boolean armed;
        /// Active captured pointer ID.
        private int pointer;
        /// Pointer-down local X coordinate.
        private float downLocalX;
        /// Pointer-down local Y coordinate.
        private float downLocalY;
        /// Normalized thumb position when the pointer pressed down.
        private float downPosition;
        /// Normalized thumb position at the previous velocity sample.
        private float lastPosition;
        /// Event timestamp of the previous velocity sample.
        private long lastTimeNanos;
        /// Estimated release velocity in normalized track units per second.
        private float velocity;

        /// Handles tap activation as well as inline drag tracking and release/cancel spring-back.
        @Override public void pointer(ToggleSwitchWidget c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.button() > 1 && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) {
                return;
            }
            if (event.action() == PointerAction.DOWN && !armed) {
                if (c.isEffectivelyDisabled()) return;
                c.runtime().focusManager().requestFocus(new FocusTarget(c), false);
                pointer = event.pointerId();
                downLocalX = cx.localX();
                downLocalY = cx.localY();
                downPosition = c.thumbPosition();
                lastPosition = downPosition;
                lastTimeNanos = event.timestampNanos();
                velocity = 0f;
                c.dragging = false;
                armed = true;
                c.runtime().inputDispatcher().setPointerCapture(pointer, c, null, PointerCaptureMode.INTERRUPTIBLE);
                c.setPseudoState(PseudoState.PRESSED, true);
            } else if (armed && pointer == event.pointerId() && event.action() == PointerAction.MOVE) {
                float dx = cx.localX() - downLocalX;
                float dy = cx.localY() - downLocalY;
                float inlineDelta = c.vertical() ? dy : c.isRtlHorizontal() ? -dx : dx;
                float crossDelta = c.vertical() ? dx : dy;
                if (!c.dragging) {
                    if (Math.abs(inlineDelta) >= DRAG_THRESHOLD && Math.abs(inlineDelta) >= Math.abs(crossDelta)) {
                        c.dragging = true;
                        c.runtime().inputDispatcher().setPointerCapture(pointer, c, null, PointerCaptureMode.EXCLUSIVE);
                    } else {
                        var hits = c.runtime().lastHitTestSnapshot();
                        boolean inside = hits != null && FormControl.isOverTarget(hits, event, c, null);
                        c.setPseudoState(PseudoState.PRESSED, inside);
                        return;
                    }
                }
                float travel = c.skin() instanceof TrackGeometry geometry
                        ? Math.max(1f, geometry.thumbTravel(c)) : 16f;
                float nextPos = Math.clamp(downPosition + inlineDelta / travel, 0f, 1f);
                long eventTime = event.timestampNanos();
                long dtNanos = eventTime - lastTimeNanos;
                if (dtNanos > 0) {
                    velocity = Math.clamp((nextPos - lastPosition) / (dtNanos * 1e-9f), -12f, 12f);
                    lastTimeNanos = eventTime;
                    lastPosition = nextPos;
                }
                c.updateDrag(nextPos);
                cx.preventDefault();
                cx.stopPropagation();
            } else if (armed && pointer == event.pointerId()
                    && (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL)) {
                armed = false;
                c.runtime().inputDispatcher().releasePointerCapture(pointer);
                c.setPseudoState(PseudoState.PRESSED, false);
                if (c.dragging) {
                    float releaseVelocity = event.timestampNanos() - lastTimeNanos > 80_000_000L ? 0f : velocity;
                    c.finishDrag(event.action() == PointerAction.UP, releaseVelocity);
                    cx.preventDefault();
                    cx.stopPropagation();
                } else if (event.action() == PointerAction.UP) {
                    var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                    if (FormControl.isOverTarget(hits, event, c, null)) c.activate(null);
                }
            }
        }

        /// Mirrors FormControl keyboard activation for Space and Enter.
        @Override public void key(ToggleSwitchWidget c, RoutedEventContext<KeyEvent> cx) {
            var event = cx.event();
            if (event.action() == KeyAction.UP) return;
            var key = event.physicalKey();
            if (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER) {
                if ((event.modifiersMask() & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) != 0) {
                    return;
                }
                if (event.action() == KeyAction.DOWN) c.activate(cx.targetPartId());
                cx.preventDefault();
            }
        }

        /// Uses the same toggle action for assistive technologies.
        @Override public boolean perform(ToggleSwitchWidget c, @Nullable PartId part, SemanticAction action,
                                         @Nullable Object value) {
            if (action != SemanticAction.CLICK || (part != null && c.isPartDisabled(part))) return false;
            c.activate(part);
            return true;
        }
    }

    /// Binary switch with a bordered off state and an animated round thumb.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ToggleSwitchWidget>, IndependentCompositionSkin, TrackGeometry {
        /// Label retained until the next measure.
        private @Nullable TextLayoutResult caption;

        /// Exact thumb travel between unchecked and checked positions.
        @Override public float thumbTravel(ToggleSwitchWidget control) { return 16f; }

        /// Reserves the entire track and focus halo before the caption.
        @Override public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
            caption = SkinDrawing.label(c, c.label, ControlSize.M, 400);
            return SkinDrawing.measureBox(c, limits, c.label.isEmpty() ? 42 : 46 + SkinDrawing.advance(c, caption, c.label),
                    Math.max(26, c.theme().height(ControlSize.M)));
        }

        /// Moves the thumb along the logical inline axis.
        @Override public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean on = c.visualChecked();
            var off = disabled ? p.textDisabled() : c.hasPseudoState(PseudoState.HOVERED) ? p.textPrimary() : p.borderStrong();
            var track = SkinDrawing.slot(c, box, 4, 34, 18);
            var shape = c.partShape(TRACK, SkinDrawing.rounded(track, 9));
            canvas.fillRoundedRect(shape, c.partBrush(TRACK, on ? DefaultSkinDrawing.accent(c) : p.surfaceSubtle()));
            c.paintPartBorder(TRACK, canvas, shape, on ? 0 : 2, off);
            if (c.skin() != this || !c.usesIndependentComposition()) {
                float position = c.thumbPosition();
                float radius = 6 + position;
                var thumb = SkinDrawing.slot(c, track, 9 - radius + position * 16, 2 * radius, 2 * radius);
                c.paintPartCircle(THUMB, canvas, thumb,
                        on ? disabled ? p.surface() : p.onAccent() : off, 0, p.border(), null);
            }
            var labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
            canvas.withClip(box, clip -> SkinDrawing.text(c, clip, box, 46, caption, labelInk));
            DefaultSkinDrawing.focus(c, canvas, box, track, 9, null);
        }

        /// Lifts the sliding, growing thumb onto an independent compositor transform layer.
        @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                ToggleSwitchWidget c, Rect bounds, float scale, long nowNanos) {
            if (bounds.isEmpty() || !c.usesIndependentComposition()) return List.of();
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            var off = disabled ? p.textDisabled() : c.hasPseudoState(PseudoState.HOVERED) ? p.textPrimary() : p.borderStrong();
            var local = new Rect(0, 0, bounds.width(), bounds.height());
            var track = SkinDrawing.slot(c, local, 4, 34, 18);
            var startThumb = SkinDrawing.slot(c, track, 2, 14, 14);
            var endThumb = SkinDrawing.slot(c, track, 18, 14, 14);
            float pivotX = bounds.x() + startThumb.centerX();
            float pivotY = bounds.y() + startThumb.centerY();
            var fill = c.visualChecked() ? (disabled ? p.surface() : p.onAccent()) : off;
            var border = p.border();
            return List.of(new CompositionSubLayer(1,
                    canvas -> c.paintPartCircle(THUMB, canvas, startThumb, fill, 0, border, null),
                    c.thumbCompositionBinding(endThumb.x() - startThumb.x(), endThumb.y() - startThumb.y(),
                            6f / 7f, 1f, pivotX, pivotY, nowNanos)));
        }
    }
}
