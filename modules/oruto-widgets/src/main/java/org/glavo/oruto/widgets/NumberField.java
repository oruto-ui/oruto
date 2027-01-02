package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link NumberFieldWidget}.
@NotNullByDefault
public final class NumberField extends AbstractWidgetSpec<NumberField> {
    /// Initial value for uncontrolled fields.
    private final double initial;
    /// Optional external unboxed reactive value source.
    private final @Nullable ReadableDoubleSignal doubleSource;
    /// Optional external boxed reactive value source.
    private final @Nullable ReadableSignal<Double> boxedSource;
    /// Change callback.
    private final @Nullable Consumer<Double> onChange;
    /// Optional bounds.
    private final @Nullable Double min, max;
    /// Optional step.
    private final @Nullable Double step;
    /// Optional stepping mode.
    private final @Nullable NumberFieldStepMode stepMode;
    /// Optional fixed-width zero-padded integer digit count.
    private final @Nullable Integer fixedIntegerDigits;
    /// Optional fixed-width fraction digit count.
    private final @Nullable Integer fixedFractionDigits;
    /// Optional expression evaluation flag.
    private final @Nullable Boolean evaluateExpressions;
    /// Optional fraction digit bounds.
    private final @Nullable Integer minDigits, maxDigits;
    /// Optional unit suffix.
    private final @Nullable String suffix;
    /// Optional size.
    private final @Nullable ControlSize size;
    /// Optional read-only flag.
    private final @Nullable Boolean readOnly;
    /// Optional invalid state signal.
    private final @Nullable ReadableBooleanSignal invalid;
    /// Optional wheel focus policy.
    private final @Nullable WheelFocusPolicy wheelFocusPolicy;
    /// Optional spin-button placement mode.
    private final @Nullable NumberFieldSpinMode spinMode;
    /// Optional horizontal drag-scrubbing flag.
    private final @Nullable Boolean dragScrub;
    /// Optional drag-scrubbing sensitivity in value units per logical pixel.
    private final @Nullable Double dragSensitivity;
    /// Optional pointer-lock preference while drag scrubbing.
    private final @Nullable Boolean dragPointerLock;
    /// Optional bounded range fill-bar display flag.
    private final @Nullable Boolean showRangeFill;
    /// Optional callback invoked once after a successful drag scrub commits a changed value.
    private final @Nullable DoubleConsumer onDragCommit;

    /// Full immutable constructor.
    private NumberField(
            WidgetModifiers modifiers,
            double initial,
            @Nullable ReadableDoubleSignal doubleSource,
            @Nullable ReadableSignal<Double> boxedSource,
            @Nullable Consumer<Double> onChange,
            @Nullable Double min,
            @Nullable Double max,
            @Nullable Double step,
            @Nullable NumberFieldStepMode stepMode,
            @Nullable Integer fixedIntegerDigits,
            @Nullable Integer fixedFractionDigits,
            @Nullable Boolean evaluateExpressions,
            @Nullable Integer minDigits,
            @Nullable Integer maxDigits,
            @Nullable String suffix,
            @Nullable ControlSize size,
            @Nullable Boolean readOnly,
            @Nullable ReadableBooleanSignal invalid,
            @Nullable WheelFocusPolicy wheelFocusPolicy,
            @Nullable NumberFieldSpinMode spinMode,
            @Nullable Boolean dragScrub,
            @Nullable Double dragSensitivity,
            @Nullable Boolean dragPointerLock,
            @Nullable Boolean showRangeFill,
            @Nullable DoubleConsumer onDragCommit
    ) {
        super(modifiers);
        this.initial = initial;
        this.doubleSource = doubleSource;
        this.boxedSource = boxedSource;
        this.onChange = onChange;
        this.min = min;
        this.max = max;
        this.step = step;
        this.stepMode = stepMode;
        this.fixedIntegerDigits = fixedIntegerDigits;
        this.fixedFractionDigits = fixedFractionDigits;
        this.evaluateExpressions = evaluateExpressions;
        this.minDigits = minDigits;
        this.maxDigits = maxDigits;
        this.suffix = suffix;
        this.size = size;
        this.readOnly = readOnly;
        this.invalid = invalid;
        this.wheelFocusPolicy = wheelFocusPolicy;
        this.spinMode = spinMode;
        this.dragScrub = dragScrub;
        this.dragSensitivity = dragSensitivity;
        this.dragPointerLock = dragPointerLock;
        this.showRangeFill = showRangeFill;
        this.onDragCommit = onDragCommit;
    }

