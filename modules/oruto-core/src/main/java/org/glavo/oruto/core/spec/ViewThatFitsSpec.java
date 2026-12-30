package org.glavo.oruto.core.spec;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.ViewThatFits;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ViewThatFits}.
@NotNullByDefault
public final class ViewThatFitsSpec extends AbstractWidgetSpec<ViewThatFitsSpec> {
    /// Axes considered when choosing the first fitting candidate.
    private final ViewThatFits.FitAxes axes;
    /// Ordered candidate descriptions.
    private final @Unmodifiable List<WidgetSpec> candidates;

    /// Full immutable constructor.
    private ViewThatFitsSpec(WidgetModifiers modifiers, ViewThatFits.FitAxes axes, @Unmodifiable List<WidgetSpec> candidates) {
        super(modifiers);
        this.axes = Objects.requireNonNull(axes, "axes");
        this.candidates = candidates;
    }

    /// Creates a spec fitting both axes across {@code candidates}.
    public static ViewThatFitsSpec of(WidgetSpec... candidates) {
        return new ViewThatFitsSpec(WidgetModifiers.EMPTY, ViewThatFits.FitAxes.BOTH, List.of(candidates));
    }

    /// Creates a spec fitting {@code axes} across {@code candidates}.
    public static ViewThatFitsSpec of(ViewThatFits.FitAxes axes, WidgetSpec... candidates) {
        return new ViewThatFitsSpec(WidgetModifiers.EMPTY, axes, List.of(candidates));
    }

    @Override
    protected ViewThatFitsSpec withModifiers(WidgetModifiers next) {
        return new ViewThatFitsSpec(next, axes, candidates);
    }

    /// Returns a copy with updated fit axes.
    public ViewThatFitsSpec axes(ViewThatFits.FitAxes axes) {
        return new ViewThatFitsSpec(modifiers, axes, candidates);
    }

    /// Returns a copy replacing candidates.
    public ViewThatFitsSpec candidates(WidgetSpec... candidates) {
        return new ViewThatFitsSpec(modifiers, axes, List.of(candidates));
    }

    @Override
    protected Widget createWidget() {
        var materialized = new ArrayList<Widget>(candidates.size());
        for (var c : candidates) materialized.add(c.materialize());
        return ViewThatFits.of(axes, materialized);
    }
}
