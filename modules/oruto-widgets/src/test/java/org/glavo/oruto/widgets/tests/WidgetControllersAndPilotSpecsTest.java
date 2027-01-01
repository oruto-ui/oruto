package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Avatar;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.OverlayFocusRestorer;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.PopoverController;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.Sheet;
import org.glavo.oruto.widgets.SheetController;
import org.glavo.oruto.widgets.Spinner;
import org.junit.jupiter.api.Test;

/// Tests Slice 106C formal controllers, vertical pilot specs, and unified UI.* entry point.
final class WidgetControllersAndPilotSpecsTest {
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// A guarded restoration must not steal a new target or focus a later mount of the old widget.
    @Test
    void guardedFocusRestoreChecksOwnershipAndGeneration() {
        var first = BoxWidget.create().size(20, 20).focusable(true);
        var second = BoxWidget.create().size(20, 20).focusable(true);
        var root = RowWidget.create().children(first, second);
        var restore = new OverlayFocusRestorer();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 40), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0);
            var focus = ui.focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(first), FocusOrigin.KEYBOARD, false));
            restore.capture(root);
            assertTrue(focus.requestFocus(new FocusTarget(second), FocusOrigin.POINTER));
            assertFalse(restore.restore(root, true));
            assertEquals(new FocusTarget(second), focus.currentFocus());

            assertTrue(focus.requestFocus(new FocusTarget(first), FocusOrigin.KEYBOARD, false));
            restore.capture(root);
            focus.clearFocus();
            assertTrue(restore.restore(root, true));
            assertEquals(FocusOrigin.KEYBOARD, focus.currentFocusOrigin());
            assertFalse(focus.isFocusVisible());

            restore.capture(root);
            ui.unmount();
            ui.commitFrame(1);
            ui.mount(root);
            ui.commitFrame(2);
            assertFalse(restore.restore(root, false));
        }
    }

    @Test
    void dialogControllerPreMountOpenVetoAndLocaleHandoff() {
        var controller = new DialogController();
        var allowClose = new AtomicBoolean(false);
        var confirmed = new AtomicInteger();
        var locale = Signal.of("en");

        controller.open();
        assertTrue(controller.isOpen(), "Pre-mount open() records desired state");

        var root = Switch.of(locale, loc -> Stack.of(
                Text.of(loc),
                Dialog.of(controller, "Title " + loc, Text.of("Body"))
                        .actions("Confirm", "Cancel")
                        .confirmRole(ActionRole.DESTRUCTIVE)
                        .onCloseRequest(allowClose::get)
                        .onConfirm(confirmed::incrementAndGet)
        ));

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(640, 480), 1f, Color.WHITE);
            runtime.mount(root, env());
            runtime.commitFrame(0);
            assertTrue(controller.isAttached());
            assertTrue(controller.isOpen());

            assertFalse(controller.close(), "Vetoed close returns false");
            assertTrue(controller.isOpen());

            // Locale rebuild hands off DialogController seamlessly while preserving open state.
            locale.set("zh");
            assertDoesNotThrow(() -> runtime.commitFrame(16_000_000L));
            assertTrue(controller.isAttached());
            assertTrue(controller.isOpen());

            allowClose.set(true);
            assertTrue(controller.close());
            runtime.commitFrame(32_000_000L);
            assertFalse(controller.isOpen());

            runtime.unmount();
            runtime.commitFrame(48_000_000L);
            assertFalse(controller.isAttached());
            assertFalse(controller.close());
        }
    }

    @Test
    void duplicateDialogControllerInSameStackThrows() {
        var controller = new DialogController();
        var root = Stack.of(
                Dialog.of(controller, "A", Text.of("Body A")),
                Dialog.of(controller, "B", Text.of("Body B"))
        );
        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(640, 480), 1f, Color.WHITE);
            runtime.mount(root, env());
            assertThrows(IllegalStateException.class, () -> runtime.commitFrame(0));
        }
    }

    @Test
    void popoverAndSheetControllersLifecycleAndHandoff() {
        var popoverCtrl = new PopoverController();
        var sheetCtrl = new SheetController();
        var allowSheetClose = new AtomicBoolean(false);
        var branchKey = Signal.of("a");

        popoverCtrl.open();
        sheetCtrl.open(PresentationDetent.LARGE);
        assertTrue(popoverCtrl.isOpen());
        assertEquals(PresentationDetent.LARGE, sheetCtrl.activeDetent());

        var root = Switch.of(branchKey, k -> Stack.of(
                Popover.of(popoverCtrl, ActionButton.of("Open", popoverCtrl::toggle), () -> Text.of("Popover " + k)),
                Sheet.of(sheetCtrl, Text.of("Sheet " + k))
                        .detents(PresentationDetent.MEDIUM, PresentationDetent.LARGE)
                        .onCloseRequest(allowSheetClose::get)
        ));

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(640, 480), 1f, Color.WHITE);
            runtime.mount(root, env());
            runtime.commitFrame(0);
            assertTrue(popoverCtrl.isAttached());
            assertTrue(sheetCtrl.isAttached());
            assertFalse(sheetCtrl.close());

            branchKey.set("b");
            assertDoesNotThrow(() -> runtime.commitFrame(16_000_000L));
            assertTrue(popoverCtrl.isAttached());
            assertTrue(sheetCtrl.isAttached());
            assertTrue(popoverCtrl.isOpen());
            assertTrue(sheetCtrl.isOpen());

            popoverCtrl.toggle();
            allowSheetClose.set(true);
            assertTrue(sheetCtrl.close());
            runtime.commitFrame(32_000_000L);
            assertFalse(popoverCtrl.isOpen());
            assertFalse(sheetCtrl.isOpen());
        }
    }

    @Test
    void unifiedUiEntryPointBuildsReactiveSettingsPage() {
        var username = Signal.of("Alice");
        var progress = Signal.ofFloat(0.25f);
        var scroll = new ScrollController();
        var confirmDelete = new DialogController();

        var page = Stack.of(
                ScrollView.vertical(scroll, Flex.column(
                        Text.of(username),
                        ProgressBar.of(progress),
                        Badge.of("Pro"),
                        Divider.auto(),
                        Avatar.of("Alice"),
                        Spinner.create(),
                        ActionButton.of("Delete", confirmDelete::open).role(ActionRole.DESTRUCTIVE)
                ).gap(8)),
                Dialog.of(confirmDelete, "Delete account?", Text.of("This cannot be undone."))
                        .actions("Delete", "Cancel")
                        .confirmRole(ActionRole.DESTRUCTIVE)
        );

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(640, 480), 1f, Color.WHITE);
            runtime.mount(page, env());
            runtime.commitFrame(0);
            assertTrue(scroll.isAttached());
            assertTrue(confirmDelete.isAttached());

            username.set("Bob");
            progress.set(0.75f);
            confirmDelete.open();
            runtime.commitFrame(16_000_000L);
            assertTrue(confirmDelete.isOpen());
        }
    }
}
