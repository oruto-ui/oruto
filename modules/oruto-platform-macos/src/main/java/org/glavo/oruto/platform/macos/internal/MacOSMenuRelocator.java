package org.glavo.oruto.platform.macos.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.spi.host.AppMenu;
import org.glavo.oruto.spi.host.AppMenuItem;
import org.glavo.oruto.spi.host.AppMenuRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java planner relocating role-tagged items into the macOS system Application Menu.
@NotNullByDefault
public final class MacOSMenuRelocator {
    /// Planned split between items relocated into the system Application Menu and remaining top-level menus.
    @NotNullByDefault
    public record RelocatedMenus(
            @Unmodifiable List<AppMenuItem> appMenuItems,
            @Unmodifiable List<AppMenu> remainingMenus) {
        /// Defensively copies planned lists.
        public RelocatedMenus {
            appMenuItems = List.copyOf(appMenuItems);
            remainingMenus = List.copyOf(remainingMenus);
        }
    }

    /// Synthetic separator item inserted between macOS Application Menu sections.
    private static final AppMenuItem SEPARATOR =
            new AppMenuItem("", "", "", true, false, true, List.of(), AppMenuRole.NONE);

    /// Utility planner only.
    private MacOSMenuRelocator() {}

    /// Plans macOS relocation for {@code declared}, ordering system items as
    /// `[ABOUT, separator, PREFERENCES, APPLICATION_SPECIFIC..., separator, QUIT]`.
    public static RelocatedMenus plan(@Unmodifiable List<AppMenu> declared) {
        Objects.requireNonNull(declared, "declared");
        var about = new ArrayList<AppMenuItem>(1);
        var preferences = new ArrayList<AppMenuItem>(1);
        var appSpecific = new ArrayList<AppMenuItem>(2);
        var quit = new ArrayList<AppMenuItem>(1);
        var remaining = new ArrayList<AppMenu>(declared.size());

        for (var menu : declared) {
            var filtered = extractAndFilter(menu.items(), about, preferences, appSpecific, quit);
            var collapsed = collapseSeparators(filtered);
            if (!collapsed.isEmpty()) {
                remaining.add(new AppMenu(menu.title(), collapsed));
            }
        }

        var appItems = new ArrayList<AppMenuItem>();
        appItems.addAll(about);
        if (!about.isEmpty() && (!preferences.isEmpty() || !appSpecific.isEmpty() || !quit.isEmpty())) {
            appItems.add(SEPARATOR);
        }
        appItems.addAll(preferences);
        appItems.addAll(appSpecific);
        if ((!preferences.isEmpty() || !appSpecific.isEmpty()) && !quit.isEmpty()) {
            appItems.add(SEPARATOR);
        }
        appItems.addAll(quit);
        return new RelocatedMenus(appItems, remaining);
    }

    /// Recursively extracts leaf items bearing a non-NONE {@link AppMenuRole} and prunes empty submenus.
    private static List<AppMenuItem> extractAndFilter(
            List<AppMenuItem> items,
            List<AppMenuItem> about,
            List<AppMenuItem> preferences,
            List<AppMenuItem> appSpecific,
            List<AppMenuItem> quit) {
        var kept = new ArrayList<AppMenuItem>(items.size());
        for (var item : items) {
            if (item.separator()) {
                kept.add(item);
                continue;
            }
            if (item.children().isEmpty()) {
                switch (item.role()) {
                    case ABOUT -> about.add(item);
                    case PREFERENCES -> preferences.add(item);
                    case APPLICATION_SPECIFIC -> appSpecific.add(item);
                    case QUIT -> quit.add(item);
                    case NONE -> kept.add(item);
                }
            } else {
                var children = collapseSeparators(extractAndFilter(item.children(), about, preferences, appSpecific, quit));
                if (!children.isEmpty()) {
                    kept.add(new AppMenuItem(item.id(), item.label(), item.shortcut(),
                            item.disabled(), item.checked(), false, children, item.role()));
                }
            }
        }
        return kept;
    }

    /// Removes leading, trailing, and duplicate adjacent separators; drops menus with zero non-separator items.
    private static List<AppMenuItem> collapseSeparators(List<AppMenuItem> items) {
        var result = new ArrayList<AppMenuItem>(items.size());
        boolean lastWasSeparator = true;
        for (var item : items) {
            if (item.separator()) {
                if (!lastWasSeparator) {
                    result.add(item);
                    lastWasSeparator = true;
                }
            } else {
                result.add(item);
                lastWasSeparator = false;
            }
        }
        while (!result.isEmpty() && result.getLast().separator()) {
            result.removeLast();
        }
        return result;
    }
}
