package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.theme.*;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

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

    /// Current thumb position.
    private float position;
    /// Presented value when the target last changed.
    private float from;
    /// End of the current transition.
    private float target;
    /// Timestamp of the first frame.
    private long start;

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
        position = target = checked() ? 1 : 0;
        watchPseudoState(PseudoState.CHECKED, () -> {
            float next = source.get() ? 1 : 0;
            if (next != target) {
                from = position;
                target = next;
                start = Long.MIN_VALUE;
                if (environment().get(Environment.REDUCED_MOTION)
                        || theme().motion().tween().durationNanos() == 0) position = target;
            }
            return next != 0;
        });
        runtime().addTicker(mountScope(), this);
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }

    /// Normalized thumb position available to replacement skins.
    public float thumbPosition() {
        return position;
    }

    /// Stops requesting frames once the target is reached.
    @Override public boolean isActive() {
        return position != target;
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
    private static final class Skin implements ControlSkin<ToggleSwitch> {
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
            var center = c.slot(box, 2 + 14 * c.position, 14, 14);
            c.paintPartCircle(THUMB, canvas, center,
                    c.checked() ? p.onAccent() : disabled ? p.surfaceActive() : p.surface(), 0, p.border(), null);
            var labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
            canvas.withClip(box, clip -> c.text(clip, box, 40, text, labelInk));
            c.ring(canvas, slot, 9, null);
        }
    }
}
