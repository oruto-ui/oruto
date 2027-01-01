package org.glavo.oruto.widgets;
import org.glavo.oruto.spi.host.AppMenu;
import org.glavo.oruto.spi.host.AppMenuItem;

import org.jetbrains.annotations.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.widgets.*;
import java.util.List;

import org.glavo.oruto.core.focus.*;
import java.util.HashMap;
import java.util.Map;

/// Application commands hosted by the platform or the widget tree.
@NotNullByDefault
public final class MenuBarWidget extends Component {
    /// Snapshot of the top-level command groups.
    private final @Unmodifiable List<MenuBarMenu> menus;
    /// In-window triggers in traversal order.
    private @Unmodifiable List<MenuWidget> buttons = List.of();
    /// Whether to prefer the host menu when available.
    private boolean useNative = true;

    /// Captures the command groups in display order.
    private MenuBarWidget(List<MenuBarMenu> menus) {
        this.menus = List.copyOf(menus);
        focusScope(FocusScopeConfig.toolbar());
    }
    /// Creates an application menu bar.
    public static MenuBarWidget of(List<MenuBarMenu> menus) { return new MenuBarWidget(menus); }
    /// Selects the preferred presentation before mounting.
    public MenuBarWidget useNativeMenuBarWhenAvailable(boolean value) {
        checkBeforeMount();
        useNative = value;
        return this;
    }
    @Override public SemanticRole semanticRole() { return SemanticRole.MENU_BAR; }

    @Override protected Widget build(BuildContext cx) {
        var app = cx.environment().get(Environment.APP_MENU);
        if (useNative && app != null) {
            var actions = new HashMap<String, Runnable>();
            var tree = java.util.stream.IntStream.range(0, menus.size()).mapToObj(i -> {
                var menu = menus.get(i);
                return new AppMenu(menu.title(), descriptors(menu.items(), actions, "menu-" + i, cx.environment()));
            }).toList();
            var guard = cx.mountGuard();
            app.setApplicationMenu(tree, id -> {
                var action = actions.get(id);
                if (guard.isAlive() && action != null) action.run();
            });
            cx.scope().onDispose(app::clearApplicationMenu);
            return BoxWidget.create().height(0);
        }
        buttons = menus.stream().map(m -> MenuWidget.of(m.title(), m.items())).toList();
        for (var button : buttons) {
            button.bar = this;
            button.onNavigation(org.glavo.oruto.core.input.EventPhase.AT_TARGET, nav -> {
                if (button.isExpanded() || !nav.event().isPressedOrRepeat()) return;
                switch (nav.event().action()) {
                    case LEFT -> step(button, -1);
                    case RIGHT -> step(button, 1);
                    case DOWN -> button.open();
                    default -> { return; }
                }
                nav.preventDefault();
                nav.stopPropagation();
            });
            button.onKey(org.glavo.oruto.core.input.EventPhase.AT_TARGET, keyCx -> {
                if (!button.isExpanded() && !keyCx.isDefaultPrevented()
                        && keyCx.event().action() == org.glavo.oruto.core.input.KeyAction.DOWN
                        && keyCx.event().physicalKey() == org.glavo.oruto.core.input.PhysicalKey.ESCAPE
                        && focusManager().restorePrimaryFocus(FocusOrigin.KEYBOARD)) {
                    keyCx.preventDefault();
                    keyCx.stopPropagation();
                }
            });
        }
        return FlexWidget.create(FlexDirection.INLINE).gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(buttons.toArray(Widget[]::new));
    }

    /// Assigns path-based command IDs independent of localized labels.
    private static @Unmodifiable List<AppMenuItem> descriptors(List<MenuItem> items, Map<String, Runnable> actions,
                                                             String prefix, Environment env) {
        var etiquette = org.glavo.oruto.theme.PlatformEtiquette.from(env);
        return java.util.stream.IntStream.range(0, items.size()).mapToObj(index -> {
            var item = items.get(index);
            String id = prefix + "-" + index;
            if (item.action() != null && !item.disabled()) actions.put(id, item.action());
            var acc = item.accelerator();
            String shortcut = acc == null ? "" : acc.formatDisplay(
                    etiquette.primaryModifierMask(),
                    etiquette.primaryModifierMask() == org.glavo.oruto.core.input.KeyEvent.META);
            return new AppMenuItem(id, item.label(), shortcut, item.disabled(), item.checked(),
                    item.action() == null && item.children().isEmpty(), descriptors(item.children(), actions, id, env));
        }).toList();
    }

    /// Switches an already open dropdown without requiring another click.
    void hover(MenuWidget menu) {
        for (var other : buttons) if (other != menu && other.isExpanded()) {
            other.dismiss(false);
            menu.open(false, false, null);
            return;
        }
    }

    /// Moves keyboard focus, preserving open or closed presentation.
    void step(MenuWidget menu, int delta) {
        var next = buttons.get(Math.floorMod(buttons.indexOf(menu) + delta, buttons.size()));
        if (menu.isExpanded()) {
            menu.dismiss(false);
            next.open();
        } else focusManager().requestFocus(new FocusTarget(next), FocusOrigin.KEYBOARD);
    }
}
