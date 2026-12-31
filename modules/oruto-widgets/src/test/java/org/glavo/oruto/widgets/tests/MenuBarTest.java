package org.glavo.oruto.widgets.tests;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.spi.host.AppMenu;
import org.glavo.oruto.spi.host.AppMenuCapability;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;


/// Deterministic desktop interactions.
@NotNullByDefault
final class MenuBarTest {
    /// Creates a fixed logical viewport.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 320), 1, Color.WHITE);
    }

    /// Switches triggers and invokes a command in a flyout.
    @Test void navigate() {
        try (var app = host()) {
            var calls = new AtomicInteger();
            var leaf = MenuItem.checkbox("Enabled",
                    org.glavo.oruto.core.input.KeyboardAccelerator.of(
                            org.glavo.oruto.core.input.PhysicalKey.E,
                            org.glavo.oruto.core.input.KeyEvent.META),
                    true, calls::incrementAndGet);
            app.mount(ColumnWidget.create().children(MenuBarWidget.of(List.of(
                    new MenuBarMenu("File", List.of(MenuItem.of("Save", calls::incrementAndGet))),
                    new MenuBarMenu("View", List.of(MenuItem.submenu("More", List.of(leaf))))))));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "File")));
            assertNotNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Save"));
            var view = requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "View")).bounds();
            app.movePointer(view.centerX(), view.centerY(), PointerKind.MOUSE);
            assertNotNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "More"));
            app.pressKey(RIGHT, 0, null);
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Enabled")).hasFlag(SemanticFlag.CHECKED));
            app.pressKey(LEFT, 0, null);
            assertNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Enabled"));
            var more = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "More")).bounds();
            app.movePointer(more.centerX(), more.centerY(), PointerKind.MOUSE);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Enabled")));
            assertEquals(1, calls.get());
            app.pressKey(DOWN, 0, null);
            app.pressKey(ESCAPE, 0, null);
            assertNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "More"));
        }
    }

    /// Checks command routing and cleanup for a platform-owned menu.
    @Test void nativeLifecycle() {
        var calls = new AtomicInteger();
        var cleared = new AtomicInteger();
        var bridge = new AppMenuCapability() {
            @Override public void setApplicationMenu(List<AppMenu> menus, java.util.function.Consumer<String> callback) {
                callback.accept(menus.getFirst().items().getFirst().id());
            }
            @Override public void clearApplicationMenu() { cleared.incrementAndGet(); }
        };
        try (var app = host()) {
            var bar = MenuBarWidget.of(List.of(new MenuBarMenu("File", List.of(MenuItem.of("Save", calls::incrementAndGet)))));
            app.mount(ColumnWidget.create().children(bar), Environment.empty().with(Environment.APP_MENU, bridge));
            assertEquals(1, calls.get());
            assertEquals(0, requireNonNull(bar.layoutGeometry()).snappedLogicalBounds().height());
        }
        assertEquals(1, cleared.get());
    }

    /// Nested choices in a vertical menu occupy adjacent columns and remain clickable.
    @Test void verticalSubmenu() {
        try (var app = host()) {
            var calls = new AtomicInteger();
            var bar = MenuBarWidget.of(List.of(new MenuBarMenu("View", List.of(MenuItem.submenu("Language", List.of(
                    MenuItem.of("Auto", () -> {}), MenuItem.of("English", calls::incrementAndGet)))))));
            app.mount(org.glavo.oruto.core.widgets.RowWidget.create().children(bar),
                    Environment.empty().with(Environment.WRITING_MODE, org.glavo.oruto.text.WritingMode.VERTICAL_LR));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "View")));
            var language = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Language")).bounds();
            app.movePointer(language.centerX(), language.centerY(), PointerKind.MOUSE);
            var first = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Auto")).bounds();
            var second = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "English"));
            assertTrue(second.bounds().x() >= first.maxX());
            assertEquals(first.y(), second.bounds().y());
            app.click(second);
            assertEquals(1, calls.get());
        }
    }

    private static MenuBarWidget viewBar(String command) {
        return MenuBarWidget.of(List.of(new MenuBarMenu("View", List.of(
                MenuItem.submenu("More", List.of(MenuItem.of(command, () -> {})))))));
    }

    @Test void menuBarTriggerSizingIsCompactAndSymmetric() {
        for (var density : Density.values()) try (var app = host()) {
            var theme = Themes.light().withDensity(density);
            var standalone = MenuWidget.of("View", List.of(MenuItem.of("Save", () -> {})));
            app.mount(ColumnWidget.create().children(viewBar("Save"), standalone), Environment.empty().with(Theme.KEY, theme));
            var trigger = requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "View")).bounds();
            assertEquals(theme.height(ControlSize.S), trigger.height());
            assertTrue(trigger.width() < requireNonNull(standalone.layoutGeometry()).snappedLogicalBounds().width());
        }
    }

    @Test void submenuSizesIndependentlyFromRootPanel() {
        String command = "A Very Long Submenu Command Label";
        try (var app = HeadlessTestPlatform.create(new Size(720, 320), 1, Color.WHITE)) {
            app.mount(ColumnWidget.create().children(viewBar(command)));
            var trigger = requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "View"));
            app.click(trigger);
            var row = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "More")).bounds();
            app.pressKey(RIGHT, 0, null);
            var child = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, command)).bounds();
            assertEquals(156f, row.width());
            assertTrue(child.width() > row.width() + 40);
            assertEquals(row.y(), child.y());
            assertEquals(row.maxX() + 2, child.x());
            assertEquals(trigger.bounds().maxY() + 6, row.y());
        }
    }

    @Test void adaptiveLeadingGutterAndPanelPadding() {
        try (var app = host()) {
            var menu = MenuWidget.of("File", List.of(MenuItem.of("New", () -> {}), MenuItem.separator(),
                    MenuItem.checkbox("Visible", true, () -> {})));
            app.mount(ColumnWidget.create().children(menu));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "File")));
            var parts = menu.subParts();
            var panel = parts.getFirst().localBounds();
            var first = parts.get(1).localBounds();
            assertEquals(2 * Themes.light().height(ControlSize.S) + 9 + 8, panel.height());
            assertEquals(panel.y() + 4, first.y());
            assertEquals(panel.x(), first.x());
            assertEquals(panel.width(), first.width());
            assertEquals(panel.maxY() - 4, parts.getLast().localBounds().maxY());
        }
        assertEquals(16f, flyoutWidth(true) - flyoutWidth(false));
    }

    private static float flyoutWidth(boolean checked) {
        String command = "A Very Long Submenu Command Label";
        try (var app = HeadlessTestPlatform.create(new Size(720, 320), 1, Color.WHITE)) {
            var leaf = MenuItem.checkbox(command, checked, () -> {});
            var branch = MenuItem.submenu("More", List.of(leaf));
            app.mount(ColumnWidget.create().children(MenuBarWidget.of(List.of(new MenuBarMenu("View", List.of(branch))))));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "View")));
            app.pressKey(RIGHT, 0, null);
            return requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, command)).bounds().width();
        }
    }

    @Test void rtlSubmenuOpensToLeft() {
        try (var app = host()) {
            app.mount(RowWidget.create().children(BoxWidget.create().width(310), viewBar("Open")), Environment.empty()
                    .with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            var trigger = requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "View"));
            app.click(trigger);
            var parent = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "More")).bounds();
            app.pressKey(RIGHT, 0, null);
            var child = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Open")).bounds();
            assertEquals(trigger.bounds().maxX(), parent.maxX());
            assertEquals(parent.x() - 2, child.maxX());
        }
    }
}
