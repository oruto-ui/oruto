package org.glavo.oruto.widgets.document;

import java.util.function.Consumer;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared immutable CUA and macOS {@link InputMap} tables for {@link RichDocumentEditorWidget}.
@NotNullByDefault
final class RichDocumentEditorKeymaps {
    /// Utility container only.
    private RichDocumentEditorKeymaps() {}

    /// Binds both DOWN and REPEAT actions to {@code handler}.
    private static void bindNav(
            InputMap.Builder<RichDocumentEditorWidget> b,
            PhysicalKey key, ModifierSpec mods,
            Consumer<RichDocumentEditorWidget> handler) {
        b.bind(KeyPattern.of(key, KeyAction.DOWN, mods), handler);
        b.bind(KeyPattern.of(key, KeyAction.REPEAT, mods), handler);
    }

    /// Binds a formatting/clipboard shortcut whose handler returns whether it consumed the key.
    private static void bindShortcut(
            InputMap.Builder<RichDocumentEditorWidget> b,
            PhysicalKey key, ModifierSpec mods, boolean shift) {
        b.bind(KeyPattern.of(key, KeyAction.DOWN, mods), (w, cx) -> {
            if (w.handleShortcut(key, shift)) cx.preventDefault();
        });
        b.bind(KeyPattern.of(key, KeyAction.REPEAT, mods), (w, cx) -> {
            if (w.handleShortcut(key, shift)) cx.preventDefault();
        });
    }

    /// Builds the default cross-platform CUA keymap.
    static InputMap<RichDocumentEditorWidget> buildDefault() {
        var b = InputMap.<RichDocumentEditorWidget>builder();
        var none = ModifierSpec.NONE;
        var shift = ModifierSpec.exact(KeyEvent.SHIFT, false);
        var primary = ModifierSpec.PRIMARY;
        var primaryShift = ModifierSpec.PRIMARY_SHIFT;

        for (var key : new PhysicalKey[]{
                PhysicalKey.B, PhysicalKey.I, PhysicalKey.U, PhysicalKey.E, PhysicalKey.BACKSLASH,
                PhysicalKey.Z, PhysicalKey.Y, PhysicalKey.A, PhysicalKey.C, PhysicalKey.X,
                PhysicalKey.V, PhysicalKey.F}) {
            bindShortcut(b, key, primary, false);
        }
        for (var key : new PhysicalKey[]{PhysicalKey.X, PhysicalKey.Z, PhysicalKey.V}) {
            bindShortcut(b, key, primaryShift, true);
        }

        bindNav(b, PhysicalKey.LEFT, none, w -> w.navigator.moveHorizontal(false, false, false));
        bindNav(b, PhysicalKey.LEFT, shift, w -> w.navigator.moveHorizontal(false, false, true));
        bindNav(b, PhysicalKey.RIGHT, none, w -> w.navigator.moveHorizontal(true, false, false));
        bindNav(b, PhysicalKey.RIGHT, shift, w -> w.navigator.moveHorizontal(true, false, true));
        bindNav(b, PhysicalKey.LEFT, primary, w -> w.navigator.moveHorizontal(false, true, false));
        bindNav(b, PhysicalKey.LEFT, primaryShift, w -> w.navigator.moveHorizontal(false, true, true));
        bindNav(b, PhysicalKey.RIGHT, primary, w -> w.navigator.moveHorizontal(true, true, false));
        bindNav(b, PhysicalKey.RIGHT, primaryShift, w -> w.navigator.moveHorizontal(true, true, true));

        bindNav(b, PhysicalKey.UP, none, w -> w.navigator.moveVertical(false, false));
        bindNav(b, PhysicalKey.UP, shift, w -> w.navigator.moveVertical(false, true));
        bindNav(b, PhysicalKey.DOWN, none, w -> w.navigator.moveVertical(true, false));
        bindNav(b, PhysicalKey.DOWN, shift, w -> w.navigator.moveVertical(true, true));

        bindNav(b, PhysicalKey.HOME, none, w -> w.navigator.moveBlockEdge(false, false));
        bindNav(b, PhysicalKey.HOME, shift, w -> w.navigator.moveBlockEdge(false, true));
        bindNav(b, PhysicalKey.END, none, w -> w.navigator.moveBlockEdge(true, false));
        bindNav(b, PhysicalKey.END, shift, w -> w.navigator.moveBlockEdge(true, true));
        bindNav(b, PhysicalKey.HOME, primary, w -> w.navigator.moveDocumentEdge(false, false));
        bindNav(b, PhysicalKey.HOME, primaryShift, w -> w.navigator.moveDocumentEdge(false, true));
        bindNav(b, PhysicalKey.END, primary, w -> w.navigator.moveDocumentEdge(true, false));
        bindNav(b, PhysicalKey.END, primaryShift, w -> w.navigator.moveDocumentEdge(true, true));

        bindNav(b, PhysicalKey.PAGE_UP, none, w -> w.navigator.movePage(false, false));
        bindNav(b, PhysicalKey.PAGE_UP, shift, w -> w.navigator.movePage(false, true));
        bindNav(b, PhysicalKey.PAGE_DOWN, none, w -> w.navigator.movePage(true, false));
        bindNav(b, PhysicalKey.PAGE_DOWN, shift, w -> w.navigator.movePage(true, true));

        bindNav(b, PhysicalKey.ENTER, none, w -> w.handleEnter(false));
        bindNav(b, PhysicalKey.ENTER, shift, w -> w.handleEnter(true));
        bindNav(b, PhysicalKey.TAB, none, w -> w.navigator.handleTab(false));
        bindNav(b, PhysicalKey.TAB, shift, w -> w.navigator.handleTab(true));

        bindNav(b, PhysicalKey.BACKSPACE, none, w -> w.handleDelete(false, EditGranularity.GRAPHEME));
        bindNav(b, PhysicalKey.BACKSPACE, primary, w -> w.handleDelete(false, EditGranularity.WORD));
        bindNav(b, PhysicalKey.DELETE, none, w -> w.handleDelete(true, EditGranularity.GRAPHEME));
        bindNav(b, PhysicalKey.DELETE, primary, w -> w.handleDelete(true, EditGranularity.WORD));
        return b.build();
    }
}
