package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link BreadcrumbWidget}.
@NotNullByDefault
public final class Breadcrumb extends AbstractWidgetSpec<Breadcrumb> {
    /// Ordered breadcrumb trail items.
    private final @Unmodifiable List<BreadcrumbItem> items;
    /// Maximum visible items before collapsing middle ancestors.
    private final int maxVisible;

    /// Full immutable constructor.
    private Breadcrumb(WidgetModifiers modifiers, List<BreadcrumbItem> items, int maxVisible) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.maxVisible = maxVisible;
    }

    /// Creates a breadcrumb from {@code items}.
    public static Breadcrumb of(List<BreadcrumbItem> items) {
        return new Breadcrumb(WidgetModifiers.EMPTY, items, Integer.MAX_VALUE);
    }

    /// Creates a breadcrumb from varargs {@code items}.
    public static Breadcrumb of(BreadcrumbItem... items) {
        return of(List.of(items));
    }

    /// Returns a copy collapsing middle items when more than {@code count} items are present.
    public Breadcrumb maxVisible(int count) {
        return new Breadcrumb(modifiers, items, count < 2 ? Integer.MAX_VALUE : count);
    }

    @Override
    protected Breadcrumb withModifiers(WidgetModifiers next) {
        return new Breadcrumb(next, items, maxVisible);
    }

    @Override
    protected Widget createWidget() {
        var widget = BreadcrumbWidget.of(items);
        if (maxVisible != Integer.MAX_VALUE) widget.maxVisible(maxVisible);
        return widget;
    }
}
