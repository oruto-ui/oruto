package org.glavo.oruto.widgets.tests;

import static org.glavo.oruto.widgets.UI.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.PopoverController;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.SheetController;
import org.junit.jupiter.api.Test;

/// Tests Slice 106C formal controllers, vertical pilot specs, and unified UI.* entry point.
final class WidgetControllersAndPilotSpecsTest {
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    @Test
    void dialogControllerPreMountOpenVetoAndLocaleHandoff() {
        var controller = new DialogController();
        var allowClose = new AtomicBoolean(false);
        var confirmed = new AtomicInteger();
        var locale = Signal.of("en");

        controller.open();
        assertTrue(controller.isOpen(), "Pre-mount open() records desired state");

        var root = branch(locale, loc -> stack(
                text(loc),
                dialog(controller, "Title " + loc, text("Body"))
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
        var root = stack(
                dialog(controller, "A", text("Body A")),
                dialog(controller, "B", text("Body B"))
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

        var root = branch(branchKey, k -> stack(
                popover(popoverCtrl, button("Open", popoverCtrl::toggle), () -> text("Popover " + k)),
                sheet(sheetCtrl, text("Sheet " + k))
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

        var page = stack(
                scrollView(scroll, column(
                        text(username),
                        progressBar(progress),
                        badge("Pro"),
                        divider(),
                        avatar("Alice"),
                        spinner(),
                        button("Delete", confirmDelete::open).role(ActionRole.DESTRUCTIVE)
                ).gap(8)),
                dialog(confirmDelete, "Delete account?", text("This cannot be undone."))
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
