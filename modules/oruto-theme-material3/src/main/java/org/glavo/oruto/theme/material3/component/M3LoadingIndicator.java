package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link M3LoadingIndicatorWidget}.
@NotNullByDefault
public final class M3LoadingIndicator extends AbstractWidgetSpec<M3LoadingIndicator> {
    /// Whether wrapped inside a circular tonal container.
    private final boolean contained;
    /// Indicator diameter in dp.
    private final float sizeDp;
    /// Ordered polygon preset sequence.
    private final @Unmodifiable List<M3LoadingShape> shapes;
    /// Optional active shape color override.
    private final @Nullable Color indicatorColor;
    /// Optional circular container color override.
    private final @Nullable Color containerColor;
    /// Reactive running signal.
    private final @Nullable ReadableBooleanSignal active;

    private M3LoadingIndicator(WidgetModifiers modifiers, boolean contained, float sizeDp,
                               @Unmodifiable List<M3LoadingShape> shapes,
                               @Nullable Color indicatorColor, @Nullable Color containerColor,
                               @Nullable ReadableBooleanSignal active) {
        super(modifiers);
        this.contained = contained;
        this.sizeDp = sizeDp;
        this.shapes = shapes;
        this.indicatorColor = indicatorColor;
        this.containerColor = containerColor;
        this.active = active;
    }

    /// Creates an uncontained `48dp` active M3 Expressive loading indicator spec.
    public static M3LoadingIndicator create() {
        return new M3LoadingIndicator(WidgetModifiers.EMPTY, false, 48f,
                M3LoadingIndicatorWidget.DEFAULT_SHAPES, null, null, null);
    }

    /// Creates a contained `48dp` circular M3 Expressive loading indicator spec.
    public static M3LoadingIndicator contained() {
        return new M3LoadingIndicator(WidgetModifiers.EMPTY, true, 48f,
                M3LoadingIndicatorWidget.DEFAULT_SHAPES, null, null, null);
    }

    /// Creates a loading indicator spec driven by {@code active}.
    public static M3LoadingIndicator controlled(ReadableBooleanSignal active) {
        return new M3LoadingIndicator(WidgetModifiers.EMPTY, false, 48f,
                M3LoadingIndicatorWidget.DEFAULT_SHAPES, null, null,
                Objects.requireNonNull(active, "active"));
    }

    /// Returns a copy enabling or disabling the circular container.
    public M3LoadingIndicator contained(boolean value) {
        return new M3LoadingIndicator(modifiers, value, sizeDp, shapes, indicatorColor, containerColor, active);
    }

    /// Returns a copy setting the indicator diameter in dp.
    public M3LoadingIndicator size(float dp) {
        if (!Float.isFinite(dp)) throw new IllegalArgumentException("Invalid indicator size: " + dp);
        return new M3LoadingIndicator(modifiers, contained, Math.max(24f, dp), shapes,
                indicatorColor, containerColor, active);
    }

    /// Returns a copy setting the polygon morph sequence (minimum 2 shapes).
    public M3LoadingIndicator shapes(List<M3LoadingShape> values) {
        Objects.requireNonNull(values, "values");
        if (values.size() < 2) throw new IllegalArgumentException("At least 2 shapes required");
        return new M3LoadingIndicator(modifiers, contained, sizeDp, List.copyOf(values),
                indicatorColor, containerColor, active);
    }

    /// Returns a copy overriding the foreground shape color.
    public M3LoadingIndicator indicatorColor(@Nullable Color value) {
        return new M3LoadingIndicator(modifiers, contained, sizeDp, shapes, value, containerColor, active);
    }

    /// Returns a copy overriding the circular container color.
    public M3LoadingIndicator containerColor(@Nullable Color value) {
        return new M3LoadingIndicator(modifiers, contained, sizeDp, shapes, indicatorColor, value, active);
    }

    /// Returns a copy binding the reactive running signal.
    public M3LoadingIndicator active(ReadableBooleanSignal signal) {
        return new M3LoadingIndicator(modifiers, contained, sizeDp, shapes, indicatorColor, containerColor,
                Objects.requireNonNull(signal, "signal"));
    }

    /// Returns a copy with a constant active state.
    public M3LoadingIndicator active(boolean value) {
        return active(Signal.ofBoolean(value));
    }

    @Override
    protected M3LoadingIndicator withModifiers(WidgetModifiers next) {
        return new M3LoadingIndicator(next, contained, sizeDp, shapes, indicatorColor, containerColor, active);
    }

    @Override
    protected Widget createWidget() {
        var widget = new M3LoadingIndicatorWidget()
                .contained(contained)
                .size(sizeDp)
                .shapes(shapes);
        if (indicatorColor != null) widget.indicatorColor(indicatorColor);
        if (containerColor != null) widget.containerColor(containerColor);
        if (active != null) widget.active(active);
        return widget;
    }
}
