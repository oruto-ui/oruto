package org.glavo.oruto.widgets.editor;

import java.util.function.Consumer;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.jetbrains.annotations.NotNullByDefault;

/// Builders for {@link TextEditorWidget}'s shared immutable standard, macOS, and Emacs keymaps.
@NotNullByDefault
final class TextEditorKeymaps {
    /// Utility class.
    private TextEditorKeymaps() {}

    /// Helper binding both {@link KeyAction#DOWN} and {@link KeyAction#REPEAT} consuming handled events.
    private static void bindPressOrRepeat(InputMap.Builder<TextEditorWidget> b, PhysicalKey key, ModifierSpec mods,
                                          Consumer<TextEditorWidget> action) {
        b.bind(new KeyPattern(key, KeyAction.DOWN, mods), action);
        b.bind(new KeyPattern(key, KeyAction.REPEAT, mods), action);
    }

    /// Helper binding a platform shortcut whose handler reports whether it consumed the key.
    private static void bindShortcut(InputMap.Builder<TextEditorWidget> b, PhysicalKey key, ModifierSpec mods,
                                     boolean shift) {
        b.bind(new KeyPattern(key, KeyAction.DOWN, mods), (c, cx) -> {
            if (c.shortcut(key, shift)) cx.preventDefault();
        });
        b.bind(new KeyPattern(key, KeyAction.REPEAT, mods), (c, cx) -> {
            if (c.shortcut(key, shift)) cx.preventDefault();
        });
    }

