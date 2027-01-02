package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ArcSliderWidget} and rotary knob presets.
@NotNullByDefault
public final class ArcSlider extends AbstractWidgetSpec<ArcSlider> {
    /// Inclusive lower bound.
    private final double min;
    /// Inclusive upper bound.
    private final double max;
    /// Initial value for uncontrolled sliders.
    private final double initial;
    /// Whether this spec configures a compact rotary knob preset.
    private final boolean knob;
    /// Optional external unboxed reactive value signal.
    private final @Nullable ReadableDoubleSignal doubleSource;
    /// Optional external boxed reactive value signal.
    private final @Nullable ReadableSignal<Double> boxedSource;
    /// Optional change listener.
    private final @Nullable Consumer<Double> onChange;
    /// Optional pointer drag mode.
    private final @Nullable ArcDragMode dragMode;
    /// Optional arc start angle in degrees.
    private final @Nullable Float startDegrees;
    /// Optional arc sweep angle in degrees.
    private final @Nullable Float sweepDegrees;
    /// Optional snap step increment ({@code 0} for continuous).
    private final @Nullable Double step;
    /// Optional centered convenience toggle.
    private final @Nullable Boolean centered;
    /// Optional explicit bidirectional origin value.
    private final @Nullable Double origin;
    /// Optional center value readout toggle.
    private final @Nullable Boolean showValueLabel;
    /// Optional value formatter.
    private final @Nullable DoubleFunction<String> formatter;
    /// Optional interactive or display content mounted inside the ring center.
    private final @Nullable WidgetSpec centerContent;
    /// Optional rim scale composition.
    private final @Nullable Scale scale;
    /// Optional colored/toned range sections.
    private final @Unmodifiable List<ScaleSection> sections;
    /// Optional control size tier.
    private final @Nullable ControlSize size;
    /// Optional explicit track stroke width in logical dp.
    private final @Nullable Float trackWidth;
    /// Optional double-click reset value.
    private final @Nullable Double doubleClickReset;
    /// Optional mouse-wheel adjustment toggle.
    private final @Nullable Boolean wheelEnabled;
    /// Optional mouse-wheel focus policy.
    private final @Nullable WheelFocusPolicy wheelFocusPolicy;
    /// Optional accessible label.
    private final @Nullable String label;

    /// Full immutable constructor.
    private ArcSlider(
            WidgetModifiers modifiers,
            double min,
            double max,
            double initial,
            boolean knob,
            @Nullable ReadableDoubleSignal doubleSource,
            @Nullable ReadableSignal<Double> boxedSource,
            @Nullable Consumer<Double> onChange,
            @Nullable ArcDragMode dragMode,
            @Nullable Float startDegrees,
            @Nullable Float sweepDegrees,
            @Nullable Double step,
            @Nullable Boolean centered,
            @Nullable Double origin,
            @Nullable Boolean showValueLabel,
            @Nullable DoubleFunction<String> formatter,
            @Nullable WidgetSpec centerContent,
            @Nullable Scale scale,
            @Unmodifiable List<ScaleSection> sections,
            @Nullable ControlSize size,
            @Nullable Float trackWidth,
            @Nullable Double doubleClickReset,
            @Nullable Boolean wheelEnabled,
            @Nullable WheelFocusPolicy wheelFocusPolicy,
            @Nullable String label
    ) {
        super(modifiers);
        this.min = min;
        this.max = max;
        this.initial = initial;
        this.knob = knob;
        this.doubleSource = doubleSource;
        this.boxedSource = boxedSource;
        this.onChange = onChange;
        this.dragMode = dragMode;
        this.startDegrees = startDegrees;
        this.sweepDegrees = sweepDegrees;
        this.step = step;
        this.centered = centered;
        this.origin = origin;
        this.showValueLabel = showValueLabel;
        this.formatter = formatter;
        this.centerContent = centerContent;
        this.scale = scale;
        this.sections = sections;
        this.size = size;
        this.trackWidth = trackWidth;
        this.doubleClickReset = doubleClickReset;
        this.wheelEnabled = wheelEnabled;
        this.wheelFocusPolicy = wheelFocusPolicy;
        this.label = label;
    }

    /// Creates an uncontrolled polar arc slider spec.
    public static ArcSlider of(double min, double max, double initial) {
        return new ArcSlider(WidgetModifiers.EMPTY, min, max, initial, false, null, null, null,
                null, null, null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null);
    }

