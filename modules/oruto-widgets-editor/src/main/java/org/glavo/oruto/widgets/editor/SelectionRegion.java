package org.glavo.oruto.widgets.editor;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link SelectionRegionWidget}.
@NotNullByDefault
public final class SelectionRegion extends AbstractWidgetSpec<SelectionRegion> {
    /// Child specs participating in coordinated read-only selection.
    private final @Unmodifiable List<WidgetSpec> children;

    /// Full immutable constructor.
    private SelectionRegion(WidgetModifiers modifiers, List<WidgetSpec> children) {
        super(modifiers);
        this.children = List.copyOf(Objects.requireNonNull(children, "children"));
    }

    /// Creates a selection region wrapping {@code children}.
    public static SelectionRegion of(WidgetSpec... children) {
        return of(List.of(children));
    }

    /// Creates a selection region wrapping {@code children}.
    public static SelectionRegion of(List<? extends WidgetSpec> children) {
        return new SelectionRegion(WidgetModifiers.EMPTY, List.copyOf(children));
    }

    @Override
    protected SelectionRegion withModifiers(WidgetModifiers next) {
        return new SelectionRegion(next, children);
    }

    @Override
    protected Widget createWidget() {
        var widgets = new Widget[children.size()];
        for (int i = 0; i < children.size(); i++) widgets[i] = children.get(i).materialize();
        return new SelectionRegionWidget(widgets);
    }
}
