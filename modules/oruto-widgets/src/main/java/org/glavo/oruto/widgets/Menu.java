package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link MenuWidget}.
@NotNullByDefault
public final class Menu extends AbstractWidgetSpec<Menu> {
    /// Trigger label for the menu button.
    private final String title;
    /// Optional static menu items.
    private final @Nullable @Unmodifiable List<MenuItem> items;
    /// Optional live observable actions (`null` entries denote separators).
    private final @Nullable @Unmodifiable List<@Nullable UIAction> actions;

    /// Full immutable constructor.
    private Menu(WidgetModifiers modifiers, String title,
                 @Nullable List<MenuItem> items, @Nullable List<@Nullable UIAction> actions) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.items = items == null ? null : List.copyOf(items);
        this.actions = actions == null ? null : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(actions));
    }

    /// Creates a menu description with {@code title} and {@code items}.
    public static Menu of(String title, List<MenuItem> items) {
        return new Menu(WidgetModifiers.EMPTY, title, Objects.requireNonNull(items, "items"), null);
    }

    /// Creates a menu description whose entries observe {@link UIAction} signals reactively.
    public static Menu ofActions(String title, List<@Nullable UIAction> actions) {
        return new Menu(WidgetModifiers.EMPTY, title, null, Objects.requireNonNull(actions, "actions"));
    }

    @Override
    protected Menu withModifiers(WidgetModifiers next) {
        return new Menu(next, title, items, actions);
    }

    @Override
    protected Widget createWidget() {
        if (actions != null) return MenuWidget.ofActions(title, actions);
        return MenuWidget.of(title, Objects.requireNonNull(items));
    }
}
