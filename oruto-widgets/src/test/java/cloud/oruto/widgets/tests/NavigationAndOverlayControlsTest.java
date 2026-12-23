package cloud.oruto.widgets.tests;

import static cloud.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.PointerKind;
import cloud.oruto.core.input.StylusTool;
import cloud.oruto.core.semantics.SemanticFlag;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.text.WritingMode;
import cloud.oruto.widgets.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Semantic interaction tests independent of pixel positions.
@NotNullByDefault
final class NavigationAndOverlayControlsTest {
    /// Room for multiple menu entries in both writing modes.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 320), 1, Color.WHITE);
    }

    /// Automatic activation follows the inline axis. Manual mode keeps the page until confirmation.
    @Test void pages() {
        for (var mode : List.of(WritingMode.HORIZONTAL_TB, WritingMode.VERTICAL_LR)) {
            try (var app = host()) {
                var retained = Box.create();
                var tabs = Tabs.of(List.of(TabItem.of(1, "One", () -> retained),
                        new TabItem<>(2, "Disabled", null, true, Box::create),
                        TabItem.of(3, "Three", Box::create)), 1);
                app.mount(tabs, Environment.empty().with(Environment.WRITING_MODE, mode));
                app.pressKey(TAB, 0, null);
                assertEquals(new FocusTarget(tabs.bar(), tabs.bar().part(0)), app.runtime().focusManager().currentFocus());
                app.pressKey(mode.isVertical() ? DOWN : RIGHT, 0, null);
                assertEquals(3, tabs.selectedKey());
                assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.TAB, "Three")).hasFlag(SemanticFlag.SELECTED));
                assertNotNull(app.findByRoleAndName(SemanticRole.TAB_PANEL, "Three"));
                tabs.activationMode(TabActivationMode.MANUAL);
                app.pressKey(HOME, 0, null);
                assertEquals(3, tabs.selectedKey());
                app.pressKey(ENTER, 0, null);
                assertEquals(1, tabs.selectedKey());
                assertTrue(retained.isMounted());
                app.pressKey(END, 0, null);
                app.pressKey(SPACE, 0, null);
                assertEquals(3, tabs.selectedKey());
            }
        }
    }

    /// A popup obscures the covered sibling while retaining its own option identities.
    @Test void options() {
        try (var app = host()) {
            var box = ComboBox.of(List.of("Alpha", "Bravo", "Brook", "Charlie"), "Alpha");
            app.mount(Column.create().children(box.testTag("choice"), Button.of("Behind")));
            app.pressKey(TAB, 0, null);
            app.pressKey(DOWN, KeyEvent.ALT, null);
            assertTrue(app.requireByTestTag("choice").hasFlag(SemanticFlag.EXPANDED));
            app.pressKey(B, 0, "b");
            app.pressKey(R, 0, "r");
            app.pressKey(O, 0, "o");
            app.pressKey(ENTER, 0, null);
            assertEquals("Brook", box.value());
            app.pressKey(UP, 0, null);
            app.pressKey(HOME, 0, null);
            app.pressKey(ESCAPE, 0, null);
            assertFalse(box.isExpanded());
            assertEquals("Brook", box.value());
            assertEquals(new FocusTarget(box), app.runtime().focusManager().currentFocus());
            app.click(app.requireByTestTag("choice"));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.LIST_ITEM, "Alpha")));
            assertEquals("Alpha", box.value());
            app.pressKey(SPACE, 0, null);
            app.pressKey(TAB, 0, null);
            app.commit();
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Behind")).hasFlag(SemanticFlag.FOCUSED));
        }
    }

    /// A secondary press opens a menu without activating the target below it.
    @Test void contextPress() {
        try (var app = host()) {
            var calls = new AtomicInteger();
            var button = Button.of("File", () -> fail());
            var wrapped = new ContextMenu(button, List.of(MenuItem.of("Open", calls::incrementAndGet)));
            app.mount(wrapped);
            app.pressKey(TAB, 0, null);
            var b = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "File")).bounds();
            var ui = app.runtime();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    b.centerX(), b.centerY(), 1, 0, 0, false, 2, 2, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            assertTrue(wrapped.menu().isExpanded());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Open")));
            assertEquals(1, calls.get());
            assertEquals(new FocusTarget(button), ui.focusManager().currentFocus());
        }
    }

    /// Navigation skips unavailable commands and grouped separators.
    @Test void commands() {
        try (var app = host()) {
            var calls = new AtomicInteger();
            var menu = Menu.of("Actions", List.of(MenuItem.of("Start", () -> {}),
                    MenuItem.separator(), new MenuItem("Disabled", "", true, () -> fail()),
                    new MenuItem("Accept", "Ctrl+K", false, calls::incrementAndGet)));
            app.mount(Row.create().children(menu.testTag("menu"), Button.of("Outside").testTag("outside")));
            app.click(app.requireByTestTag("menu"));
            app.pressKey(DOWN, 0, null);
            assertEquals(3, menu.highlightedIndex());
            app.pressKey(ENTER, 0, null);
            assertEquals(1, calls.get());
            assertFalse(menu.isExpanded());
            assertEquals(new FocusTarget(menu), app.runtime().focusManager().currentFocus());
            app.pressKey(SPACE, 0, null);
            app.click(app.requireByTestTag("outside"));
            assertFalse(menu.isExpanded());
        }
    }
}
