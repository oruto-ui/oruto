package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.PointerLockCapability;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.*;

import java.util.function.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;

/// Locale-aware numeric editor. Drafts are committed on Enter, stepping or focus loss.
@NotNullByDefault
public final class NumberFieldWidget extends Component implements org.glavo.oruto.core.focus.FocusEditable {
    /// Horizontal text inset matching {@code TextInputSkin.INSET}.
    private static final float INPUT_INSET = 8f;
    /// Fine-precision multiplier applied while holding {@code Shift} during drag scrubbing.
    private static final BigDecimal SHIFT_FACTOR = new BigDecimal("0.1");
    /// Mouse drag activation threshold in logical pixels.
    private static final float MOUSE_TOUCH_SLOP = 4f;
    /// Touch drag activation threshold in logical pixels.
    private static final float TOUCH_TOUCH_SLOP = 8f;

    /// Drag-scrub gesture phase.
    @NotNullByDefault
    private enum ScrubState {
        /// No drag scrub gesture is active.
        IDLE,
        /// Pointer is pressed on the field surface awaiting travel past touch slop.
        PENDING,
        /// Horizontal drag scrubbing is actively adjusting the value.
        SCRUBBING
    }

    @Override public boolean supportsEditMode(@Nullable PartId part) {
        return part == null && !SkinDrawing.isEffectivelyDisabled(this) && !locked.peek();
    }

