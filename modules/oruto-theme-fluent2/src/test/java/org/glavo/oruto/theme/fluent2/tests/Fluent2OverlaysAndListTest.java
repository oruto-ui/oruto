package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.fluent2.component.Fluent2ContentDialog;
import org.glavo.oruto.theme.fluent2.component.Fluent2ContentDialogDefaultButton;
import org.glavo.oruto.theme.fluent2.component.Fluent2ContentDialogResult;
import org.glavo.oruto.theme.fluent2.component.Fluent2ContentDialogWidget;
import org.glavo.oruto.theme.fluent2.component.Fluent2Expander;
import org.glavo.oruto.theme.fluent2.component.Fluent2Flyout;
import org.glavo.oruto.theme.fluent2.component.Fluent2FlyoutWidget;
import org.glavo.oruto.theme.fluent2.component.Fluent2ListItem;
import org.glavo.oruto.theme.fluent2.component.Fluent2ListItemWidget;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.PopoverController;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.tests.Fluent2TestFonts;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@link Fluent2ContentDialogWidget}, {@link Fluent2FlyoutWidget}, and {@link Fluent2ListItemWidget}.
@NotNullByDefault
final class Fluent2OverlaysAndListTest {
    private static boolean containsColor(HeadlessTestPlatform h, Color target, int tolerance) {
        int tr = Math.round(target.toSRGB().c0() * 255f);
        int tg = Math.round(target.toSRGB().c1() * 255f);
        int tb = Math.round(target.toSRGB().c2() * 255f);
        try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
            var seg = px.segment();
            for (long i = 0; i < seg.byteSize(); i += 4) {
                int r = seg.get(ValueLayout.JAVA_BYTE, i) & 0xFF;
                int g = seg.get(ValueLayout.JAVA_BYTE, i + 1) & 0xFF;
                int b = seg.get(ValueLayout.JAVA_BYTE, i + 2) & 0xFF;
                if (Math.abs(r - tr) <= tolerance && Math.abs(g - tg) <= tolerance && Math.abs(b - tb) <= tolerance) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void contentDialogHandlesDefaultEnterEscapeVetoAndFocusRestore() {
        var open = Signal.ofBoolean(false);
        var allowClose = new AtomicBoolean(true);
        var result = new AtomicReference<>(Fluent2ContentDialogResult.NONE);
        var primaryClicks = new AtomicInteger(0);
        var controller = new DialogController();
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());

        try (var h = HeadlessTestPlatform.create(new Size(800, 600), 1f, Color.WHITE)) {
            var trigger = ActionButtonWidget.of("Open dialog", () -> open.set(true));
            var dialog = Fluent2ContentDialogWidget.controlled(open, open::set, "Save changes?", Text.of("Unsaved edits"))
                    .controller(controller)
                    .primaryButtonText("Save")
                    .secondaryButtonText("Discard")
                    .closeButtonText("Cancel")
                    .defaultButton(Fluent2ContentDialogDefaultButton.PRIMARY)
                    .onPrimaryClick(primaryClicks::incrementAndGet)
                    .onResult(result::set)
                    .onCloseRequest(allowClose::get);
            var root = ColumnWidget.create().children(trigger, dialog);
            h.mount(root, env);
            h.commit();

            // Focus trigger, open dialog, verify focus moves into dialog and Enter triggers primary.
            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(trigger), FocusOrigin.KEYBOARD));
            h.commit();
            open.set(true);
            h.commit();
            assertTrue(dialog.isOpen());
            assertNotSame(trigger, Objects.requireNonNull(h.runtime().focusManager().currentFocus()).widget());

            h.pressKey(PhysicalKey.ENTER, 0, null);
            h.commit();
            assertFalse(dialog.isOpen());
            assertEquals(1, primaryClicks.get());
            assertEquals(Fluent2ContentDialogResult.PRIMARY, result.get());
            assertSame(trigger, Objects.requireNonNull(h.runtime().focusManager().currentFocus()).widget());

            // Reopen with close veto active: Escape and controller.close() must keep it open.
            open.set(true);
            h.commit();
            allowClose.set(false);
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertTrue(dialog.isOpen(), "Escape must honor onCloseRequest veto");
            assertFalse(controller.close(), "Controller close must honor onCloseRequest veto");
            assertTrue(dialog.isOpen());

            // Lift veto and press Escape: closes with NONE and restores focus.
            allowClose.set(true);
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertFalse(dialog.isOpen());
            assertEquals(Fluent2ContentDialogResult.NONE, result.get());
            assertSame(trigger, Objects.requireNonNull(h.runtime().focusManager().currentFocus()).widget());

            // Reopen and verify imperative DialogController.close() delegates through the live attachment.
            open.set(true);
            h.commit();
            assertTrue(controller.isAttached());
            assertTrue(controller.close());
            h.commit();
            assertFalse(dialog.isOpen());
            assertSame(trigger, Objects.requireNonNull(h.runtime().focusManager().currentFocus()).widget());
        }
    }

    @Test
    void flyoutDismissesOnEscapeAndOutsideClickAndMenuRunsAction() {
        var open = Signal.ofBoolean(false);
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE)) {
            var anchor = ActionButtonWidget.of("Options", () -> open.set(!open.peek()));
            var flyout = Fluent2FlyoutWidget.controlled(open, open::set, anchor, () -> Box.create().size(180f, 80f));
            h.mount(flyout, env);
            h.commit();

            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(anchor), FocusOrigin.KEYBOARD));
            h.commit();
            open.set(true);
            h.commit();
            assertTrue(flyout.isOpen());

            // Escape closes flyout and restores focus to anchor.
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertFalse(flyout.isOpen());
            assertSame(anchor, Objects.requireNonNull(h.runtime().focusManager().currentFocus()).widget());

            // Clicking outside the flyout panel dismisses it.
            open.set(true);
            h.commit();
            assertTrue(flyout.isOpen());
            h.click(560f, 400f);
            h.commit();
            assertFalse(flyout.isOpen());
        }

        var ran = new AtomicBoolean(false);
        try (var h = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE)) {
            var menuAnchor = ActionButtonWidget.of("Menu", () -> {});
            var menuFlyout = Fluent2FlyoutWidget.menu(menuAnchor, List.of(
                    MenuItem.of("Rename", () -> ran.set(true)),
                    MenuItem.separator(),
                    MenuItem.disabled("Disabled")));
            menuAnchor.onClick(menuFlyout::toggle);
            h.mount(menuFlyout, env);
            h.commit();

            menuFlyout.open();
            h.commit();
            assertTrue(menuFlyout.isOpen());
            var renameBtn = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.MENU_ITEM, "Rename"));
            h.click(renameBtn);
            h.commit();
            assertTrue(ran.get());
            assertFalse(menuFlyout.isOpen());
        }
    }

    @Test
    void listItemRendersAccentPillSupportsInteractionsAndVirtualList() {
        for (Theme theme : List.of(Fluent2Theme.light(), Fluent2Theme.dark(), Fluent2Theme.highContrast())) {
            try (var h = HeadlessTestPlatform.create(new Size(240, 48), 1f, theme.palette().canvas())) {
                var row = Fluent2ListItemWidget.of("Appearance")
                        .icon(StandardIcon.EYE)
                        .selected(true);
                h.mount(row, theme.environment());
                assertTrue(containsColor(h, theme.palette().accent(), 10),
                        "Selected Fluent2ListItemWidget must render Accent pill in " + theme.appearance());
            }
        }

        var clicks = new AtomicInteger(0);
        var selected = Signal.ofBoolean(true);
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE)) {
            var row = Fluent2ListItemWidget.of("System")
                    .selected(selected)
                    .depth(1)
                    .onClick(clicks::incrementAndGet);
            h.mount(row, env);
            h.commit();

            var node = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "System"));
            assertTrue(node.hasFlag(SemanticFlag.SELECTED));
            h.click(node);
            assertEquals(1, clicks.get());
            h.performAction(node, SemanticAction.CLICK);
            assertEquals(2, clicks.get());
            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(row), FocusOrigin.KEYBOARD));
            h.pressKey(PhysicalKey.ENTER, 0, null);
            assertEquals(3, clicks.get());
        }

        // Verify clean usage inside VirtualListWidget.
        var activeRow = Signal.of(1);
        var items = List.of("Alpha", "Beta", "Gamma", "Delta");
        try (var h = HeadlessTestPlatform.create(new Size(320, 160), 1f, Color.WHITE)) {
            var vlist = VirtualListWidget.of(Signal.of(items), s -> s, (labelSig, idxSig) ->
                    Fluent2ListItemWidget.of(labelSig.peek())
                            .selected(Signal.computedBoolean(() -> activeRow.get() == idxSig.get()))
                            .onClick(() -> activeRow.set(idxSig.peek())), 36f);
            h.mount(vlist, env);
            h.commit();

            var gamma = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Gamma"));
            assertFalse(gamma.hasFlag(SemanticFlag.SELECTED));
            h.click(gamma);
            h.commit();
            assertEquals(2, activeRow.peek());
            gamma = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Gamma"));
            assertTrue(gamma.hasFlag(SemanticFlag.SELECTED));
        }
    }

    @Test
    void declarativeOverlayAndListSpecsMaterializeFreshInstances() {
        var specs = List.of(
                Fluent2ContentDialog.of("Title", Text.of("Body")).primaryButtonText("OK"),
                Fluent2Flyout.of(ActionButton.of("Open", () -> {}), () -> Box.create()),
                Fluent2ListItem.of("Row").icon(StandardIcon.INFO).selected(true)
        );
        for (var spec : specs) {
            assertNotSame(spec.materialize(), spec.materialize());
        }
    }

    @Test
    void dialogAndFlyoutControllerFactoriesOpenAndCloseWithoutRecursion() {
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        var dialogCtrl = new DialogController();
        var flyoutCtrl = new PopoverController();
        var menuCtrl = new PopoverController();

        try (var h = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE)) {
            var dialog = Fluent2ContentDialog.of(dialogCtrl, "Confirm", Text.of("Body")).materialize();
            h.mount(dialog, env);
            dialogCtrl.open();
            h.commit();
            assertTrue(dialogCtrl.isOpen());
            assertTrue(dialogCtrl.close());
            h.commit();
            assertFalse(dialogCtrl.isOpen());
        }

        try (var h = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE)) {
            var flyout = Fluent2Flyout.of(flyoutCtrl, ActionButton.of("Open", flyoutCtrl::toggle),
                    () -> Box.create().size(120, 60)).materialize();
            h.mount(flyout, env);
            flyoutCtrl.open();
            h.commit();
            assertTrue(flyoutCtrl.isOpen());
            flyoutCtrl.close();
            h.commit();
            assertFalse(flyoutCtrl.isOpen());
        }

        try (var h = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE)) {
            var menu = Fluent2Flyout.menu(menuCtrl, ActionButton.of("Menu", menuCtrl::toggle), List.of(
                    MenuItem.checkbox("Check", true, () -> {}),
                    MenuItem.submenu("More", List.of(MenuItem.of("Nested", () -> {})))
            )).materialize();
            h.mount(menu, env);
            menuCtrl.open();
            h.commit();
            assertTrue(menuCtrl.isOpen());
            assertNotNull(h.findByRoleAndName(SemanticRole.MENU_ITEM, "Check"));
            menuCtrl.close();
            h.commit();
            assertFalse(menuCtrl.isOpen());
        }
    }

    @Test
    void expanderExposesSingleFocusStop() {
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        var expander = Fluent2Expander.of("Appearance", Text.of("Theme options")).materialize();
        try (var h = HeadlessTestPlatform.create(new Size(480, 240), 1f, Color.WHITE)) {
            h.mount(expander, env);
            h.commit();
            var fm = h.runtime().focusManager();
            assertTrue(fm.moveFocusNext(FocusOrigin.KEYBOARD));
            var first = fm.currentFocus();
            assertNotNull(first);
            fm.moveFocusNext(FocusOrigin.KEYBOARD);
            assertSame(first.widget(), Objects.requireNonNull(fm.currentFocus()).widget(),
                    "Fluent2Expander header must have a single Tab stop with no nested focusable chevron button");
        }
    }
}
