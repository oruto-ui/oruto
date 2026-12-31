package org.glavo.oruto.charts;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link RangeSliderStripWidget}.
@NotNullByDefault
public final class RangeSliderStrip extends AbstractWidgetSpec<RangeSliderStrip> {
    /// Reactive plot model source.
    private final ReadableSignal<CartesianPlotModel> model;
    /// Shared X range signal updated as the user scrubs or resizes the window.
    private final Signal<@Nullable AxisRange> xRange;

    /// Full immutable constructor.
    private RangeSliderStrip(
            WidgetModifiers modifiers,
            ReadableSignal<CartesianPlotModel> model,
            Signal<@Nullable AxisRange> xRange
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.xRange = Objects.requireNonNull(xRange, "xRange");
    }

    /// Creates a range slider strip for a static plot model.
    public static RangeSliderStrip of(CartesianPlotModel model, Signal<@Nullable AxisRange> xRange) {
        return of(Signal.of(Objects.requireNonNull(model, "model")), xRange);
    }

    /// Creates a range slider strip for a reactive plot model.
    public static RangeSliderStrip of(ReadableSignal<CartesianPlotModel> model, Signal<@Nullable AxisRange> xRange) {
        return new RangeSliderStrip(WidgetModifiers.EMPTY, model, xRange);
    }

    @Override
    protected RangeSliderStrip withModifiers(WidgetModifiers next) {
        return new RangeSliderStrip(next, model, xRange);
    }

    @Override
    protected Widget createWidget() {
        return RangeSliderStripWidget.of(model, xRange);
    }
}
