package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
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
    /// Optional external reactive value source.
    private final @Nullable ReadableSignal<Double> source;
    /// Change callback.
    private final @Nullable Consumer<Double> onChange;
    /// Optional bounds.
    private final @Nullable Double min, max;
    /// Optional step.
    private final @Nullable Double step;
    /// Optional adaptive step flag.
    private final @Nullable Boolean adaptiveStep;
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
    /// Optional wheel focus policy.
    private final @Nullable WheelFocusPolicy wheelFocusPolicy;

    /// Full immutable constructor.
    private NumberField(
            WidgetModifiers modifiers,
            double initial,
            @Nullable ReadableSignal<Double> source,
            @Nullable Consumer<Double> onChange,
            @Nullable Double min,
            @Nullable Double max,
            @Nullable Double step,
            @Nullable Boolean adaptiveStep,
            @Nullable Boolean evaluateExpressions,
            @Nullable Integer minDigits,
            @Nullable Integer maxDigits,
            @Nullable String suffix,
            @Nullable ControlSize size,
            @Nullable Boolean readOnly,
            @Nullable WheelFocusPolicy wheelFocusPolicy
    ) {
        super(modifiers);
        this.initial = initial;
        this.source = source;
        this.onChange = onChange;
        this.min = min;
        this.max = max;
        this.step = step;
        this.adaptiveStep = adaptiveStep;
        this.evaluateExpressions = evaluateExpressions;
        this.minDigits = minDigits;
        this.maxDigits = maxDigits;
        this.suffix = suffix;
        this.size = size;
        this.readOnly = readOnly;
        this.wheelFocusPolicy = wheelFocusPolicy;
    }

    /// Creates an uncontrolled number field spec.
    public static NumberField of(double initial) {
        return new NumberField(WidgetModifiers.EMPTY, initial, null, null,
                null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled number field spec.
    public static NumberField controlled(ReadableSignal<Double> source, Consumer<Double> onChange) {
        return new NumberField(WidgetModifiers.EMPTY, 0, Objects.requireNonNull(source, "source"),
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null, null, null, null,
                null, null, null, null);
    }

    @Override
    protected NumberField withModifiers(WidgetModifiers next) {
        return new NumberField(next, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, suffix, size, readOnly, wheelFocusPolicy);
    }

    /// Returns a copy restricting values to {@code [min, max]}.
    public NumberField range(double min, double max) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, suffix, size, readOnly, wheelFocusPolicy);
    }

    /// Returns a copy setting the step increment.
    public NumberField step(double step) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, suffix, size, readOnly, wheelFocusPolicy);
    }

    /// Returns a copy enabling or disabling adaptive decimal stepping.
    public NumberField adaptiveStep(boolean enabled) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, enabled,
                evaluateExpressions, minDigits, maxDigits, suffix, size, readOnly, wheelFocusPolicy);
    }

    /// Returns a copy enabling or disabling safe arithmetic expression evaluation.
    public NumberField evaluateExpressions(boolean enabled) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                enabled, minDigits, maxDigits, suffix, size, readOnly, wheelFocusPolicy);
    }

    /// Returns a copy setting fraction digit bounds.
    public NumberField fractionDigits(int minDigits, int maxDigits) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, suffix, size, readOnly, wheelFocusPolicy);
    }

    /// Returns a copy setting the unit suffix.
    public NumberField suffix(String suffix) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, Objects.requireNonNull(suffix, "suffix"),
                size, readOnly, wheelFocusPolicy);
    }

    /// Returns a copy setting control size.
    public NumberField size(ControlSize size) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, suffix, Objects.requireNonNull(size, "size"),
                readOnly, wheelFocusPolicy);
    }

    /// Returns a copy toggling read-only mode.
    public NumberField readOnly(boolean enabled) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, suffix, size, enabled, wheelFocusPolicy);
    }

    /// Returns a copy setting mouse-wheel focus policy.
    public NumberField wheelFocusPolicy(WheelFocusPolicy policy) {
        return new NumberField(modifiers, initial, source, onChange, min, max, step, adaptiveStep,
                evaluateExpressions, minDigits, maxDigits, suffix, size, readOnly,
                Objects.requireNonNull(policy, "policy"));
    }

    @Override
    protected Widget createWidget() {
        var field = source != null
                ? NumberFieldWidget.controlled(source, Objects.requireNonNull(onChange))
                : NumberFieldWidget.of(initial);
        if (min != null && max != null) field.range(min, max);
        if (step != null) field.step(step);
        if (adaptiveStep != null) field.adaptiveStep(adaptiveStep);
        if (evaluateExpressions != null) field.evaluateExpressions(evaluateExpressions);
        if (minDigits != null && maxDigits != null) field.fractionDigits(minDigits, maxDigits);
        if (suffix != null) field.suffix(suffix);
        if (size != null) field.size(size);
        if (readOnly != null) field.readOnly(readOnly);
        if (wheelFocusPolicy != null) field.wheelFocusPolicy(wheelFocusPolicy);
        return field;
    }
}
