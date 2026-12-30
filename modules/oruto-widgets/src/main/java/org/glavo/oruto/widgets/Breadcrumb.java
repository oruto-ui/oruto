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

    /// Full immutable constructor.
    private Breadcrumb(WidgetModifiers modifiers, List<BreadcrumbItem> items) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /// Creates a breadcrumb from {@code items}.
    public static Breadcrumb of(List<BreadcrumbItem> items) {
        return new Breadcrumb(WidgetModifiers.EMPTY, items);
    }

    /// Creates a breadcrumb from varargs {@code items}.
    public static Breadcrumb of(BreadcrumbItem... items) {
        return of(List.of(items));
    }

    @Override
    protected Breadcrumb withModifiers(WidgetModifiers next) {
        return new Breadcrumb(next, items);
    }

    @Override
    protected Widget createWidget() {
        return BreadcrumbWidget.of(items);
    }
}