    /// Creates a controlled polar arc slider backed by an unboxed {@link ReadableDoubleSignal}.
    public static ArcSlider controlled(double min, double max, ReadableDoubleSignal value, DoubleConsumer onChange) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(onChange, "onChange");
        return new ArcSlider(WidgetModifiers.EMPTY, min, max, 0.0, false, value, null, onChange::accept,
                null, null, null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null);
    }

    /// Creates a controlled polar arc slider backed by a boxed {@link ReadableSignal}.
    public static ArcSlider controlled(double min, double max, ReadableSignal<Double> value, Consumer<Double> onChange) {
        return new ArcSlider(WidgetModifiers.EMPTY, min, max, 0.0, false, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null);
    }

    /// Creates an uncontrolled rotary knob preset styled as a compact audio/instrument dial.
    public static ArcSlider knob(double min, double max, double initial) {
        return new ArcSlider(WidgetModifiers.EMPTY, min, max, initial, true, null, null, null,
                ArcDragMode.VERTICAL_LINEAR, null, null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null);
    }

    /// Creates a controlled rotary knob preset backed by an unboxed {@link ReadableDoubleSignal}.
    public static ArcSlider controlledKnob(double min, double max, ReadableDoubleSignal value, DoubleConsumer onChange) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(onChange, "onChange");
        return new ArcSlider(WidgetModifiers.EMPTY, min, max, 0.0, true, value, null, onChange::accept,
                ArcDragMode.VERTICAL_LINEAR, null, null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null);
    }

    /// Creates a controlled rotary knob preset backed by a boxed {@link ReadableSignal}.
    public static ArcSlider controlledKnob(double min, double max, ReadableSignal<Double> value, Consumer<Double> onChange) {
        return new ArcSlider(WidgetModifiers.EMPTY, min, max, 0.0, true, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                ArcDragMode.VERTICAL_LINEAR, null, null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null);
    }

    @Override
    protected ArcSlider withModifiers(WidgetModifiers next) {
        return new ArcSlider(next, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy attaching a primitive change listener.
    public ArcSlider onChange(DoubleConsumer listener) {
        Objects.requireNonNull(listener, "listener");
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, listener::accept,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy selecting the pointer drag ergonomics mode.
    public ArcSlider dragMode(ArcDragMode mode) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                Objects.requireNonNull(mode, "mode"), startDegrees, sweepDegrees, step, centered, origin,
                showValueLabel, formatter, centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy configuring the arc start and sweep angles in degrees.
    public ArcSlider angleRange(float startDegrees, float sweepDegrees) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy setting the snap increment ({@code 0} for continuous).
    public ArcSlider step(double step) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy toggling bidirectional symmetric fill from {@code (min + max) / 2}.
    public ArcSlider centered(boolean enabled) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, enabled, null, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy setting an explicit fill origin clamped to {@code [min, max]}.
    public ArcSlider origin(double value) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, null, value, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy toggling the centered formatted value readout.
    public ArcSlider showValueLabel(boolean enabled) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, enabled, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy customizing the value readout formatter.
    public ArcSlider formatter(DoubleFunction<String> formatter) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel,
                Objects.requireNonNull(formatter, "formatter"), centerContent, scale, sections, size,
                trackWidth, doubleClickReset, wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy mounting optional widget content inside the hollow center of the arc.
    public ArcSlider centerContent(@Nullable WidgetSpec content) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                content, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy composing a circular {@link Scale} tick ring around this control.
    public ArcSlider scale(@Nullable Scale scale) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy replacing colored/toned range sections along the arc track.
    public ArcSlider sections(List<ScaleSection> sections) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, List.copyOf(sections), size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy selecting the control size tier.
    public ArcSlider size(ControlSize size) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, Objects.requireNonNull(size, "size"), trackWidth,
                doubleClickReset, wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy overriding the arc track stroke width in logical dp.
    public ArcSlider trackWidth(float width) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, width, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy setting the value restored on double-click.
    public ArcSlider doubleClickReset(double defaultValue) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, defaultValue,
                wheelEnabled, wheelFocusPolicy, label);
    }

    /// Returns a copy toggling mouse-wheel adjustments.
    public ArcSlider wheelEnabled(boolean enabled) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                enabled, wheelFocusPolicy, label);
    }

    /// Returns a copy setting the mouse-wheel focus policy.
    public ArcSlider wheelFocusPolicy(WheelFocusPolicy policy) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, Objects.requireNonNull(policy, "policy"), label);
    }

    /// Returns a copy setting the accessible label.
    public ArcSlider label(String label) {
        return new ArcSlider(modifiers, min, max, initial, knob, doubleSource, boxedSource, onChange,
                dragMode, startDegrees, sweepDegrees, step, centered, origin, showValueLabel, formatter,
                centerContent, scale, sections, size, trackWidth, doubleClickReset,
                wheelEnabled, wheelFocusPolicy, Objects.requireNonNull(label, "label"));
    }

    @Override
    protected Widget createWidget() {
        ArcSliderWidget widget;
        if (doubleSource != null) {
            widget = knob
                    ? ArcSliderWidget.controlledKnob(min, max, doubleSource, Objects.requireNonNull(onChange)::accept)
                    : ArcSliderWidget.controlled(min, max, doubleSource, Objects.requireNonNull(onChange)::accept);
        } else if (boxedSource != null) {
            widget = knob
                    ? ArcSliderWidget.controlledKnob(min, max, boxedSource, Objects.requireNonNull(onChange))
                    : ArcSliderWidget.controlled(min, max, boxedSource, Objects.requireNonNull(onChange));
        } else {
            widget = knob
                    ? ArcSliderWidget.knob(min, max, initial)
                    : ArcSliderWidget.of(min, max, initial);
            if (onChange != null) widget.onChange(onChange::accept);
        }
        if (dragMode != null) widget.dragMode(dragMode);
        if (startDegrees != null && sweepDegrees != null) widget.angleRange(startDegrees, sweepDegrees);
        if (step != null) widget.step(step);
        if (centered != null) widget.centered(centered);
        if (origin != null) widget.origin(origin);
        if (showValueLabel != null) widget.showValueLabel(showValueLabel);
        if (formatter != null) widget.formatter(formatter);
        if (centerContent != null) widget.centerContent(centerContent);
        if (scale != null) widget.scale(scale);
        if (!sections.isEmpty()) widget.sections(sections);
        if (size != null) widget.size(size);
        if (trackWidth != null) widget.trackWidth(trackWidth);
        if (doubleClickReset != null) widget.doubleClickReset(doubleClickReset);
        if (wheelEnabled != null) widget.wheelEnabled(wheelEnabled);
        if (wheelFocusPolicy != null) widget.wheelFocusPolicy(wheelFocusPolicy);
        if (label != null) widget.label(label);
        return widget;
    }
}
