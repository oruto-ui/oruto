package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative multi-step workflow/wizard specification backed by {@link StepperWidget}.
@NotNullByDefault
public final class Stepper extends AbstractWidgetSpec<Stepper> {
    /// Immutable ordered step descriptors.
    private final @Unmodifiable List<StepItem> steps;
    /// Initial active step index in uncontrolled mode.
    private final int initialStep;
    /// Optional external active step signal in controlled mode.
    private final @Nullable ReadableIntSignal currentStep;
    /// Optional callback invoked when a step is selected or stepped to.
    private final @Nullable IntConsumer onStepSelected;
    /// Horizontal or vertical step layout axis.
    private final ScrollAxis axis;
    /// Whether clicking enabled non-adjacent step headers jumps directly.
    private final boolean allowStepJump;
    /// Whether default Back/Continue controls are rendered below the active step body.
    private final boolean showDefaultControls;
    /// Optional custom footer controls builder.
    private final @Nullable Function<StepControlsContext, WidgetSpec> controlsBuilder;

    /// Constructs an immutable stepper spec.
    private Stepper(WidgetModifiers modifiers, @Unmodifiable List<StepItem> steps, int initialStep,
                    @Nullable ReadableIntSignal currentStep, @Nullable IntConsumer onStepSelected,
                    ScrollAxis axis, boolean allowStepJump, boolean showDefaultControls,
                    @Nullable Function<StepControlsContext, WidgetSpec> controlsBuilder) {
        super(modifiers);
        this.steps = steps;
        this.initialStep = initialStep;
        this.currentStep = currentStep;
        this.onStepSelected = onStepSelected;
        this.axis = Objects.requireNonNull(axis, "axis");
        this.allowStepJump = allowStepJump;
        this.showDefaultControls = showDefaultControls;
        this.controlsBuilder = controlsBuilder;
    }

    /// Creates an uncontrolled stepper starting at {@code initialStep}.
    public static Stepper of(List<StepItem> steps, int initialStep) {
        return new Stepper(WidgetModifiers.EMPTY, List.copyOf(Objects.requireNonNull(steps, "steps")),
                initialStep, null, null, ScrollAxis.VERTICAL, true, false, null);
    }

    /// Creates a controlled stepper bound to {@code currentStep} and {@code onStepSelected}.
    public static Stepper of(List<StepItem> steps, ReadableIntSignal currentStep, IntConsumer onStepSelected) {
        return new Stepper(WidgetModifiers.EMPTY, List.copyOf(Objects.requireNonNull(steps, "steps")),
                0, Objects.requireNonNull(currentStep, "currentStep"),
                Objects.requireNonNull(onStepSelected, "onStepSelected"),
                ScrollAxis.VERTICAL, true, false, null);
    }

    /// Selects vertical accordion or horizontal header-rail orientation.
    public Stepper axis(ScrollAxis value) {
        return new Stepper(modifiers, steps, initialStep, currentStep, onStepSelected,
                Objects.requireNonNull(value, "value"), allowStepJump, showDefaultControls, controlsBuilder);
    }

    /// Enables or disables direct clicking on enabled step headers (disabled steps are always blocked).
    public Stepper allowStepJump(boolean value) {
        return new Stepper(modifiers, steps, initialStep, currentStep, onStepSelected,
                axis, value, showDefaultControls, controlsBuilder);
    }

    /// Shows or hides default Back/Continue footer buttons inside the active step body.
    public Stepper showDefaultControls(boolean value) {
        return new Stepper(modifiers, steps, initialStep, currentStep, onStepSelected,
                axis, allowStepJump, value, controlsBuilder);
    }

    /// Installs a custom footer controls builder replacing default Back/Continue buttons.
    public Stepper controlsBuilder(@Nullable Function<StepControlsContext, WidgetSpec> builder) {
        return new Stepper(modifiers, steps, initialStep, currentStep, onStepSelected,
                axis, allowStepJump, showDefaultControls, builder);
    }

    /// Attaches or replaces the step selection callback (also available in uncontrolled mode).
    public Stepper onStepSelected(@Nullable IntConsumer listener) {
        return new Stepper(modifiers, steps, initialStep, currentStep, listener,
                axis, allowStepJump, showDefaultControls, controlsBuilder);
    }

    @Override
    protected Stepper withModifiers(WidgetModifiers next) {
        return new Stepper(next, steps, initialStep, currentStep, onStepSelected,
                axis, allowStepJump, showDefaultControls, controlsBuilder);
    }

    @Override
    protected Widget createWidget() {
        var widget = currentStep != null
                ? StepperWidget.of(steps, currentStep, Objects.requireNonNullElse(onStepSelected, _ -> {}))
                : StepperWidget.of(steps, initialStep);
        if (currentStep == null && onStepSelected != null) widget.onStepSelected(onStepSelected);
        return widget.axis(axis)
                .allowStepJump(allowStepJump)
                .showDefaultControls(showDefaultControls)
                .controlsBuilder(controlsBuilder);
    }
}
