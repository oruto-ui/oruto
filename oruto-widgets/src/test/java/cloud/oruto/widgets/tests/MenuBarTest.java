package cloud.oruto.widgets.tests;
import cloud.oruto.spi.host.AppMenu;
import cloud.oruto.spi.host.AppMenuCapability;

import org.jetbrains.annotations.*;
import static cloud.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.PointerKind;
import cloud.oruto.core.semantics.SemanticFlag;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.widgets.*;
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
            var leaf = MenuItem.checkbox("Enabled", "Cmd+E", true, calls::incrementAndGet);
            app.mount(Column.create().children(MenuBar.of(List.of(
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
            var bar = MenuBar.of(List.of(new MenuBarMenu("File", List.of(MenuItem.of("Save", calls::incrementAndGet)))));
            app.mount(Column.create().children(bar), Environment.empty().with(Environment.APP_MENU, bridge));
            assertEquals(1, calls.get());
            assertEquals(0, requireNonNull(bar.layoutGeometry()).snappedLogicalBounds().height());
        }
        assertEquals(1, cleared.get());
    }

    /// Nested choices in a vertical menu occupy adjacent columns and remain clickable.
    @Test void verticalSubmenu() {
        try (var app = host()) {
            var calls = new AtomicInteger();
            var bar = MenuBar.of(List.of(new MenuBarMenu("View", List.of(MenuItem.submenu("Language", List.of(
                    MenuItem.of("Auto", () -> {}), MenuItem.of("English", calls::incrementAndGet)))))));
            app.mount(cloud.oruto.core.widgets.Row.create().children(bar),
                    Environment.empty().with(Environment.WRITING_MODE, cloud.oruto.text.WritingMode.VERTICAL_LR));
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
}
