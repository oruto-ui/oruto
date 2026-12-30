package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.DialogAction;
import org.glavo.oruto.widgets.TypedDialogController;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies async typed multi-role dialogs, non-closing actions, vetoes, handoff, and unmount cleanup.
@NotNullByDefault
final class TypedDialogTest {
    private enum SaveChoice { SAVE, DISCARD }

    private static Environment env(PlatformEtiquette etiquette) {
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, Themes.light())
                .with(PlatformEtiquette.KEY, etiquette);
    }

    @Test
    void saveDiscardCancelAndNonClosingHelpWorkflow() {
        var controller = new TypedDialogController<SaveChoice>();
        var helpClicks = new AtomicInteger();
        var trigger = ActionButton.of("Trigger", () -> {}).materialize();
        var spec = Dialog.typed(
                controller,
                "Unsaved changes",
                Text.of("Save your document before closing?"),
                DialogAction.<SaveChoice>nonClosing("Help", ActionRole.HELP, helpClicks::incrementAndGet),
                DialogAction.of("Don't Save", ActionRole.SECONDARY, SaveChoice.DISCARD),
                DialogAction.cancel("Cancel"),
                DialogAction.of("Save", ActionRole.PRIMARY, SaveChoice.SAVE)
        );

        var ui = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE);
        var root = Stack.of(Box.empty().size(10, 10), spec).materialize();
        // Mount trigger separately inside stack for focus restoration verification.
        var host = org.glavo.oruto.core.widgets.StackWidget.create().children(trigger, spec.materialize());
        ui.mount(host, env(PlatformEtiquette.WINDOWS_LINUX));

        // Focus trigger before opening dialog.
        ui.runtime().focusManager().requestFocus(new FocusTarget(trigger, null), FocusOrigin.PROGRAMMATIC, true);
        ui.runtime().commitFrame(2L);

        // Open returns single-flight future.
        CompletableFuture<Optional<SaveChoice>> f1 = controller.open();
        CompletableFuture<Optional<SaveChoice>> f2 = controller.open();
        assertSame(f1, f2);
        ui.runtime().commitFrame(3L);
        ui.runtime().commitFrame(4L);

        // Non-closing Help executes side effect without completing future.
        ui.click(assertDoesNotThrow(() -> java.util.Objects.requireNonNull(
                ui.findByRoleAndName(SemanticRole.BUTTON, "Help"))));
        assertEquals(1, helpClicks.get());
        assertFalse(f1.isDone());
        assertTrue(controller.isOpen());

        // Clicking Save resolves with SAVE and restores focus to trigger.
        ui.click(java.util.Objects.requireNonNull(ui.findByRoleAndName(SemanticRole.BUTTON, "Save")));
        ui.runtime().commitFrame(6L);
        ui.runtime().commitFrame(7L);
        assertEquals(Optional.of(SaveChoice.SAVE), f1.join());
        assertFalse(controller.isOpen());
        assertNotNull(ui.runtime().focusManager().currentFocus());
        assertSame(trigger, ui.runtime().focusManager().currentFocus().widget());

        // Clicking Don't Save resolves with DISCARD.
        var fDiscard = controller.open();
        ui.runtime().commitFrame(8L);
        ui.click(java.util.Objects.requireNonNull(ui.findByRoleAndName(SemanticRole.BUTTON, "Don't Save")));
        ui.runtime().commitFrame(9L);
        assertEquals(Optional.of(SaveChoice.DISCARD), fDiscard.join());

        // Escape cancels and resolves with empty.
        var fEscape = controller.open();
        ui.runtime().commitFrame(10L);
        ui.runtime().commitFrame(11L);
        ui.pressKey(PhysicalKey.ESCAPE, 0, null);
        ui.runtime().commitFrame(12L);
        assertEquals(Optional.empty(), fEscape.join());

        assertNotNull(root);
    }

    @Test
    void vetoHandoffDestructiveFocusAndPermanentUnmount() {
        var controller = new TypedDialogController<Boolean>();
        var allowClose = new AtomicBoolean(false);
        var locale = Signal.of("en");

        var tree = Switch.of(locale, lang -> Dialog.typed(
                controller,
                "Delete (" + lang + ")",
                Text.of("Permanent action"),
                DialogAction.cancel("Cancel"),
                DialogAction.of("Delete", ActionRole.DESTRUCTIVE, true)
        ).onCloseRequest(allowClose::get));

        var ui = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE);
        var showDialog = Signal.ofBoolean(true);
        var host = org.glavo.oruto.core.component.ShowWidget.when(showDialog, tree::materialize);
        ui.mount(host, env(PlatformEtiquette.MACOS));

        var future = controller.open();
        ui.runtime().commitFrame(2L);
        ui.runtime().commitFrame(3L);

        // Destructive dialog auto-focuses Cancel by default.
        var focused = ui.runtime().focusManager().currentFocus();
        assertNotNull(focused);
        assertEquals(ActionRole.CANCEL, assertInstanceOf(ActionButtonWidget.class, focused.widget()).role());

        // Veto blocks cancel and leaves future pending.
        assertFalse(controller.cancel());
        assertFalse(future.isDone());
        assertTrue(controller.isOpen());

        // Transactional handoff across locale branch rebuild keeps future pending and controller attached.
        locale.set("zh");
        ui.runtime().commitFrame(4L);
        ui.runtime().commitFrame(5L);
        assertTrue(controller.isAttached());
        assertTrue(controller.isOpen());
        assertFalse(future.isDone(), "Transactional handoff must NOT prematurely complete pending future");

        // Permanent unmount completes pending future cleanly with Optional.empty().
        showDialog.set(false);
        ui.runtime().commitFrame(6L);
        assertFalse(controller.isAttached());
        assertEquals(Optional.empty(), future.join());
    }
}
