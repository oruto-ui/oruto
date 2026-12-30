package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ViewThatFitsWidget}.
@NotNullByDefault
public final class ViewThatFits extends AbstractWidgetSpec<ViewThatFits> {
    /// Axes considered when choosing the first fitting candidate.
    private final ViewThatFitsWidget.FitAxes axes;
    /// Ordered candidate descriptions.
    private final @Unmodifiable List<WidgetSpec> candidates;

    /// Full immutable constructor.
    private ViewThatFits(WidgetModifiers modifiers, ViewThatFitsWidget.FitAxes axes, @Unmodifiable List<WidgetSpec> candidates) {
        super(modifiers);
        this.axes = Objects.requireNonNull(axes, "axes");
        this.candidates = candidates;
    }

    /// Creates a spec fitting both axes across {@code candidates}.
    public static ViewThatFits of(WidgetSpec... candidates) {
        return new ViewThatFits(WidgetModifiers.EMPTY, ViewThatFitsWidget.FitAxes.BOTH, List.of(candidates));
    }

    /// Creates a spec fitting {@code axes} across {@code candidates}.
    public static ViewThatFits of(ViewThatFitsWidget.FitAxes axes, WidgetSpec... candidates) {
        return new ViewThatFits(WidgetModifiers.EMPTY, axes, List.of(candidates));
    }

    @Override
    protected ViewThatFits withModifiers(WidgetModifiers next) {
        return new ViewThatFits(next, axes, candidates);
    }

    /// Returns a copy with updated fit axes.
    public ViewThatFits axes(ViewThatFitsWidget.FitAxes axes) {
        return new ViewThatFits(modifiers, axes, candidates);
    }

    /// Returns a copy replacing candidates.
    public ViewThatFits candidates(WidgetSpec... candidates) {
        return new ViewThatFits(modifiers, axes, List.of(candidates));
    }

    @Override
    protected Widget createWidget() {
        var materialized = new ArrayList<Widget>(candidates.size());
        for (var c : candidates) materialized.add(c.materialize());
        return ViewThatFitsWidget.of(axes, materialized);
    }
}
