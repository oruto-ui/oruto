package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link MenuBarWidget}.
@NotNullByDefault
public final class MenuBar extends AbstractWidgetSpec<MenuBar> {
    /// Ordered top-level menu bar entries.
    private final @Unmodifiable List<MenuBarMenu> menus;
    /// Whether to prefer the host native menu bar when available.
    private final boolean useNativeMenuBarWhenAvailable;

    /// Full immutable constructor.
    private MenuBar(WidgetModifiers modifiers, List<MenuBarMenu> menus, boolean useNativeMenuBarWhenAvailable) {
        super(modifiers);
        this.menus = List.copyOf(Objects.requireNonNull(menus, "menus"));
        this.useNativeMenuBarWhenAvailable = useNativeMenuBarWhenAvailable;
    }

    /// Creates a menu bar containing {@code menus}.
    public static MenuBar of(List<MenuBarMenu> menus) {
        return new MenuBar(WidgetModifiers.EMPTY, menus, true);
    }

    /// Creates a menu bar containing varargs {@code menus}.
    public static MenuBar of(MenuBarMenu... menus) {
        return of(List.of(menus));
    }

    /// Returns a copy selecting whether to prefer the host native menu bar when available.
    public MenuBar useNativeMenuBarWhenAvailable(boolean enabled) {
        return new MenuBar(modifiers, menus, enabled);
    }

    @Override
    protected MenuBar withModifiers(WidgetModifiers next) {
        return new MenuBar(next, menus, useNativeMenuBarWhenAvailable);
    }

    @Override
    protected Widget createWidget() {
        var widget = MenuBarWidget.of(menus);
        widget.useNativeMenuBarWhenAvailable(useNativeMenuBarWhenAvailable);
        return widget;
    }
}
