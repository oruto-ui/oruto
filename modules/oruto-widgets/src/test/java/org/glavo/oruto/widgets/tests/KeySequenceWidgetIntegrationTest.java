package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.ShortcutPlatform;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.undo.UndoCommand;
import org.glavo.oruto.core.undo.UndoStack;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.CommandBarWidget;
import org.glavo.oruto.widgets.CommandPaletteWidget;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.UIAction;
import org.glavo.oruto.widgets.UndoActions;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Integration tests verifying {@link StandardShortcut}, multi-step chords, and prefix discovery
/// across {@link UIAction}, {@link UndoActions}, {@link MenuWidget}, {@link TooltipWidget},
/// {@link CommandBarWidget}, and {@link CommandPaletteWidget}.
@NotNullByDefault
final class KeySequenceWidgetIntegrationTest {
    /// Dispatches one key-down event at virtual time zero.
    private static void press(UIRuntime ui, PhysicalKey key, int mods) {
        ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, key, null, null, false, null, mods, 0L));
    }

    /// Verifies `UndoActions.redoAction` resolves dynamically for Windows and macOS via `Environment.SHORTCUT_PLATFORM`.
    @Test
    void undoActionsFollowShortcutPlatform() {
        var stack = new UndoStack();
        int[] value = {0};
        stack.push(UndoCommand.of("Edit", () -> value[0] = 7, () -> value[0] = 0));
        stack.undo();

        var scope = new EffectScope();
        try {
            var redoWin = UndoActions.redoAction(scope, stack);
            var btnWin = ActionButtonWidget.of(redoWin);
            try (var ui = new UIRuntime()) {
                ui.configureViewport(new Size(300, 120), 1f, Color.WHITE);
                ui.mount(btnWin, Environment.empty().with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.WINDOWS));
                ui.commitFrame(0L);
                assertEquals("Ctrl+Y", btnWin.accelerators().getFirst().formatDisplay(KeyEvent.CTRL, false));
                press(ui, PhysicalKey.Y, KeyEvent.CTRL);
                assertEquals(7, value[0]);
            }

            stack.undo();
            var redoMac = UndoActions.redoAction(scope, stack);
            var btnMac = ActionButtonWidget.of(redoMac);
            try (var ui = new UIRuntime()) {
                ui.configureViewport(new Size(300, 120), 1f, Color.WHITE);
                ui.mount(btnMac, Environment.empty().with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.MACOS));
                ui.commitFrame(0L);
                assertEquals("⇧⌘Z", btnMac.accelerators().getFirst().formatDisplay(KeyEvent.META, true));
                // Windows Ctrl+Y must not trigger under MACOS.
                press(ui, PhysicalKey.Y, KeyEvent.CTRL);
                assertEquals(0, value[0]);
                press(ui, PhysicalKey.Z, KeyEvent.META | KeyEvent.SHIFT);
                assertEquals(7, value[0]);
            }
        } finally {
            scope.close();
        }
    }

    /// Verifies `UIAction.shortcut(StandardShortcut.COPY)` and multi-step chords format and dispatch cleanly
    /// across Menu, ActionButton, Tooltip, CommandBar, and CommandPalette.
    @Test
    void standardShortcutAndChordsIntegrateAcrossWidgets() {
        var copied = new AtomicInteger();
        var commented = new AtomicInteger();
        var copy = UIAction.of("edit.copy", "Copy", copied::incrementAndGet).shortcut(StandardShortcut.COPY);
        var comment = UIAction.of("edit.comment", "Comment", commented::incrementAndGet)
                .accelerator(KeyboardAccelerator.primary(PhysicalKey.K).then(KeyboardAccelerator.primary(PhysicalKey.C)));

        var btn = ActionButtonWidget.of(copy);
        var tip = TooltipWidget.of(btn, "Copy selection");
        var chordBtn = ActionButtonWidget.of(comment);
        var menu = MenuWidget.ofActions("Edit", List.of(copy, comment));
        var bar = new CommandBarWidget().primaryActions(List.of(copy, comment));
        var palette = CommandPaletteWidget.ofActions(Signal.of(List.of(copy, comment)));
        var root = ColumnWidget.create().children(tip, chordBtn, menu, bar, palette);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 240), 1f, Color.WHITE);
            ui.mount(root, Environment.empty().with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.MACOS));
            ui.commitFrame(0L);

            assertEquals("⌘C", tip.effectiveShortcut());
            assertEquals("⌘K ⌘C", comment.primaryAccelerator(ShortcutPlatform.MACOS)
                    .formatDisplay(KeyEvent.META, true));
            assertEquals("⌘C", copy.toCommandItem(ShortcutPlatform.MACOS).shortcut());

            press(ui, PhysicalKey.C, KeyEvent.META);
            assertEquals(1, copied.get());

            press(ui, PhysicalKey.K, KeyEvent.META);
            assertNotNull(ui.activeKeySequenceSignal().peek());
            palette.openForActiveSequence();
            assertTrue(palette.isOpen());
            palette.close();
            press(ui, PhysicalKey.C, KeyEvent.META);
            assertEquals(1, commented.get());
        }
    }
}