    @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part) || delta == 0) return supportsEditMode(part);
        commit(delta);
        return true;
    }

    /// Accumulates fractional rotary detents in {@link NumberFieldStepMode#CURSOR_DIGIT} mode and steps exact digits.
    @Override public boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) {
        if (!supportsEditMode(part)) return false;
        if (stepMode != NumberFieldStepMode.CURSOR_DIGIT) {
            return false;
        }
        int whole = (int) deltaDetents;
        float frac = deltaDetents - whole;
        if (frac != 0f) {
            rotaryRemainder += frac;
            int extra = (int) rotaryRemainder;
            if (extra != 0) {
                rotaryRemainder -= extra;
                whole += extra;
            }
        }
        if (whole != 0) {
            commit(whole);
        }
        return true;
    }
    private final ReadableDoubleSignal source;
    private final @Nullable DoubleSignal local;
    private final Signal<@Nullable String> draft = Signal.of(null);
    private DoubleConsumer change;
    private double min = -Double.MAX_VALUE;
    private double max = Double.MAX_VALUE;
    private double step = 1;
    private int minDigits;
    private int maxDigits = -1;
    /// Optional fixed zero-padded integer digit count, or zero when disabled.
    private int fixedIntegerDigits;
    /// Optional fixed zero-padded fraction digit count when {@link #fixedIntegerDigits} is positive.
    private int fixedFractionDigits = -1;
    private String unit = "";
    private ControlSize size = ControlSize.M;
    private final Signal<Boolean> locked = Signal.of(false);
    private ReadableBooleanSignal invalid = Signal.ofBoolean(false);
    private boolean evaluateExpressions = true;
    /// Controls whether mouse-wheel events modify this field while unfocused.
    private WheelFocusPolicy wheelFocusPolicy = WheelFocusPolicy.STRONG_FOCUS;
    /// Active stepping strategy (`FIXED`, `ADAPTIVE_DECADE`, or `CURSOR_DIGIT`).
    private NumberFieldStepMode stepMode = NumberFieldStepMode.FIXED;
    /// Active decimal exponent (`10^digitExponent`) selected in {@link NumberFieldStepMode#CURSOR_DIGIT} mode.
    private int digitExponent;
    /// Tracks whether {@link #digitExponent} has been explicitly chosen by user or API.
    private boolean digitExponentExplicit;
    /// Residual fractional rotary encoder detents awaiting a full integer step.
    private float rotaryRemainder;
    /// Spin-button placement mode inside the trailing accessory area.
    private NumberFieldSpinMode spinMode = NumberFieldSpinMode.INLINE;
    /// Enables Blender-style horizontal drag scrubbing on the non-button field surface.
    private boolean dragScrub;
    /// Explicit sensitivity in units per logical pixel, or {@code Double.NaN} for automatic sizing.
    private double dragSensitivity = Double.NaN;
    /// Requests {@link PointerLockCapability} during drag scrubbing when enabled.
    private boolean dragPointerLock = true;
    /// Renders a theme-tinted proportional fill bar behind the value text when bounds are finite.
    private boolean showRangeFill;
    /// Optional callback invoked once when a drag scrub commits a changed value.
    private @Nullable DoubleConsumer onDragCommit;
    /// Current drag-scrub state machine phase.
    private ScrubState scrubState = ScrubState.IDLE;
    /// Pointer id owning the active pending/scrub gesture, or {@code -1}.
    private int scrubPointerId = -1;
    /// Pointer anchor X coordinate recorded at {@link PointerAction#DOWN}.
    private float scrubAnchorX;
    /// Previous logical pointer X coordinate for unlocked relative deltas.
    private float scrubLastX;
    /// Drag activation slop selected for the active pointer device class.
    private float scrubTouchSlop = MOUSE_TOUCH_SLOP;
    /// Field value captured when the pointer went down for rollback on cancel.
    private double preDragValue;
    /// Un-snapped high-precision accumulator preventing mid-drag jumps when toggling {@code Shift}.
    private BigDecimal scrubAccumulator = BigDecimal.ZERO;
    /// Active pointer-lock capability acquired for the current scrub session.
    private @Nullable PointerLockCapability activePointerLock;
    /// Whether pointer lock is currently confirmed active during scrubbing.
    private boolean scrubPointerLocked;
    /// Requests re-anchoring unlocked {@link #scrubLastX} after mid-drag pointer-lock revocation.
    private boolean scrubNeedsAnchorReset;
    /// Escape-cancel subscription active only while {@link #scrubState} is {@link ScrubState#SCRUBBING}.
    private @Nullable Subscription scrubEscapeSubscription;
    /// Whether the active scrub session modified the field value relative to {@link #preDragValue}.
    private boolean scrubChanged;
    private @Nullable TextFieldWidget field;

    private NumberFieldWidget(double initial, @Nullable ReadableDoubleSignal external, DoubleConsumer listener) {
        if (!Double.isFinite(initial)) throw new IllegalArgumentException("Non-finite value");
        local = external == null ? Signal.ofDouble(initial) : null;
        source = external == null ? java.util.Objects.requireNonNull(local) : external;
        change = java.util.Objects.requireNonNull(listener, "listener");
        onKey(EventPhase.CAPTURING, this::key);
        onPointer(EventPhase.CAPTURING, this::pointer);
        // Captured scrub MOVE/UP/CANCEL/secondary-DOWN samples route AT_TARGET directly to this widget.
        onPointer(EventPhase.AT_TARGET, this::pointer);
        onFocusOut(event -> {
            var next = event.relatedTarget();
            for (@Nullable Widget w = next == null ? null : next.widget(); w != null; w = w.parent()) {
                if (w == this) return;
            }
            releaseScrubResources();
            if (isMounted()) commit(0);
        });
        focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, java.util.List.of(
                org.glavo.oruto.core.focus.GamepadHint.of(org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, "Adjust")));
    }

    public static NumberFieldWidget of(double initial) { return new NumberFieldWidget(initial, null, ignored -> {}); }
    /// Creates a controlled number field bound directly to an unboxed {@link ReadableDoubleSignal}.
    public static NumberFieldWidget controlled(ReadableDoubleSignal source, DoubleConsumer change) {
        java.util.Objects.requireNonNull(source, "source");
        return new NumberFieldWidget(source.peek(), source, change);
    }
    public static NumberFieldWidget controlled(ReadableSignal<Double> source, Consumer<Double> change) {
        java.util.Objects.requireNonNull(source, "source");
        java.util.Objects.requireNonNull(change, "change");
        return new NumberFieldWidget(source.peek(), new ReadableDoubleSignal() {
            @Override public double get() { return source.get(); }
            @Override public double peek() { return source.peek(); }
        }, change::accept);
    }

    public NumberFieldWidget min(double value) { return range(value, max); }
    public NumberFieldWidget max(double value) { return range(min, value); }
    public NumberFieldWidget range(double lower, double upper) {
        checkMutation();
        if (!Double.isFinite(lower) || !Double.isFinite(upper) || lower > upper)
            throw new IllegalArgumentException("Invalid bounds");
        min = lower;
        max = upper;
        clampDigitExponent();
        return this;
    }
    public NumberFieldWidget step(double value) {
        checkMutation();
        if (!Double.isFinite(value) || value <= 0) throw new IllegalArgumentException("Invalid step");
        step = value;
        if (!digitExponentExplicit) {
            digitExponent = defaultDigitExponent();
        }
        clampDigitExponent();
        return this;
    }
    public NumberFieldWidget fractionDigits(int lower, int upper) {
        checkMutation();
        if (lower < 0 || upper < lower || upper > 340) throw new IllegalArgumentException("Invalid precision");
        minDigits = lower;
        maxDigits = upper;
        if (fixedIntegerDigits > 0) {
            fixedFractionDigits = upper;
        }
        clampDigitExponent();
        return this;
    }

    /// Configures zero-padded fixed digit columns (for example {@code 0025.500}) to prevent layout jitter.
    public NumberFieldWidget fixedWidthDigits(int integerDigits, int fractionDigits) {
        checkMutation();
        if (integerDigits < 1 || fractionDigits < 0 || integerDigits + fractionDigits > 340) {
            throw new IllegalArgumentException("Invalid fixed width digits");
        }
        fixedIntegerDigits = integerDigits;
        fixedFractionDigits = fractionDigits;
        minDigits = fractionDigits;
        maxDigits = fractionDigits;
        clampDigitExponent();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the configured fixed integer digit count, or {@code 0} when disabled.
    public int fixedIntegerDigits() {
        return fixedIntegerDigits;
    }

    /// Returns the configured fixed fraction digit count, or {@code -1} when disabled.
    public int fixedFractionDigits() {
        return fixedFractionDigits;
    }
    public NumberFieldWidget suffix(String value) { checkBeforeMount(); unit = value; return this; }
    public NumberFieldWidget size(ControlSize value) { checkBeforeMount(); size = value; return this; }
    public NumberFieldWidget readOnly(boolean value) {
        checkMutation();
        locked.set(value);
        if (field != null) field.readOnly(value);
        return this;
    }
    public NumberFieldWidget invalid(boolean value) { return invalid(Signal.ofBoolean(value)); }
    /// Binds unboxed reactive validation state.
    public NumberFieldWidget invalid(ReadableBooleanSignal signal) {
        checkMutation();
        invalid = java.util.Objects.requireNonNull(signal, "signal");
        if (field != null) field.invalid(invalid);
        return this;
    }
    public NumberFieldWidget invalid(ReadableSignal<Boolean> signal) {
        java.util.Objects.requireNonNull(signal, "signal");
        return invalid(new ReadableBooleanSignal() {
            @Override public boolean get() { return signal.get(); }
            @Override public boolean peek() { return signal.peek(); }
        });
    }
    /// Enables or disables safe arithmetic expression evaluation (`+ - * / ( )`) on commit.
    public NumberFieldWidget evaluateExpressions(boolean enabled) {
        checkMutation();
        evaluateExpressions = enabled;
        return this;
    }

    /// Reports whether safe arithmetic expression evaluation is enabled.
    public boolean evaluatesExpressions() {
        return evaluateExpressions;
    }

    /// Configures whether mouse-wheel events adjust this field while unfocused (default {@link WheelFocusPolicy#STRONG_FOCUS}).
    public NumberFieldWidget wheelFocusPolicy(WheelFocusPolicy policy) {
        checkMutation();
        wheelFocusPolicy = java.util.Objects.requireNonNull(policy, "policy");
        return this;
    }

    /// Returns the active mouse-wheel focus policy.
    public WheelFocusPolicy wheelFocusPolicy() {
        return wheelFocusPolicy;
    }

    /// Enables or disables decimal-decade adaptive step sizing (Qt `AdaptiveDecimalStepType`).
    public NumberFieldWidget adaptiveStep(boolean enabled) {
        return stepMode(enabled ? NumberFieldStepMode.ADAPTIVE_DECADE : NumberFieldStepMode.FIXED);
    }

    /// Reports whether decimal-decade adaptive step sizing is enabled.
    public boolean isAdaptiveStep() {
        return stepMode == NumberFieldStepMode.ADAPTIVE_DECADE;
    }

    /// Configures the stepping mode ({@code FIXED}, {@code ADAPTIVE_DECADE}, or {@code CURSOR_DIGIT}).
    public NumberFieldWidget stepMode(NumberFieldStepMode mode) {
        checkMutation();
        stepMode = java.util.Objects.requireNonNull(mode, "mode");
        rotaryRemainder = 0f;
        if (mode == NumberFieldStepMode.CURSOR_DIGIT && !digitExponentExplicit) {
            digitExponent = defaultDigitExponent();
        }
        clampDigitExponent();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the active stepping mode.
    public NumberFieldStepMode stepMode() {
        return stepMode;
    }

    /// Returns the active decimal digit exponent ({@code 10^digitExponent}) used in {@link NumberFieldStepMode#CURSOR_DIGIT} mode.
    public int digitExponent() {
        clampDigitExponent();
        return digitExponent;
    }

    /// Sets the active decimal digit exponent, clamped strictly to valid integer and fraction digit columns.
    public NumberFieldWidget digitExponent(int exponent) {
        checkMutation();
        digitExponentExplicit = true;
        int clamped = Math.clamp(exponent, minDigitExponent(), maxDigitExponent());
        if (clamped != digitExponent) {
            digitExponent = clamped;
            rotaryRemainder = 0f;
            if (field != null) field.input().markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Computes the default exponent from {@link #step} (rounded {@code log10(step)}, defaulting to {@code 0}).
    private int defaultDigitExponent() {
        if (step <= 0.0 || !Double.isFinite(step)) return 0;
        return Math.clamp((int) Math.round(Math.log10(step)), minDigitExponent(), maxDigitExponent());
    }

    /// Returns the lowest selectable decimal exponent (negative fraction places).
    private int minDigitExponent() {
        if (fixedFractionDigits >= 0) return -fixedFractionDigits;
        return -precision();
    }

    /// Returns the highest selectable decimal exponent across fixed columns, bounds, or current magnitude.
    private int maxDigitExponent() {
        if (fixedIntegerDigits > 0) return fixedIntegerDigits - 1;
        double boundAbs = Math.max(Math.abs(min), Math.abs(max));
        if (Double.isFinite(boundAbs) && boundAbs < 1e15) {
            int digits = integerDigitCount(boundAbs);
            return Math.max(0, digits - 1);
        }
        double valAbs = Math.abs(value());
        int valDigits = integerDigitCount(valAbs);
        return Math.max(0, Math.min(15, Math.max(valDigits - 1, digitExponent)));
    }

    /// Returns the number of base-10 integer digits needed for {@code absValue}.
    private static int integerDigitCount(double absValue) {
        if (!(absValue >= 1.0)) return 1;
        return (int) Math.floor(Math.log10(absValue)) + 1;
    }

    /// Clamps {@link #digitExponent} into {@code [minDigitExponent(), maxDigitExponent()]}.
    private void clampDigitExponent() {
        digitExponent = Math.clamp(digitExponent, minDigitExponent(), maxDigitExponent());
    }

    /// Configures spin-button placement mode (`INLINE`, `COMPACT`, or `HIDDEN`). Must be set before mounting.
    public NumberFieldWidget spinMode(NumberFieldSpinMode mode) {
        checkBeforeMount();
        spinMode = java.util.Objects.requireNonNull(mode, "mode");
        return this;
    }

    /// Returns the configured spin-button placement mode.
    public NumberFieldSpinMode spinMode() {
        return spinMode;
    }

    /// Enables or disables Blender-style horizontal drag scrubbing on the non-button field surface.
    public NumberFieldWidget dragScrub(boolean enabled) {
        checkMutation();
        dragScrub = enabled;
        if (!enabled && scrubState != ScrubState.IDLE) {
            releaseScrubResources();
        }
        return this;
    }

    /// Reports whether horizontal drag scrubbing is enabled.
    public boolean isDragScrub() {
        return dragScrub;
    }

    /// Sets horizontal drag sensitivity in value units per logical pixel.
    public NumberFieldWidget dragSensitivity(double unitsPerLogicalPx) {
        checkMutation();
        if (!Double.isFinite(unitsPerLogicalPx) || unitsPerLogicalPx <= 0.0) {
            throw new IllegalArgumentException("Invalid drag sensitivity");
        }
        dragSensitivity = unitsPerLogicalPx;
        return this;
    }

    /// Returns the effective drag sensitivity in value units per logical pixel.
    public double resolvedDragSensitivity() {
        if (Double.isFinite(dragSensitivity) && dragSensitivity > 0.0) {
            return dragSensitivity;
        }
        if (hasFiniteRange()) {
            return (max - min) / 200.0;
        }
        return step;
    }

    /// Enables or disables {@link PointerLockCapability} requests while drag scrubbing (default {@code true}).
    public NumberFieldWidget dragPointerLock(boolean enabled) {
        checkMutation();
        dragPointerLock = enabled;
        return this;
    }

    /// Reports whether pointer lock is requested during drag scrubbing.
    public boolean isDragPointerLock() {
        return dragPointerLock;
    }

    /// Enables or disables the proportional bounded range fill bar rendered behind the value text.
    public NumberFieldWidget showRangeFill(boolean enabled) {
        checkMutation();
        showRangeFill = enabled;
        if (field != null) {
            field.backgroundOverlay(enabled ? this::paintRangeFill : null);
            field.markDirty(DirtyDomain.PAINT);
        }
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Reports whether bounded range fill bar rendering is enabled.
    public boolean showsRangeFill() {
        return showRangeFill;
    }

    /// Sets or clears the callback invoked once when a drag scrub commits a changed value.
    public NumberFieldWidget onDragCommit(@Nullable DoubleConsumer listener) {
        checkMutation();
        onDragCommit = listener;
        return this;
    }

    /// Reports whether this field has explicit finite {@code min} and {@code max} bounds with {@code max > min}.
    public boolean hasFiniteRange() {
        double span = max - min;
        return Double.isFinite(min) && Double.isFinite(max) && max > min && Double.isFinite(span) && span > 0.0;
    }

    /// Returns the normalized bounded value fraction clamped strictly to {@code [0, 1]} (or {@code 0} if unbounded).
    public double rangeFillFraction() {
        if (!hasFiniteRange()) return 0.0;
        return Math.clamp((value() - min) / (max - min), 0.0, 1.0);
    }

    /// Reports whether a horizontal drag scrub gesture is actively adjusting the value.
    public boolean isScrubbing() {
        return scrubState == ScrubState.SCRUBBING;
    }

    /// Reports horizontal resize cursor feedback while actively scrubbing.
    @Override protected CursorShape pointerCursor(CursorShape fallback) {
        return scrubState == ScrubState.SCRUBBING ? CursorShape.RESIZE_EW : fallback;
    }

    /// Computes the effective step magnitude for {@code currentValue} when stepping by {@code steps}.
    private BigDecimal effectiveStep(double currentValue, int steps) {
        if (stepMode == NumberFieldStepMode.CURSOR_DIGIT) {
            clampDigitExponent();
            return BigDecimal.ONE.scaleByPowerOfTen(digitExponent);
        }
        if (stepMode != NumberFieldStepMode.ADAPTIVE_DECADE || steps == 0) return BigDecimal.valueOf(step);
        double absVal = Math.abs(currentValue);
        if (absVal == 0.0) return BigDecimal.valueOf(step);
        boolean movingAway = (currentValue >= 0.0 && steps > 0) || (currentValue <= 0.0 && steps < 0);
        double eps = 1e-12;
        double probe = movingAway ? (absVal + eps) : Math.max(absVal - eps, eps);
        int exponent = (int) Math.floor(Math.log10(probe)) - 1;
        double decadeStep = Math.pow(10.0, exponent);
        return BigDecimal.valueOf(Math.max(step, decadeStep));
    }

    /// Handles mouse-wheel stepping, horizontal drag scrubbing, and direct digit selection.
    private void pointer(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        if (event.action() == PointerAction.SCROLL && event.scrollDeltaY() != 0f) {
            if (locked.peek() || SkinDrawing.isEffectivelyDisabled(this)) return;
            if (wheelFocusPolicy == WheelFocusPolicy.STRONG_FOCUS
                    && (pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask()) == 0) {
                return;
            }
            int direction = event.scrollDeltaY() > 0f ? 1 : -1;
            commit(direction);
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (scrubState != ScrubState.IDLE) {
            handleScrubPointer(cx);
            return;
        }
        if (dragScrub && event.action() == PointerAction.DOWN && event.button() <= 1
                && !locked.peek() && !SkinDrawing.isEffectivelyDisabled(this)
                && draft.peek() == null && field != null && isScrubSurfaceTarget(cx.target())) {
            beginPendingScrub(event);
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (event.action() == PointerAction.DOWN && event.button() <= 1
                && stepMode == NumberFieldStepMode.CURSOR_DIGIT
                && draft.peek() == null && field != null && cx.target() == field.input()) {
            selectDigitAtPointer(cx.localX());
        }
    }

    /// Returns whether {@code target} belongs to the non-button field surface eligible for drag scrubbing.
    private boolean isScrubSurfaceTarget(Widget target) {
        if (field == null) return false;
        for (@Nullable Widget w = target; w != null; w = w.parent()) {
            if (w instanceof ActionButtonWidget || w instanceof CompactSpinButton) return false;
            if (w == field || w == this) return true;
        }
        return false;
    }

    /// Records the pointer anchor and defers focus/selection until drag slop or release decides intent.
    private void beginPendingScrub(PointerEvent event) {
        scrubState = ScrubState.PENDING;
        scrubPointerId = event.pointerId();
        scrubAnchorX = event.x();
        scrubLastX = event.x();
        scrubTouchSlop = event.kind() == PointerKind.TOUCH ? TOUCH_TOUCH_SLOP : MOUSE_TOUCH_SLOP;
        preDragValue = value();
        scrubAccumulator = BigDecimal.valueOf(preDragValue);
        scrubChanged = false;
        scrubNeedsAnchorReset = false;
        runtime().inputDispatcher().setPointerCapture(
                event.pointerId(), this, null, PointerCaptureMode.INTERRUPTIBLE);
    }

    /// Processes move, cancel, secondary-click rollback, and release events for an active drag scrub.
    private void handleScrubPointer(RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        var action = event.action();
        // Right-click during active scrubbing immediately rolls back and skips onDragCommit.
        if (action == PointerAction.DOWN && event.button() == 2 && scrubState == ScrubState.SCRUBBING) {
            cancelScrub();
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (event.pointerId() != scrubPointerId) return;
        if (action == PointerAction.CANCEL) {
            if (scrubState == ScrubState.SCRUBBING) cancelScrub();
            else releaseScrubResources();
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (action == PointerAction.MOVE) {
            if (scrubState == ScrubState.PENDING) {
                float totalDx = (event.relativeDeltaX() != 0f && event.x() == scrubAnchorX)
                        ? event.relativeDeltaX()
                        : (event.x() - scrubAnchorX);
                if (Math.abs(totalDx) >= scrubTouchSlop) {
                    enterScrubbing(totalDx, event);
                }
            } else if (scrubState == ScrubState.SCRUBBING) {
                float dx;
                if (scrubNeedsAnchorReset) {
                    scrubNeedsAnchorReset = false;
                    dx = event.relativeDeltaX();
                } else if (scrubPointerLocked) {
                    dx = event.relativeDeltaX();
                } else if (event.relativeDeltaX() != 0f && event.x() == scrubLastX) {
                    dx = event.relativeDeltaX();
                } else {
                    dx = event.x() - scrubLastX;
                }
                scrubLastX = event.x();
                applyScrubDelta(dx, event.modifiersMask());
            }
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (action == PointerAction.UP && event.button() <= 1) {
            if (scrubState == ScrubState.PENDING) {
                releaseScrubResources();
                focusFieldAfterClick(cx);
            } else if (scrubState == ScrubState.SCRUBBING) {
                commitScrub();
            }
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Transitions from pending press to active horizontal scrubbing with optional pointer lock.
    private void enterScrubbing(float initialDx, PointerEvent event) {
        scrubState = ScrubState.SCRUBBING;
        scrubLastX = event.x();
        if (field != null) {
            int caret = field.input().selectionEndUTF16();
            field.input().select(caret, caret);
            field.markDirty(DirtyDomain.PAINT);
        }
        scrubEscapeSubscription = runtime().inputDispatcher().subscribeEscapeCancel(mountScope(), () -> {
            if (scrubState == ScrubState.SCRUBBING) {
                cancelScrub();
                return true;
            }
            return false;
        });
        if (dragPointerLock) {
            @Nullable PointerLockCapability cap = environment().get(Environment.POINTER_LOCK);
            if (cap != null) {
                activePointerLock = cap;
                cap.setPointerLockListener(locked -> {
                    if (scrubState != ScrubState.SCRUBBING) return;
                    if (!locked && scrubPointerLocked) {
                        scrubPointerLocked = false;
                        scrubNeedsAnchorReset = true;
                    } else if (locked) {
                        scrubPointerLocked = true;
                    }
                });
                try {
                    boolean accepted = cap.setPointerLocked(true);
                    if (accepted && scrubState == ScrubState.SCRUBBING && activePointerLock == cap) {
                        scrubPointerLocked = true;
                    } else {
                        cap.setPointerLockListener(null);
                        activePointerLock = null;
                        scrubPointerLocked = false;
                    }
                } catch (RuntimeException ignored) {
                    cap.setPointerLockListener(null);
                    activePointerLock = null;
                    scrubPointerLocked = false;
                }
            }
        }
        markDirty(DirtyDomain.PAINT);
        applyScrubDelta(initialDx, event.modifiersMask());
    }

    /// Applies an incremental horizontal drag delta with {@code Shift} precision and {@code Ctrl}/{@code Meta} snap.
    private void applyScrubDelta(float dx, int modifiersMask) {
        if (dx == 0f && (modifiersMask & (KeyEvent.CTRL | KeyEvent.META)) == 0) return;
        double sens = resolvedDragSensitivity();
        BigDecimal delta = BigDecimal.valueOf(dx).multiply(BigDecimal.valueOf(sens));
        if ((modifiersMask & KeyEvent.SHIFT) != 0) {
            delta = delta.multiply(SHIFT_FACTOR);
        }
        scrubAccumulator = scrubAccumulator.add(delta);
        BigDecimal minBd = BigDecimal.valueOf(min);
        BigDecimal maxBd = BigDecimal.valueOf(max);
        if (scrubAccumulator.compareTo(minBd) < 0) scrubAccumulator = minBd;
        if (scrubAccumulator.compareTo(maxBd) > 0) scrubAccumulator = maxBd;

        double next;
        if ((modifiersMask & (KeyEvent.CTRL | KeyEvent.META)) != 0) {
            BigDecimal stepBd = BigDecimal.valueOf(step);
            BigDecimal snapUnit = stepBd.compareTo(BigDecimal.ONE) < 0 ? stepBd.multiply(BigDecimal.TEN) : stepBd;
            BigDecimal snapped = scrubAccumulator.divide(snapUnit, 0, RoundingMode.HALF_UP).multiply(snapUnit);
            if (snapped.compareTo(minBd) < 0) snapped = minBd;
            if (snapped.compareTo(maxBd) > 0) snapped = maxBd;
            next = snapped.doubleValue();
        } else {
            int sensScale = BigDecimal.valueOf(sens).stripTrailingZeros().scale();
            int targetScale = Math.clamp(Math.max(precision(), Math.max(0, sensScale) + 1), 0, 10);
            next = scrubAccumulator.setScale(targetScale, RoundingMode.HALF_UP).doubleValue();
        }
        next = Math.clamp(next, min, max);
        if (next != source.peek()) {
            scrubChanged = true;
            if (local != null) local.set(next);
            change.accept(next);
            markDirty(DirtyDomain.PAINT);
            if (field != null && showRangeFill) field.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Commits the active scrub session, releasing lock/capture and invoking {@link #onDragCommit} once if changed.
    private void commitScrub() {
        double finalValue = value();
        boolean changed = scrubChanged || finalValue != preDragValue;
        releaseScrubResources();
        if (changed && onDragCommit != null) {
            onDragCommit.accept(finalValue);
        }
    }

    /// Rolls back to {@link #preDragValue}, fires {@code onChange}, releases resources, and skips {@link #onDragCommit}.
    private void cancelScrub() {
        double restoreValue = preDragValue;
        boolean shouldRestore = scrubChanged || value() != restoreValue;
        releaseScrubResources();
        if (shouldRestore) {
            if (local != null) local.set(restoreValue);
            change.accept(restoreValue);
            markDirty(DirtyDomain.PAINT);
            if (field != null && showRangeFill) field.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Releases escape subscriptions, pointer lock, and pointer capture without committing or rolling back.
    private void releaseScrubResources() {
        if (scrubEscapeSubscription != null) {
            var sub = scrubEscapeSubscription;
            scrubEscapeSubscription = null;
            sub.close();
        }
        if (activePointerLock != null) {
            var cap = activePointerLock;
            activePointerLock = null;
            scrubPointerLocked = false;
            try {
                cap.setPointerLockListener(null);
                cap.setPointerLocked(false);
            } catch (RuntimeException ignored) {
                // Best-effort unlock during teardown or unsupported host revocation.
            }
        }
        scrubPointerLocked = false;
        scrubNeedsAnchorReset = false;
        if (scrubPointerId >= 0) {
            int pid = scrubPointerId;
            scrubPointerId = -1;
            if (isMounted()) {
                runtime().inputDispatcher().releasePointerCapture(pid);
            }
        }
        if (scrubState != ScrubState.IDLE) {
            scrubState = ScrubState.IDLE;
            markDirty(DirtyDomain.PAINT);
            if (field != null && showRangeFill) field.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Focuses the inner text editor and selects all text (or the clicked digit in {@code CURSOR_DIGIT} mode).
    private void focusFieldAfterClick(RoutedEventContext<PointerEvent> cx) {
        if (field == null) return;
        focusManager().requestFocus(new FocusTarget(field.input()), FocusOrigin.POINTER);
        if (stepMode == NumberFieldStepMode.CURSOR_DIGIT && draft.peek() == null) {
            @Nullable var inputBounds = field.input().boundsInRoot();
            float localX = inputBounds != null ? (cx.logicalX() - inputBounds.x()) : cx.localX();
            selectDigitAtPointer(localX);
        } else {
            field.input().select(0, field.input().text().length());
        }
    }

    /// Selects the digit exponent whose glyph rectangle is closest to {@code localX} inside {@link #field}.
    private void selectDigitAtPointer(float localX) {
        if (field == null) return;
        @Nullable TextLayoutResult layout = field.input().lastLayoutResult();
        if (layout == null) return;
        String text = field.input().text();
        if (text.isEmpty()) return;
        char decSep = DecimalFormatSymbols.getInstance(environment().get(Environment.LOCALE)).getDecimalSeparator();
        float xInLayout = localX - INPUT_INSET;
        @Nullable Integer bestExp = null;
        float bestDist = Float.POSITIVE_INFINITY;
        int sepIdx = text.indexOf(decSep);
        if (sepIdx < 0) sepIdx = text.length();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isDigit(ch)) continue;
            int exp = exponentOfDigitIndex(text, i, sepIdx);
            var rects = layout.selectionRects(i, i + 1);
            if (rects.isEmpty()) continue;
            var r = rects.getFirst();
            float dist;
            if (xInLayout >= r.x() && xInLayout <= r.maxX()) {
                dist = 0f;
            } else {
                dist = Math.min(Math.abs(xInLayout - r.x()), Math.abs(xInLayout - r.maxX()));
            }
            if (dist < bestDist) {
                bestDist = dist;
                bestExp = exp;
            }
        }
        if (bestExp != null) {
            digitExponent(bestExp);
        }
    }

    /// Computes the decimal place exponent of the digit at {@code index} relative to {@code sepIdx}.
    private static int exponentOfDigitIndex(String text, int index, int sepIdx) {
        if (index < sepIdx) {
            int digitsRight = 0;
            for (int i = index + 1; i < sepIdx; i++) {
                if (Character.isDigit(text.charAt(i))) digitsRight++;
            }
            return digitsRight;
        }
        int digitsAfter = 0;
        for (int i = sepIdx + 1; i <= index; i++) {
            if (Character.isDigit(text.charAt(i))) digitsAfter++;
        }
        return -digitsAfter;
    }

    /// Finds the UTF-16 {@code [start, end)} span for {@code exponent} in {@code text}, or {@code null} if absent.
    static int @Nullable [] digitRangeInDisplay(String text, int exponent, char decimalSep) {
        int sepIdx = text.indexOf(decimalSep);
        if (sepIdx < 0) sepIdx = text.length();
        if (exponent >= 0) {
            int seen = 0;
            for (int i = sepIdx - 1; i >= 0; i--) {
                if (Character.isDigit(text.charAt(i))) {
                    if (seen == exponent) return new int[]{i, i + 1};
                    seen++;
                }
            }
            return null;
        }
        int target = -exponent;
        int seen = 0;
        for (int i = sepIdx + 1; i < text.length(); i++) {
            if (Character.isDigit(text.charAt(i))) {
                seen++;
                if (seen == target) return new int[]{i, i + 1};
            }
        }
        return null;
    }

    /// Replaces the primitive value change listener.
    public NumberFieldWidget onChange(DoubleConsumer listener) {
        checkMutation();
        change = java.util.Objects.requireNonNull(listener, "listener");
        return this;
    }
    public double value() { return Math.clamp(source.peek(), min, max); }

    /// Returns the editor while mounted.
    public TextInput input() { return java.util.Objects.requireNonNull(field).input(); }

    private int precision() {
        return maxDigits >= 0 ? maxDigits : Math.max(0, BigDecimal.valueOf(step).stripTrailingZeros().scale());
    }

    private String display() {
        var editing = draft.get();
        if (editing != null) return editing;
        double clamped = Math.clamp(source.get(), min, max);
        var locale = environment().get(Environment.LOCALE);
        if (fixedIntegerDigits > 0 && fixedFractionDigits >= 0) {
            var symbols = DecimalFormatSymbols.getInstance(locale);
            BigDecimal bd = BigDecimal.valueOf(clamped).setScale(fixedFractionDigits, RoundingMode.HALF_UP);
            boolean neg = bd.signum() < 0;
            String plain = bd.abs().toPlainString();
            int dot = plain.indexOf('.');
            String intPart = dot >= 0 ? plain.substring(0, dot) : plain;
            String fracPart = dot >= 0 ? plain.substring(dot + 1) : "";
            var sb = new StringBuilder(fixedIntegerDigits + fixedFractionDigits + 2);
            if (neg) sb.append(symbols.getMinusSign());
            for (int i = intPart.length(); i < fixedIntegerDigits; i++) sb.append('0');
            sb.append(intPart);
            if (fixedFractionDigits > 0) {
                sb.append(symbols.getDecimalSeparator());
                sb.append(fracPart);
                for (int i = fracPart.length(); i < fixedFractionDigits; i++) sb.append('0');
            }
            return sb.toString();
        }
        var format = NumberFormat.getNumberInstance(locale);
        format.setGroupingUsed(false);
        format.setMinimumFractionDigits(minDigits);
        format.setMaximumFractionDigits(precision());
        return format.format(clamped);
    }

    private void commit(int steps) {
        var editing = draft.peek();
        if (editing == null && steps == 0 || locked.peek() || SkinDrawing.isEffectivelyDisabled(this)) return;
        var number = BigDecimal.valueOf(value());
        if (editing != null) {
            var symbols = DecimalFormatSymbols.getInstance(environment().get(Environment.LOCALE));
            String raw = editing.replace("\u061c", "").replace("\u200e", "").strip();
            if (!unit.isEmpty() && raw.endsWith(unit)) raw = raw.substring(0, raw.length() - unit.length()).strip();
            raw = raw.replace(symbols.getDecimalSeparator(), '.').replace(symbols.getMinusSign(), '-').replace('−', '-');
            try {
                if (raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) throw new NumberFormatException();
                if (evaluateExpressions && ArithmeticExpressionParser.looksLikeExpression(raw)) {
                    @Nullable BigDecimal evaluated = ArithmeticExpressionParser.evaluate(raw);
                    if (evaluated == null) throw new NumberFormatException();
                    number = evaluated;
                } else {
                    number = new BigDecimal(raw);
                }
            } catch (NumberFormatException ignored) {
                if (evaluateExpressions) {
                    @Nullable BigDecimal evaluated = ArithmeticExpressionParser.evaluate(raw);
                    if (evaluated != null) {
                        number = evaluated;
                    } else {
                        draft.set(null);
                        if (steps == 0) return;
                    }
                } else {
                    draft.set(null);
                    if (steps == 0) return;
                }
            }
        }
        var stepAmount = effectiveStep(number.doubleValue(), steps);
        BigDecimal nextBd = number.add(stepAmount.multiply(BigDecimal.valueOf(steps)));
        int targetScale = Math.max(precision(), Math.max(0, stepAmount.stripTrailingZeros().scale()));
        BigDecimal minBd = BigDecimal.valueOf(min);
        BigDecimal maxBd = BigDecimal.valueOf(max);
        if (nextBd.compareTo(minBd) < 0) nextBd = minBd;
        if (nextBd.compareTo(maxBd) > 0) nextBd = maxBd;
        double next = nextBd.setScale(targetScale, RoundingMode.HALF_UP).doubleValue();
        next = Math.clamp(next, min, max);
        if (next != source.peek()) {
            if (local != null) local.set(next);
            change.accept(next);
        }
        draft.set(null);
    }

    private void key(RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        if (scrubState == ScrubState.SCRUBBING && event.action() == KeyAction.DOWN
                && event.physicalKey() == PhysicalKey.ESCAPE) {
            cancelScrub();
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (cx.target() != input() || input().hasPreedit() || !input().acceptsEdits()
                || event.action() == KeyAction.UP) return;
        if (stepMode == NumberFieldStepMode.CURSOR_DIGIT && draft.peek() == null) {
            if (event.physicalKey() == PhysicalKey.LEFT) {
                digitExponent(digitExponent + 1);
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            if (event.physicalKey() == PhysicalKey.RIGHT) {
                digitExponent(digitExponent - 1);
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
        }
        int jump = (event.modifiersMask() & KeyEvent.SHIFT) != 0 ? 10 : 1;
        int steps = switch (event.physicalKey()) {
            case UP -> jump;
            case DOWN -> -jump;
            case PAGE_UP -> 10;
            case PAGE_DOWN -> -10;
            default -> 0;
        };
        if (steps != 0) {
            commit(steps);
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    private void stepFromButton(TextFieldWidget editor, int direction) {
        commit(direction);
        if (focusManager().currentFocus() == null) {
            focusManager().requestFocus(
                    new org.glavo.oruto.core.focus.FocusTarget(editor.input()),
                    org.glavo.oruto.core.focus.FocusOrigin.POINTER);
        }
    }

    private Widget stepper(TextFieldWidget editor, int direction) {
        boolean up = direction > 0;
        return SwitchWidget.of(Signal.computed(() -> locked.get() || (up ? source.get() >= max : source.get() <= min)),
                disabled -> {
                    var btn = ActionButtonWidget.of("", () -> stepFromButton(editor, direction))
                            .controlStyle(ControlStyle.QUIET)
                            .size(ControlSize.S)
                            .leadingIcon(up ? StandardIcon.PLUS : StandardIcon.MINUS)
                            .disabled(disabled);
                    btn.semanticName(up ? "Increment" : "Decrement");
                    btn.focusPolicy(org.glavo.oruto.core.focus.FocusPolicy.KEYBOARD_ONLY);
                    return btn;
                });
    }

    private Widget compactStepper(TextFieldWidget editor, int direction) {
        boolean up = direction > 0;
        return SwitchWidget.of(Signal.computed(() -> locked.get() || (up ? source.get() >= max : source.get() <= min)),
                disabled -> new CompactSpinButton(
                        up ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                        up ? "Increment" : "Decrement",
                        () -> stepFromButton(editor, direction),
                        disabled));
    }

    /// Compact stacked chevron stepper button matching WinUI 3 `NumberBox` compact placement.
    @NotNullByDefault
    private static final class CompactSpinButton extends FormControl<CompactSpinButton> {
        /// Chevron glyph (`CHEVRON_UP` or `CHEVRON_DOWN`).
        private final StandardIcon icon;
        /// Step invocation callback.
        private final Runnable action;

        CompactSpinButton(StandardIcon icon, String accessibleName, Runnable action, boolean disabled) {
            super(new SpinSkin());
            this.icon = icon;
            this.action = action;
            semanticName(accessibleName);
            focusPolicy(org.glavo.oruto.core.focus.FocusPolicy.KEYBOARD_ONLY);
            disabled(disabled);
        }

        @Override public org.glavo.oruto.core.semantics.SemanticRole semanticRole() {
            return org.glavo.oruto.core.semantics.SemanticRole.BUTTON;
        }

        @Override void activate(@Nullable PartId part) {
            if (!isEffectivelyDisabled()) action.run();
        }

        @Override public boolean hasDynamicHitGeometry() { return false; }
    }

    /// Compact `22x14` chevron skin for {@link CompactSpinButton}.
    @NotNullByDefault
    private static final class SpinSkin implements ControlSkin<CompactSpinButton> {
        @Override public LayoutMetrics measure(CompactSpinButton c, LayoutContext cx, BoxConstraints limits) {
            return SkinDrawing.measureBox(c, limits, 22f, 14f);
        }

        @Override public void paint(CompactSpinButton c, org.glavo.oruto.scene.Canvas canvas,
                                      org.glavo.oruto.base.geometry.Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
            boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
            if (hovered || pressed) {
                canvas.fillRoundedRect(SkinDrawing.rounded(box, 3f),
                        org.glavo.oruto.scene.Brush.solid(pressed ? p.surfaceActive() : p.surfaceHover()));
            }
            var ink = disabled ? p.textDisabled() : p.textSecondary();
            float edge = Math.min(10f, Math.min(box.width(), box.height()) - 2f);
            var iconRect = new org.glavo.oruto.base.geometry.Rect(
                    box.centerX() - edge * 0.5f, box.centerY() - edge * 0.5f, edge, edge);
            org.glavo.oruto.widgets.icon.VectorIcons.paint(canvas, c.icon, iconRect, ink, 1.4f);
            DefaultSkinDrawing.focus(c, canvas, box, box, 3f, null);
        }
    }

    /// Paints the active digit capsule and crisp accent underline in {@link NumberFieldStepMode#CURSOR_DIGIT} mode.
    private void paintActiveDigit(TextInput input, Canvas canvas, Rect localBounds) {
        if (stepMode != NumberFieldStepMode.CURSOR_DIGIT || draft.peek() != null
                || locked.peek() || SkinDrawing.isEffectivelyDisabled(this)) {
            return;
        }
        boolean focused = (input.pseudoStateMask() & (PseudoState.FOCUSED.mask() | PseudoState.EDITED.mask())) != 0
                || (pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask()) != 0;
        if (!focused) return;
        @Nullable TextLayoutResult layout = input.lastLayoutResult();
        if (layout == null || layout.writingMode().isVertical()) return;
        String text = input.text();
        char decSep = DecimalFormatSymbols.getInstance(environment().get(Environment.LOCALE)).getDecimalSeparator();
        int @Nullable [] range = digitRangeInDisplay(text, digitExponent(), decSep);
        if (range == null) return;
        var rects = layout.selectionRects(range[0], range[1]);
        if (rects.isEmpty()) return;
        var r = rects.getFirst();
        float top = (localBounds.height() - layout.extent().height()) * 0.5f;
        var digitRect = new Rect(INPUT_INSET + r.x(), top + r.y(), Math.max(4f, r.width()), r.height());
        Color accent = Theme.from(environment()).palette().accent();
        Color capsule = Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), accent.alpha() * 0.16f);
        canvas.fillRoundedRect(SkinDrawing.rounded(digitRect.outset(1f, 0.5f), 2f), Brush.solid(capsule));
        canvas.fillRect(new Rect(digitRect.x(), digitRect.maxY() - 1f, digitRect.width(), 2f), Brush.solid(accent));
    }

    /// Paints the subtle theme-tinted proportional fill bar behind the value text for bounded fields.
    private void paintRangeFill(Canvas canvas, Rect localArea) {
        if (!showRangeFill || !hasFiniteRange() || localArea.isEmpty()) return;
        float frac = (float) rangeFillFraction();
        if (frac <= 0f) return;
        float fillW = localArea.width() * frac;
        Color accent = Theme.from(environment()).palette().accent();
        float alphaScale = scrubState == ScrubState.SCRUBBING ? 0.24f : 0.14f;
        Color tint = Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), accent.alpha() * alphaScale);
        canvas.fillRect(new Rect(localArea.x(), localArea.y(), fillW, localArea.height()), Brush.solid(tint));
        if (frac < 1f) {
            Color edge = Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), accent.alpha() * 0.45f);
            canvas.fillRect(new Rect(localArea.x() + fillW - 1.5f, localArea.y(), 1.5f, localArea.height()),
                    Brush.solid(edge));
        }
    }

    @Override protected void onUnmount() {
        releaseScrubResources();
        super.onUnmount();
    }

    @Override protected Widget build(BuildContext cx) {
        mountScope().onDispose(this::releaseScrubResources);
        mountScope().effect(() -> {
            if (!showRangeFill) return;
            source.get();
            if (field != null) field.markDirty(DirtyDomain.PAINT);
        });
        var editor = TextFieldWidget.controlled(Signal.computed(this::display), draft::set)
                .inputMode(IMEInputMode.NUMERIC).size(size).invalid(invalid).readOnly(locked.peek())
                .onSubmit(() -> commit(0));
        field = editor;
        if (showRangeFill) editor.backgroundOverlay(this::paintRangeFill);
        editor.input().focusEditable(this);
        editor.input().addOverlayPainter((canvas, bounds) -> paintActiveDigit(editor.input(), canvas, bounds));
        if (semanticName() != null) editor.input().semanticName(semanticName());
        var suffix = FormFieldWidget.caption(environment(), () -> unit);
        suffix.style(s -> s.fontSize(12).bind(StyleKey.FOREGROUND,
                () -> Theme.from(environment()).palette().textSecondary()));
        Widget accessory = switch (spinMode) {
            case INLINE -> FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(suffix, stepper(editor, -1), stepper(editor, 1));
            case COMPACT -> FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(suffix, ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .gap(1f).children(compactStepper(editor, 1), compactStepper(editor, -1)));
            case HIDDEN -> suffix;
        };
        editor.accessory(accessory);
        return editor;
    }
}