    /// Builds the standard CUA multiline editor keybinding table.
    static InputMap<TextEditorWidget> buildDefault() {
        var b = InputMap.<TextEditorWidget>builder();
        var none = ModifierSpec.NONE;
        var shift = ModifierSpec.exact(KeyEvent.SHIFT, false);
        var primary = ModifierSpec.PRIMARY;
        var primaryShift = ModifierSpec.PRIMARY_SHIFT;

        for (var key : new PhysicalKey[]{PhysicalKey.A, PhysicalKey.C, PhysicalKey.X, PhysicalKey.V, PhysicalKey.Z, PhysicalKey.Y}) {
            bindShortcut(b, key, primary, false);
        }
        bindShortcut(b, PhysicalKey.Z, primaryShift, true);

        bindPressOrRepeat(b, PhysicalKey.LEFT, primary, c -> c.moveWord(false, false));
        bindPressOrRepeat(b, PhysicalKey.LEFT, primaryShift, c -> c.moveWord(false, true));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, primary, c -> c.moveWord(true, false));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, primaryShift, c -> c.moveWord(true, true));
        bindPressOrRepeat(b, PhysicalKey.HOME, primary, c -> c.moveDocumentEdge(false, false));
        bindPressOrRepeat(b, PhysicalKey.HOME, primaryShift, c -> c.moveDocumentEdge(false, true));
        bindPressOrRepeat(b, PhysicalKey.END, primary, c -> c.moveDocumentEdge(true, false));
        bindPressOrRepeat(b, PhysicalKey.END, primaryShift, c -> c.moveDocumentEdge(true, true));
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, primary, c -> c.deleteWord(false));
        bindPressOrRepeat(b, PhysicalKey.DELETE, primary, c -> c.deleteWord(true));

        bindPressOrRepeat(b, PhysicalKey.LEFT, none, c -> c.moveChar(false, false));
        bindPressOrRepeat(b, PhysicalKey.LEFT, shift, c -> c.moveChar(false, true));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, none, c -> c.moveChar(true, false));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, shift, c -> c.moveChar(true, true));
        bindPressOrRepeat(b, PhysicalKey.HOME, none, c -> c.moveLineEdge(false, false));
        bindPressOrRepeat(b, PhysicalKey.HOME, shift, c -> c.moveLineEdge(false, true));
        bindPressOrRepeat(b, PhysicalKey.END, none, c -> c.moveLineEdge(true, false));
        bindPressOrRepeat(b, PhysicalKey.END, shift, c -> c.moveLineEdge(true, true));
        bindPressOrRepeat(b, PhysicalKey.UP, none, c -> c.moveVertical(-1, false));
        bindPressOrRepeat(b, PhysicalKey.UP, shift, c -> c.moveVertical(-1, true));
        bindPressOrRepeat(b, PhysicalKey.DOWN, none, c -> c.moveVertical(1, false));
        bindPressOrRepeat(b, PhysicalKey.DOWN, shift, c -> c.moveVertical(1, true));
        bindPressOrRepeat(b, PhysicalKey.PAGE_UP, none, c -> c.movePage(-1, false));
        bindPressOrRepeat(b, PhysicalKey.PAGE_UP, shift, c -> c.movePage(-1, true));
        bindPressOrRepeat(b, PhysicalKey.PAGE_DOWN, none, c -> c.movePage(1, false));
        bindPressOrRepeat(b, PhysicalKey.PAGE_DOWN, shift, c -> c.movePage(1, true));
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, none, c -> c.deleteChar(false));
        bindPressOrRepeat(b, PhysicalKey.DELETE, none, c -> c.deleteChar(true));
        return b.build();
    }

    /// Builds the macOS multiline editor keybinding preset.
    static InputMap<TextEditorWidget> buildMacOS() {
        var b = InputMap.<TextEditorWidget>builder();
        var alt = ModifierSpec.exact(KeyEvent.ALT, false);
        var altShift = ModifierSpec.exact(KeyEvent.ALT | KeyEvent.SHIFT, false);
        var meta = ModifierSpec.exact(KeyEvent.META, false);
        var metaShift = ModifierSpec.exact(KeyEvent.META | KeyEvent.SHIFT, false);
        var ctrl = ModifierSpec.exact(KeyEvent.CTRL, false);

        bindPressOrRepeat(b, PhysicalKey.LEFT, alt, c -> c.moveWord(false, false));
        bindPressOrRepeat(b, PhysicalKey.LEFT, altShift, c -> c.moveWord(false, true));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, alt, c -> c.moveWord(true, false));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, altShift, c -> c.moveWord(true, true));
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, alt, c -> c.deleteWord(false));
        bindPressOrRepeat(b, PhysicalKey.DELETE, alt, c -> c.deleteWord(true));

        bindPressOrRepeat(b, PhysicalKey.LEFT, meta, c -> c.moveLineEdge(false, false));
        bindPressOrRepeat(b, PhysicalKey.LEFT, metaShift, c -> c.moveLineEdge(false, true));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, meta, c -> c.moveLineEdge(true, false));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, metaShift, c -> c.moveLineEdge(true, true));
        bindPressOrRepeat(b, PhysicalKey.UP, meta, c -> c.moveDocumentEdge(false, false));
        bindPressOrRepeat(b, PhysicalKey.UP, metaShift, c -> c.moveDocumentEdge(false, true));
        bindPressOrRepeat(b, PhysicalKey.DOWN, meta, c -> c.moveDocumentEdge(true, false));
        bindPressOrRepeat(b, PhysicalKey.DOWN, metaShift, c -> c.moveDocumentEdge(true, true));
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, meta, c -> c.killToLineEdge(false));
        bindPressOrRepeat(b, PhysicalKey.DELETE, meta, c -> c.killToLineEdge(true));

        for (var key : new PhysicalKey[]{PhysicalKey.A, PhysicalKey.C, PhysicalKey.X, PhysicalKey.V, PhysicalKey.Z}) {
            bindShortcut(b, key, meta, false);
        }
        bindShortcut(b, PhysicalKey.Z, metaShift, true);

        bindEmacsBindings(b, ctrl);
        return b.build();
    }

    /// Builds the Emacs-style multiline editor keybinding preset.
    static InputMap<TextEditorWidget> buildEmacs() {
        var b = InputMap.<TextEditorWidget>builder();
        bindEmacsBindings(b, ModifierSpec.exact(KeyEvent.CTRL, false));
        // Keep standard editing shortcuts reachable under Ctrl where not shadowed by Emacs movement.
        var ctrlShift = ModifierSpec.exact(KeyEvent.CTRL | KeyEvent.SHIFT, false);
        bindShortcut(b, PhysicalKey.Z, ModifierSpec.exact(KeyEvent.CTRL, false), false);
        bindShortcut(b, PhysicalKey.Z, ctrlShift, true);
        return b.build();
    }

    /// Registers shared Emacs Ctrl movement and deletion bindings.
    private static void bindEmacsBindings(InputMap.Builder<TextEditorWidget> b, ModifierSpec ctrl) {
        bindPressOrRepeat(b, PhysicalKey.A, ctrl, c -> c.moveLineEdge(false, false));
        bindPressOrRepeat(b, PhysicalKey.E, ctrl, c -> c.moveLineEdge(true, false));
        bindPressOrRepeat(b, PhysicalKey.B, ctrl, c -> c.moveChar(false, false));
        bindPressOrRepeat(b, PhysicalKey.F, ctrl, c -> c.moveChar(true, false));
        bindPressOrRepeat(b, PhysicalKey.P, ctrl, c -> c.moveVertical(-1, false));
        bindPressOrRepeat(b, PhysicalKey.N, ctrl, c -> c.moveVertical(1, false));
        bindPressOrRepeat(b, PhysicalKey.K, ctrl, c -> c.killToLineEdge(true));
        bindPressOrRepeat(b, PhysicalKey.D, ctrl, c -> c.deleteChar(true));
        bindPressOrRepeat(b, PhysicalKey.H, ctrl, c -> c.deleteChar(false));
    }
}
