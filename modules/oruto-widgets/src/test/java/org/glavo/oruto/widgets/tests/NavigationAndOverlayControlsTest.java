package org.glavo.oruto.widgets.tests;
import org.glavo.oruto.core.toast.ToastController;
import org.glavo.oruto.core.toast.ToastRequest;

import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.*;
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
        for (var mode : List.of(WritingMode.HORIZONTAL_TB, WritingMode.VERTICAL_LR, WritingMode.VERTICAL_RL)) {
            try (var app = host()) {
                var retained = BoxWidget.create();
                var tabs = TabsWidget.of(List.of(TabItem.of(1, "One", () -> retained),
                        new TabItem<>(2, "Disabled", null, true, BoxWidget::create),
                        TabItem.of(3, "Three", BoxWidget::create)), 1);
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
            var box = ComboBoxWidget.of(List.of("Alpha", "Bravo", "Brook", "Charlie"), "Alpha");
            app.mount(ColumnWidget.create().children(box.testTag("choice"), Button.of("Behind")));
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
            var wrapped = new ContextMenuWidget(button, List.of(MenuItem.of("Open", calls::incrementAndGet)));
            app.mount(wrapped);
            app.pressKey(TAB, 0, null);
            var b = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "File")).bounds();
            var ui = app.runtime();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    b.centerX(), b.centerY(), 1, 0, 0, false, 2, 2, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.UP,
                    b.centerX(), b.centerY(), 1, 0, 0, false, 2, 0, 0, app.nowNanos(),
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
            var menu = MenuWidget.of("Actions", List.of(MenuItem.of("Start", () -> {}),
                    MenuItem.separator(), MenuItem.disabled("Disabled"),
                    MenuItem.of("Accept",
                            org.glavo.oruto.core.input.KeyboardAccelerator.primary(org.glavo.oruto.core.input.PhysicalKey.K),
                            calls::incrementAndGet)));
            app.mount(RowWidget.create().children(menu.testTag("menu"), Button.of("Outside").testTag("outside")));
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

    /// Overflowing ComboBox scrolls via wheel without recentering on hover, and ignores right-click activation.
    @Test void comboWheelScrollAndRightClickIgnored() {
        var items = java.util.stream.IntStream.rangeClosed(1, 20).mapToObj(i -> "Item " + i).toList();
        var combo = ComboBoxWidget.of(items, "Item 1");
        try (var app = host()) {
            app.mount(ColumnWidget.create().children(combo.testTag("combo")));
            var trigger = app.requireByTestTag("combo").bounds();
            var ui = app.runtime();
            // Right-click must not open the dropdown.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    trigger.centerX(), trigger.centerY(), 1, 0, 0, false, 2, 2, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            assertFalse(combo.isExpanded());
            app.click(app.requireByTestTag("combo"));
            assertTrue(combo.isExpanded());
            // Scroll down so early items move out of view.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    trigger.centerX(), trigger.maxY() + 20, 0, 0, 120, false, 0, 0, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            assertNull(app.findByRoleAndName(SemanticRole.LIST_ITEM, "Item 1"));
            var visibleItem = requireNonNull(app.findAll(n -> n.role() == SemanticRole.LIST_ITEM).getFirst());
            String firstLabel = visibleItem.name();
            // Hovering the first visible item must not recenter/scroll back toward Item 1.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    visibleItem.bounds().centerX(), visibleItem.bounds().centerY(), 0, 0, 0, false, 0, 0, 0,
                    app.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            assertEquals(firstLabel, app.findAll(n -> n.role() == SemanticRole.LIST_ITEM).getFirst().name());
        }
    }

    /// Tabs body remains bounded to its parent container height without overflowing.
    @Test void tabsBoundedHeight() {
        var tabs = TabsWidget.of(List.of(TabItem.of(0, "One", () -> BoxWidget.create().size(200, 100))), 0);
        try (var app = host()) {
            // Wrap in Column so the root's tight viewport constraint does not override the 180px box.
            app.mount(ColumnWidget.create().children(BoxWidget.create().size(300, 180).child(tabs)));
            var bounds = requireNonNull(tabs.layoutGeometry()).snappedLogicalBounds();
            assertTrue(bounds.height() <= 180f, "Expected tabs height <= 180, got " + bounds.height());
            var panel = requireNonNull(app.findByRoleAndName(SemanticRole.TAB_PANEL, "One"));
            assertTrue(panel.bounds().maxY() <= 180f, "Expected panel maxY <= 180, got " + panel.bounds().maxY());
        }
    }

    /// A ComboBox inside nested containers opens its dropdown directly below the trigger without double-counting offsets.
    @Test void comboPopupAlignedUnderNestedTrigger() {
        var combo = ComboBoxWidget.of(List.of("Follow OS", "Light", "Dark"), "Follow OS").testTag("nested");
        try (var app = host()) {
            app.mount(ColumnWidget.create().children(BoxWidget.create().child(
                    RowWidget.create().children(BoxWidget.create().width(180), combo))));
            var trigger = app.requireByTestTag("nested").bounds();
            app.click(app.requireByTestTag("nested"));
            var item = requireNonNull(app.findByRoleAndName(SemanticRole.LIST_ITEM, "Light"));
            assertTrue(item.bounds().x() >= trigger.x() - 1f && item.bounds().x() <= trigger.x() + 1f,
                    "Expected dropdown x near " + trigger.x() + ", got " + item.bounds().x());
        }
    }

    /// Menus with short separators still allow scrolling to and activating the very last item.
    @Test void popupChoiceWithSeparatorsReachesBottomItem() {
        var clicked = new AtomicInteger();
        var items = new java.util.ArrayList<MenuItem>();
        for (int i = 0; i < 12; i++) {
            items.add(MenuItem.of("Action " + i, () -> {}));
            if (i % 2 == 1) items.add(MenuItem.separator());
        }
        items.add(MenuItem.of("Last item", clicked::incrementAndGet));
        var menu = MenuWidget.of("Actions", items);
        try (var app = host()) {
            app.mount(ColumnWidget.create().children(menu.testTag("sepMenu")));
            app.click(app.requireByTestTag("sepMenu"));
            var ui = app.runtime();
            var trigger = app.requireByTestTag("sepMenu").bounds();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    trigger.centerX(), trigger.maxY() + 20, 0, 0, 2000, false, 0, 0, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            var last = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Last item"));
            app.click(last);
            assertEquals(1, clicked.get());
        }
    }

    /// Re-opening a context menu via right-click outside the first menu preserves the prior focus target.
    @Test void contextMenuReRightClickPreservesPreviousFocus() {
        try (var app = host()) {
            var a = Button.of("A");
            var b = Button.of("B");
            var wrapped = new ContextMenuWidget(RowWidget.create().children(a, b),
                    List.of(MenuItem.of("Copy", () -> {})));
            app.mount(wrapped);
            app.pressKey(TAB, 0, null);
            assertEquals(new FocusTarget(a), app.runtime().focusManager().currentFocus());
            var boxA = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "A")).bounds();
            var boxB = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "B")).bounds();
            var ui = app.runtime();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    boxA.centerX(), boxA.centerY(), 1, 0, 0, false, 2, 2, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.UP,
                    boxA.centerX(), boxA.centerY(), 1, 0, 0, false, 2, 0, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            assertTrue(wrapped.menu().isExpanded());
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    boxB.centerX(), boxB.centerY(), 1, 0, 0, false, 2, 2, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.UP,
                    boxB.centerX(), boxB.centerY(), 1, 0, 0, false, 2, 0, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            assertTrue(wrapped.menu().isExpanded());
            app.pressKey(ESCAPE, 0, null);
            app.commit();
            assertFalse(wrapped.menu().isExpanded());
            assertEquals(new FocusTarget(a), ui.focusManager().currentFocus());
        }
    }

    /// ContextMenu without prior focus clears focus on dismiss, and keyboard END keeps separator menu bottom visible.
    @Test void contextMenuClearsFocusWhenUnfocusedAndSeparatorMenuEndVisible() {
        try (var app = host()) {
            var target = BoxWidget.create().size(120, 80).hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
            var wrapped = new ContextMenuWidget(target, List.of(MenuItem.of("One", () -> {}),
                    MenuItem.separator(), MenuItem.of("Two", () -> {})));
            app.mount(wrapped);
            var ui = app.runtime();
            assertNull(ui.focusManager().currentFocus());
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    20, 20, 1, 0, 0, false, 2, 2, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.UP,
                    20, 20, 1, 0, 0, false, 2, 0, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            assertTrue(wrapped.menu().isExpanded());
            app.pressKey(ESCAPE, 0, null);
            app.commit();
            assertNull(ui.focusManager().currentFocus());
        }
        var items = new java.util.ArrayList<MenuItem>();
        items.add(MenuItem.of("Item 0", () -> {}));
        items.add(MenuItem.separator());
        items.add(MenuItem.of("Item 2", () -> {}));
        items.add(MenuItem.separator());
        for (int i = 4; i <= 12; i++) items.add(MenuItem.of("Item " + i, () -> {}));
        var menu = MenuWidget.of("SepEnd", items);
        try (var app = host()) {
            app.mount(ColumnWidget.create().children(menu.testTag("sepEnd")));
            app.click(app.requireByTestTag("sepEnd"));
            app.pressKey(END, 0, null);
            app.commit();
            assertNotNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Item 12"));
        }
    }

    /// Vertical controls and radio options follow the top-to-bottom inline axis.
    @Test void verticalControls() {
        for (var mode : List.of(WritingMode.VERTICAL_LR, WritingMode.VERTICAL_RL)) {
            var env = Environment.empty().with(Environment.WRITING_MODE, mode)
                    .with(org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain());
            try (var app = host()) {
                var radios = RadioGroupWidget.of(List.of(new RadioOption<>(1, "First", false),
                        new RadioOption<>(2, "Next", false)), 1);
                var queue = new ToastController();
                var button = ActionButtonWidget.of("Action", () -> {});
                var body = RowWidget.create().children(TooltipWidget.of(button, "Hint").openDelayMillis(0),
                        CheckboxWidget.of("Check"), ToggleSwitchWidget.of("Switch"), radios,
                        DisclosureWidget.of("Open", BoxWidget.create()));
                app.mount(ToastHostWidget.of(queue, body), env);
                var a = requireNonNull(app.findByRoleAndName(SemanticRole.RADIO, "First")).bounds();
                var b = requireNonNull(app.findByRoleAndName(SemanticRole.RADIO, "Next")).bounds();
                assertFalse(a.isEmpty());
                assertFalse(b.isEmpty());
                assertEquals(a.x(), b.x());
                assertEquals(a.width(), b.width());
                assertEquals(a.maxY(), b.y(), 0.001f);
                queue.show(ToastRequest.info("Saved"));
                app.commit();
                var card = requireNonNull(app.findByRoleAndName(SemanticRole.STATUS, "Saved")).bounds();
                assertTrue(card.height() > card.width());
                var bounds = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Action")).bounds();
                app.movePointer(bounds.centerX(), bounds.centerY(), PointerKind.MOUSE);
                app.commit();
                try (var pixels = app.renderPixels(org.glavo.oruto.scene.resource.SceneRenderResources.EMPTY)) {
                    assertTrue(pixels.width() > 0);
                }
            }
            try (var app = host()) {
                var editor = org.glavo.oruto.widgets.editor.TextEditorWidget.of("column ".repeat(500));
                app.mount(editor, env);
                var ui = app.runtime();
                float before = editor.scrollX();
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    50, 50, 0, 0, 120, false, 0, 0, 0, app.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
                app.commit();
                assertEquals(mode == WritingMode.VERTICAL_LR, editor.scrollX() > before);
                assertNotEquals(before, editor.scrollX());
            }
        }
    }

}
