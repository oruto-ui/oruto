package org.glavo.oruto.widgets.editor.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.editor.TextEditor;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link InputMap}, {@link KeymapPreset}, user overrides, and IME preedit bypass on {@link TextEditorWidget}.
@NotNullByDefault
final class TextEditorInputMapTest {
    /// Creates a headless editor test host.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(320, 140), 1, Color.WHITE);
    }

    /// Emacs preset handles Ctrl+A (line start), Ctrl+E (line end), and Ctrl+K (kill to line end).
    @Test
    void emacsPresetHandlesNavigationAndKill() {
        try (var h = host()) {
            var editor = TextEditorWidget.of("hello world\nsecond").fonts(TestFonts.chain())
                    .keymapPreset(KeymapPreset.EMACS_TEXT);
            h.mount(editor);
            h.click(12, 10);
            h.pressKey(PhysicalKey.E, KeyEvent.CTRL, null);
            assertEquals(11, editor.selectionEndUTF16());
            h.pressKey(PhysicalKey.A, KeyEvent.CTRL, null);
            assertEquals(0, editor.selectionEndUTF16());
            h.pressKey(PhysicalKey.F, KeyEvent.CTRL, null);
            h.pressKey(PhysicalKey.K, KeyEvent.CTRL, null);
            assertEquals("h\nsecond", editor.document().snapshot().fullText());
            assertEquals(1, editor.selectionEndUTF16());
        }
    }

    /// macOS preset handles Alt+Right (word), Meta+Left/Right (line edges), and Meta+Z (undo).
    @Test
    void macOSPresetHandlesWordLineAndUndo() {
        try (var h = host()) {
            var editor = TextEditorWidget.of("alpha beta").fonts(TestFonts.chain())
                    .keymapPreset(KeymapPreset.MACOS);
            h.mount(editor);
            h.click(12, 10);
            h.pressKey(PhysicalKey.LEFT, KeyEvent.META, null);
            assertEquals(0, editor.selectionEndUTF16());
            h.pressKey(PhysicalKey.RIGHT, KeyEvent.ALT, null);
            assertTrue(editor.selectionEndUTF16() >= 5);
            h.pressKey(PhysicalKey.RIGHT, KeyEvent.META, null);
            assertEquals(10, editor.selectionEndUTF16());
            h.pressKey(PhysicalKey.BACKSPACE, KeyEvent.META, null);
            assertEquals("", editor.document().snapshot().fullText());
            h.pressKey(PhysicalKey.Z, KeyEvent.META, null);
            assertEquals("alpha beta", editor.document().snapshot().fullText());
        }
    }

    /// Declarative TextEditor forwards keymapPreset and inputMapOverride to the materialized widget.
    @Test
    void declarativeOverrideAndPreeditBypass() {
        var hits = new AtomicInteger();
        var override = InputMap.<TextEditorWidget>builder()
                .bind(new KeyPattern(PhysicalKey.F2, KeyAction.DOWN, ModifierSpec.NONE), c -> hits.incrementAndGet())
                .build();
        var spec = TextEditor.of("abc").keymapPreset(KeymapPreset.EMACS_TEXT).inputMapOverride(override);
        try (var h = host()) {
            var editor = (TextEditorWidget) spec.materialize();
            editor.fonts(TestFonts.chain());
            h.mount(editor);
            h.click(12, 10);
            h.pressKey(PhysicalKey.F2, 0, null);
            assertEquals(1, hits.get());
            editor.applyIMEEvent(new IMEEvent(IMEEventKind.UPDATE_PREEDIT, "ni", -1, -1, List.of(), 2, 2));
            h.commit();
            assertTrue(editor.hasPreedit());
            h.pressKey(PhysicalKey.F2, 0, null);
            assertEquals(1, hits.get());
        }
    }
}
