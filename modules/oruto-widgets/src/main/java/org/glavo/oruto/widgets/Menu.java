package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link MenuWidget}.
@NotNullByDefault
public final class Menu extends AbstractWidgetSpec<Menu> {
    /// Trigger label for the menu button.
    private final String title;
    /// Ordered menu items.
    private final @Unmodifiable List<MenuItem> items;

    /// Full immutable constructor.
    private Menu(WidgetModifiers modifiers, String title, List<MenuItem> items) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /// Creates a menu description with {@code title} and {@code items}.
    public static Menu of(String title, List<MenuItem> items) {
        return new Menu(WidgetModifiers.EMPTY, title, items);
    }

    @Override
    protected Menu withModifiers(WidgetModifiers next) {
        return new Menu(next, title, items);
    }

    @Override
    protected Widget createWidget() {
        return MenuWidget.of(title, items);
    }
}
