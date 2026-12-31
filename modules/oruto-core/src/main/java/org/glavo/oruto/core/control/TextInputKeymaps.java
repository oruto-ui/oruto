package org.glavo.oruto.core.control;

import java.util.function.Consumer;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.jetbrains.annotations.NotNullByDefault;

/// Builders for {@link TextInput}'s shared immutable standard, macOS, and Emacs keymaps.
@NotNullByDefault
final class TextInputKeymaps {
    /// Utility class.
    private TextInputKeymaps() {}

    /// Helper binding both {@link KeyAction#DOWN} and {@link KeyAction#REPEAT}.
    private static void bindPressOrRepeat(InputMap.Builder<TextInput> b, PhysicalKey key, ModifierSpec mods,
                                          Consumer<TextInput> action) {
        b.bind(new KeyPattern(key, KeyAction.DOWN, mods), action);
        b.bind(new KeyPattern(key, KeyAction.REPEAT, mods), action);
    }

    /// Builds the standard CUA keybinding table.
    static InputMap<TextInput> buildDefault() {
        var b = InputMap.<TextInput>builder();
        var none = ModifierSpec.NONE;
        var shift = ModifierSpec.exact(KeyEvent.SHIFT, false);
        var primary = ModifierSpec.PRIMARY;
        var primaryShift = ModifierSpec.PRIMARY_SHIFT;

        b.bind(KeyPattern.down(PhysicalKey.ENTER, none.withShift(ModifierMatch.ANY)), c -> {
            c.applyValidatorFixup();
            c.runSubmit();
        });
        b.bind(KeyPattern.primary(PhysicalKey.A), c -> c.select(0, c.documentLength()));
        b.bind(KeyPattern.primary(PhysicalKey.Z), TextInput::undo);
        b.bind(KeyPattern.primaryShift(PhysicalKey.Z), TextInput::redo);
        b.bind(KeyPattern.primary(PhysicalKey.Y), TextInput::redo);
        bindPressOrRepeat(b, PhysicalKey.HOME, primary, c -> c.selectDirectional(0, 0));
        bindPressOrRepeat(b, PhysicalKey.HOME, primaryShift, c -> c.selectDirectional(c.selectionAnchor(), 0));
        bindPressOrRepeat(b, PhysicalKey.END, primary, c -> c.selectDirectional(c.documentLength(), c.documentLength()));
        bindPressOrRepeat(b, PhysicalKey.END, primaryShift, c -> c.selectDirectional(c.selectionAnchor(), c.documentLength()));
        bindPressOrRepeat(b, PhysicalKey.LEFT, primary, TextInput::moveWordLeft);
        bindPressOrRepeat(b, PhysicalKey.LEFT, primaryShift, TextInput::selectWordLeft);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, primary, TextInput::moveWordRight);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, primaryShift, TextInput::selectWordRight);
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, primary, TextInput::deleteWordLeft);
        bindPressOrRepeat(b, PhysicalKey.DELETE, primary, TextInput::deleteWordRight);

        bindPressOrRepeat(b, PhysicalKey.HOME, none, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.HOME, shift, c -> c.selectDirectional(c.selectionAnchor(), 0));
        bindPressOrRepeat(b, PhysicalKey.END, none, c -> c.select(c.documentLength(), c.documentLength()));
        bindPressOrRepeat(b, PhysicalKey.END, shift, c -> c.selectDirectional(c.selectionAnchor(), c.documentLength()));
        bindPressOrRepeat(b, PhysicalKey.LEFT, none, TextInput::moveCharLeft);
        bindPressOrRepeat(b, PhysicalKey.LEFT, shift, TextInput::selectCharLeft);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, none, TextInput::moveCharRight);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, shift, TextInput::selectCharRight);
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, none, TextInput::deleteCharLeft);
        bindPressOrRepeat(b, PhysicalKey.DELETE, none, TextInput::deleteCharRight);
        return b.build();
    }

    /// Builds the macOS keybinding preset.
    static InputMap<TextInput> buildMacOS() {
        var b = InputMap.<TextInput>builder();
        var alt = ModifierSpec.exact(KeyEvent.ALT, false);
        var altShift = ModifierSpec.exact(KeyEvent.ALT | KeyEvent.SHIFT, false);
        var meta = ModifierSpec.exact(KeyEvent.META, false);
        var metaShift = ModifierSpec.exact(KeyEvent.META | KeyEvent.SHIFT, false);
        var ctrl = ModifierSpec.exact(KeyEvent.CTRL, false);

        bindPressOrRepeat(b, PhysicalKey.LEFT, alt, TextInput::moveWordLeft);
        bindPressOrRepeat(b, PhysicalKey.LEFT, altShift, TextInput::selectWordLeft);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, alt, TextInput::moveWordRight);
        bindPressOrRepeat(b, PhysicalKey.RIGHT, altShift, TextInput::selectWordRight);
        bindPressOrRepeat(b, PhysicalKey.BACKSPACE, alt, TextInput::deleteWordLeft);
        bindPressOrRepeat(b, PhysicalKey.DELETE, alt, TextInput::deleteWordRight);
        bindPressOrRepeat(b, PhysicalKey.LEFT, meta, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.LEFT, metaShift, c -> c.selectDirectional(c.selectionAnchor(), 0));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, meta, c -> c.select(c.documentLength(), c.documentLength()));
        bindPressOrRepeat(b, PhysicalKey.RIGHT, metaShift, c -> c.selectDirectional(c.selectionAnchor(), c.documentLength()));
        b.bind(KeyPattern.down(PhysicalKey.A, meta), c -> c.select(0, c.documentLength()));
        b.bind(KeyPattern.down(PhysicalKey.Z, meta), TextInput::undo);
        b.bind(KeyPattern.down(PhysicalKey.Z, metaShift), TextInput::redo);
        bindPressOrRepeat(b, PhysicalKey.A, ctrl, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.E, ctrl, c -> c.select(c.documentLength(), c.documentLength()));
        bindPressOrRepeat(b, PhysicalKey.B, ctrl, TextInput::moveCharLeft);
        bindPressOrRepeat(b, PhysicalKey.F, ctrl, TextInput::moveCharRight);
        bindPressOrRepeat(b, PhysicalKey.K, ctrl, TextInput::killToEnd);
        return b.build();
    }

    /// Builds the Emacs-style keybinding preset.
    static InputMap<TextInput> buildEmacs() {
        var b = InputMap.<TextInput>builder();
        var ctrl = ModifierSpec.exact(KeyEvent.CTRL, false);
        bindPressOrRepeat(b, PhysicalKey.A, ctrl, c -> c.select(0, 0));
        bindPressOrRepeat(b, PhysicalKey.E, ctrl, c -> c.select(c.documentLength(), c.documentLength()));
        bindPressOrRepeat(b, PhysicalKey.B, ctrl, TextInput::moveCharLeft);
        bindPressOrRepeat(b, PhysicalKey.F, ctrl, TextInput::moveCharRight);
        bindPressOrRepeat(b, PhysicalKey.K, ctrl, TextInput::killToEnd);
        bindPressOrRepeat(b, PhysicalKey.D, ctrl, TextInput::deleteCharRight);
        bindPressOrRepeat(b, PhysicalKey.H, ctrl, TextInput::deleteCharLeft);
        bindPressOrRepeat(b, PhysicalKey.P, ctrl, c -> {});
        bindPressOrRepeat(b, PhysicalKey.N, ctrl, c -> {});
        return b.build();
    }
}