    /// Creates an uncontrolled number field spec.
    public static NumberField of(double initial) {
        return new NumberField(WidgetModifiers.EMPTY, initial, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    /// Creates a controlled number field spec backed by an unboxed {@link ReadableDoubleSignal}.
    public static NumberField controlled(ReadableDoubleSignal source, DoubleConsumer onChange) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(onChange, "onChange");
        return new NumberField(WidgetModifiers.EMPTY, 0, source, null, onChange::accept,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    /// Creates a controlled number field spec backed by a boxed {@link ReadableSignal}.
    public static NumberField controlled(ReadableSignal<Double> source, Consumer<Double> onChange) {
        return new NumberField(WidgetModifiers.EMPTY, 0, null, Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected NumberField withModifiers(WidgetModifiers next) {
        return new NumberField(next, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy attaching a primitive change listener.
    public NumberField onChange(DoubleConsumer listener) {
        Objects.requireNonNull(listener, "listener");
        return new NumberField(modifiers, initial, doubleSource, boxedSource, listener::accept,
                min, max, step, stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions,
                minDigits, maxDigits, suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy restricting values to {@code [min, max]}.
    public NumberField range(double min, double max) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting the step increment.
    public NumberField step(double step) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy enabling or disabling adaptive decimal stepping.
    public NumberField adaptiveStep(boolean enabled) {
        return stepMode(enabled ? NumberFieldStepMode.ADAPTIVE_DECADE : NumberFieldStepMode.FIXED);
    }

    /// Returns a copy selecting the stepping mode ({@code FIXED}, {@code ADAPTIVE_DECADE}, or {@code CURSOR_DIGIT}).
    public NumberField stepMode(NumberFieldStepMode mode) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                Objects.requireNonNull(mode, "mode"), fixedIntegerDigits, fixedFractionDigits, evaluateExpressions,
                minDigits, maxDigits, suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy enabling zero-padded fixed digit columns (for example {@code 0025.500}).
    public NumberField fixedWidthDigits(int integerDigits, int fractionDigits) {
        if (integerDigits < 1 || fractionDigits < 0 || integerDigits + fractionDigits > 340) {
            throw new IllegalArgumentException("Invalid fixed width digits");
        }
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, integerDigits, fractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy enabling or disabling safe arithmetic expression evaluation.
    public NumberField evaluateExpressions(boolean enabled) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, enabled, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting fraction digit bounds.
    public NumberField fractionDigits(int minDigits, int maxDigits) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting the unit suffix.
    public NumberField suffix(String suffix) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                Objects.requireNonNull(suffix, "suffix"), size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting control size.
    public NumberField size(ControlSize size) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, Objects.requireNonNull(size, "size"), readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy toggling read-only mode.
    public NumberField readOnly(boolean enabled) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, enabled, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting static invalid state.
    public NumberField invalid(boolean value) {
        return invalid(Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public NumberField invalid(ReadableBooleanSignal signal) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, Objects.requireNonNull(signal, "signal"), wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting mouse-wheel focus policy.
    public NumberField wheelFocusPolicy(WheelFocusPolicy policy) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, Objects.requireNonNull(policy, "policy"), spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting the spin-button placement mode (`INLINE`, `COMPACT`, or `HIDDEN`).
    public NumberField spinMode(NumberFieldSpinMode mode) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, Objects.requireNonNull(mode, "mode"),
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy enabling or disabling Blender-style horizontal drag scrubbing on the field surface.
    public NumberField dragScrub(boolean enabled) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                enabled, dragSensitivity, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy setting drag-scrubbing sensitivity in value units per logical pixel.
    public NumberField dragSensitivity(double unitsPerLogicalPx) {
        if (!Double.isFinite(unitsPerLogicalPx) || unitsPerLogicalPx <= 0.0) {
            throw new IllegalArgumentException("Invalid drag sensitivity");
        }
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, unitsPerLogicalPx, dragPointerLock, showRangeFill, onDragCommit);
    }

    /// Returns a copy enabling or disabling pointer lock during drag scrubbing.
    public NumberField dragPointerLock(boolean enabled) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, enabled, showRangeFill, onDragCommit);
    }

    /// Returns a copy enabling or disabling the bounded proportional range fill bar behind the value text.
    public NumberField showRangeFill(boolean enabled) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, enabled, onDragCommit);
    }

    /// Returns a copy attaching a callback invoked once when a drag scrub commits a changed value.
    public NumberField onDragCommit(@Nullable DoubleConsumer listener) {
        return new NumberField(modifiers, initial, doubleSource, boxedSource, onChange, min, max, step,
                stepMode, fixedIntegerDigits, fixedFractionDigits, evaluateExpressions, minDigits, maxDigits,
                suffix, size, readOnly, invalid, wheelFocusPolicy, spinMode,
                dragScrub, dragSensitivity, dragPointerLock, showRangeFill, listener);
    }

    @Override
    protected Widget createWidget() {
        NumberFieldWidget field;
        if (doubleSource != null) {
            field = NumberFieldWidget.controlled(doubleSource, Objects.requireNonNull(onChange)::accept);
        } else if (boxedSource != null) {
            field = NumberFieldWidget.controlled(boxedSource, Objects.requireNonNull(onChange));
        } else {
            field = NumberFieldWidget.of(initial);
            if (onChange != null) field.onChange(onChange::accept);
        }
        if (min != null && max != null) field.range(min, max);
        if (step != null) field.step(step);
        if (stepMode != null) field.stepMode(stepMode);
        if (evaluateExpressions != null) field.evaluateExpressions(evaluateExpressions);
        if (minDigits != null && maxDigits != null) field.fractionDigits(minDigits, maxDigits);
        if (fixedIntegerDigits != null && fixedFractionDigits != null) {
            field.fixedWidthDigits(fixedIntegerDigits, fixedFractionDigits);
        }
        if (suffix != null) field.suffix(suffix);
        if (size != null) field.size(size);
        if (readOnly != null) field.readOnly(readOnly);
        if (invalid != null) field.invalid(invalid);
        if (wheelFocusPolicy != null) field.wheelFocusPolicy(wheelFocusPolicy);
        if (spinMode != null) field.spinMode(spinMode);
        if (dragScrub != null) field.dragScrub(dragScrub);
        if (dragSensitivity != null) field.dragSensitivity(dragSensitivity);
        if (dragPointerLock != null) field.dragPointerLock(dragPointerLock);
        if (showRangeFill != null) field.showRangeFill(showRangeFill);
        if (onDragCommit != null) field.onDragCommit(onDragCommit);
        return field;
    }
}
