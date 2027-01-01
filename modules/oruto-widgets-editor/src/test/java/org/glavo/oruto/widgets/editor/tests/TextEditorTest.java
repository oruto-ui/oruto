package org.glavo.oruto.widgets.editor.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.editor.HighlightSpan;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.glavo.oruto.widgets.editor.TextAreaWidget;
import org.glavo.oruto.widgets.editor.TextEditor;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.theme.PlatformEtiquette;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises editing through real input routing and semantic projection.
@NotNullByDefault
final class TextEditorTest {
    /// Short viewport with deterministic glyph advances.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(300, 110), 1, Color.WHITE);
    }

    /// Candidate changes never enter history. An acknowledged transaction cannot run twice.
    @Test
    void compositionAndHistory() {
        try (var h = host()) {
            var e = TextEditorWidget.of("").fonts(TestFonts.chain());
            assertTrue(e.imeInputOptions().multiline());
            h.mount(e);
            h.click(12, 10);
            h.pressKey(PhysicalKey.H, 0, "hello");
            long version = e.editRevision();
            for (String text : List.of("nihao", "\u4f60\u597d")) {
                e.applyIMEEvent(new IMEEvent(IMEEventKind.UPDATE_PREEDIT, text, -1, -1, List.of(),
                        text.length(), text.length()));
                h.commit();
                assertTrue(e.hasPreedit());
                assertEquals(version, e.editRevision());
            }
            h.pressKey(PhysicalKey.ENTER, 0, null);
            assertEquals("hello", e.document().snapshot().fullText());
            var tx = new TextEditTransaction(e.sessionId(), version, e.session().nextSequence(),
                    5, 5, "\u4f60\u597d", "", 7, 7);
            assertEquals(EditApplyResult.APPLIED, h.applyTextEdit(e, tx));
            assertEquals(EditApplyResult.DUPLICATE_IGNORED, h.applyTextEdit(e, tx));
            assertFalse(e.hasPreedit());
            h.pressKey(PhysicalKey.Z, KeyEvent.CTRL, null);
            assertEquals("hello", e.document().snapshot().fullText());
            assertEquals(5, e.selectionEndUTF16());
            h.pressKey(PhysicalKey.Z, KeyEvent.CTRL | KeyEvent.SHIFT, null);
            assertEquals("hello\u4f60\u597d", e.document().snapshot().fullText());
            h.pressKey(PhysicalKey.ENTER, 0, null);
            assertEquals(2, e.document().snapshot().lineCount());
        }
    }

    /// The highlighter observes only viewport rows. Worker completions are gated by revision.
    @Test
    void boundedViewportAndStaleResults() {
        try (var h = host()) {
            var jobs = new ArrayDeque<Runnable>();
            var e = TextEditorWidget.of("abc\n".repeat(49_999) + "end").monospace(TestFonts.chain())
                    .showLineNumbers(true).highlighter((s, i) -> List.of(
                            new HighlightSpan(0, 1, s.editRevision() == 0 ? Color.BLACK : Color.WHITE, true, true)),
                            jobs::add);
            h.mount(e);
            assertTrue(e.laidOutLineCount() > 0 && e.laidOutLineCount() < 12);
            assertEquals(e.laidOutLineCount(), jobs.size());
            var first = jobs.remove();
            e.document().insert(0, "z");
            h.commit();
            first.run();
            h.commit();
            assertTrue(e.highlights(0).isEmpty());
            while (!jobs.isEmpty()) jobs.remove().run();
            h.commit();
            assertEquals(Color.WHITE, e.highlights(0).getFirst().color());
            e.scrollToLine(49_999);
            h.commit();
            assertTrue(e.scrollY() > 500_000);
            assertTrue(e.laidOutLineCount() < 12);
            assertTrue(e.highlights(0).isEmpty());
        }
    }

    /// In-memory clipboard for platform-key shortcuts.
    @NotNullByDefault
    private static final class Clipboard implements ClipboardCapability {
        /// Most recent copy.
        private DataTransfer value = DataTransfer.empty();

        /// Retains immutable data.
        @Override
        public void write(DataTransfer data) { value = data; }

        /// Reads the last snapshot.
        @Override
        public CompletableFuture<DataTransfer> readAsync() { return CompletableFuture.completedFuture(value); }

        /// Checks MIME presence.
        @Override
        public boolean hasFormat(String mime) { return value.hasMime(mime); }
    }

    /// Short rows preserve preferred X. Command shortcuts use the inherited platform.
    @Test
    void navigationClipboardAndReadOnly() {
        try (var h = host()) {
            var clipboard = new Clipboard();
            var e = TextEditorWidget.of("abcd\nx\n1234").fonts(TestFonts.chain());
            h.mount(e, Environment.empty().with(Environment.CLIPBOARD, clipboard)
                    .with(PlatformEtiquette.KEY, PlatformEtiquette.MACOS));
            h.drag(14, 5, 26, 25, 4, PointerKind.MOUSE);
            assertEquals(0, e.selectionStartUTF16());
            assertEquals(6, e.selectionEndUTF16());
            e.select(3, 3);
            h.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals(6, e.selectionEndUTF16());
            h.pressKey(PhysicalKey.DOWN, KeyEvent.SHIFT, null);
            assertEquals(10, e.selectionEndUTF16());
            h.pressKey(PhysicalKey.C, KeyEvent.META, null);
            assertEquals("\n123", clipboard.value.getText());
            h.pressKey(PhysicalKey.X, KeyEvent.META, null);
            assertEquals("abcd\nx4", e.document().snapshot().fullText());
            h.pressKey(PhysicalKey.V, KeyEvent.META, null);
            assertEquals("abcd\nx\n1234", e.document().snapshot().fullText());
            e.readOnly(true);
            h.pressKey(PhysicalKey.A, KeyEvent.META, null);
            h.pressKey(PhysicalKey.BACKSPACE, 0, null);
            assertEquals("abcd\nx\n1234", e.document().snapshot().fullText());
        }
    }

    /// Word navigation, word deletion, and rejected IME updates preserve caret and document invariants.
    @Test
    void wordNavigationAndRejectedIME() {
        try (var h = host()) {
            var e = TextEditorWidget.of("one two three").fonts(TestFonts.chain());
            h.mount(e, Environment.empty().with(PlatformEtiquette.KEY, PlatformEtiquette.WINDOWS_LINUX));
            h.click(12, 10);
            e.select(e.document().snapshot().length(), e.document().snapshot().length());
            h.pressKey(PhysicalKey.LEFT, KeyEvent.CTRL, null);
            assertEquals(8, e.selectionEndUTF16());
            h.pressKey(PhysicalKey.BACKSPACE, KeyEvent.CTRL, null);
            assertEquals("one three", e.document().snapshot().fullText());
            e.applyIMEEvent(new IMEEvent(IMEEventKind.UPDATE_PREEDIT, "xx", 999, 1001, List.of(), 0, 2));
            assertFalse(e.hasPreedit());
            assertEquals("one three", e.document().snapshot().fullText());
        }
    }

    /// Both column progressions share inline navigation and physical IME geometry.
    @Test void verticalEditing() {
        for (var mode : java.util.List.of(org.glavo.oruto.text.WritingMode.VERTICAL_LR, org.glavo.oruto.text.WritingMode.VERTICAL_RL)) {
            var env = Environment.empty().with(Environment.WRITING_MODE, mode);
            try (var h = host()) {
                var e = TextEditorWidget.of("abcd\nxyz\n123").fonts(TestFonts.chain());
                h.mount(e, env);
                h.click(18, 12);
                e.select(0, 0);
                h.pressKey(PhysicalKey.DOWN, 0, null);
                assertEquals(1, e.selectionEndUTF16());
                var bar = e.imeAnchor();
                assertEquals(mode.name(), bar.orientation().name());
                assertTrue(bar.caretLogical().width() > bar.caretLogical().height());
                h.pressKey(mode == org.glavo.oruto.text.WritingMode.VERTICAL_LR ? PhysicalKey.RIGHT : PhysicalKey.LEFT, 0, null);
                assertEquals(6, e.selectionEndUTF16());
                h.pressKey(PhysicalKey.HOME, 0, null);
                assertEquals(5, e.selectionEndUTF16());
                h.pressKey(PhysicalKey.END, KeyEvent.SHIFT, null);
                assertEquals(8, e.selectionEndUTF16());
                assertEquals(5, e.selectionStartUTF16());
            }
            try (var h = host()) {
                var input = org.glavo.oruto.core.control.TextInput.of("a\u0301bc").fonts(TestFonts.chain());
                h.mount(input, env);
                h.click(150, 10);
                input.select(0, 0);
                h.pressKey(PhysicalKey.DOWN, 0, null);
                assertEquals(2, input.selectionEndUTF16());
                assertEquals(mode.name(), input.imeAnchor().orientation().name());
                h.pressKey(PhysicalKey.UP, 0, null);
                assertEquals(0, input.selectionEndUTF16());
            }
        }
    }

    /// Updating a control's font chain marks both layout and paint dirty for fixed-bounds editors.
    @Test void fontChangeMarksPaintDirty() {
        try (var h = host()) {
            var e = TextEditorWidget.of("sample").fonts(TestFonts.chain());
            h.mount(e);
            h.commit();
            e.monospace(TestFonts.chain());
            int mask = e.dirtyMask();
            assertTrue((mask & org.glavo.oruto.core.DirtyDomain.LAYOUT.mask()) != 0);
            assertTrue((mask & org.glavo.oruto.core.DirtyDomain.PAINT.mask()) != 0);
        }
    }

    /// Declarative TextEditor binds TextEditorController and stays synchronized with an external text signal.
    @Test void controllerBindingSelectionAndControlledSync() {
        var text = Signal.of("hello");
        var controller = new org.glavo.oruto.widgets.editor.TextEditorController();
        var spec = TextEditor.controlled(text, text::set)
                .controller(controller)
                .monospace(TestFonts.chain());
        try (var h = host()) {
            h.mount(spec.materialize());
            assertTrue(controller.isAttached());
            controller.select(1, 4);
            assertEquals(1, controller.selectionStartUTF16(-1));
            assertEquals(4, controller.selectionEndUTF16(-1));
            assertFalse(controller.hasPreedit());

            h.runtime().runEventBatch(() -> text.set("world"));
            h.commit();
            h.commit();
            h.runtime().runEventBatch(() -> {
                controller.requestFocus();
                controller.select(0, 5);
            });
            h.pressKey(PhysicalKey.A, 0, "X");
            assertEquals("X", text.peek());
        }
        assertFalse(controller.isAttached());
    }

    /// A rejected edit can return to the previous signal value within the same batch.
    @Test void controlledDocumentRollback() {
        var source = Signal.of("before");
        var editor = (TextEditorWidget) TextEditor.controlled(source, source::set)
                .monospace(TestFonts.chain()).materialize();
        try (var h = host()) {
            h.mount(editor);
            h.runtime().runEventBatch(() -> {
                editor.document().insert(0, "!");
                assertEquals("!before", source.peek());
                source.set("before");
            });
            h.commit();
            assertEquals("before", editor.document().snapshot().fullText());
        }
    }

    /// Both controlled editors publish only local committed text and ignore superseded external writes.
    @Test void controlledDocumentChanges() {
        for (boolean area : new boolean[] {false, true}) {
            var source = Signal.of("abc");
            var changes = new ArrayList<String>();
            PieceTableDocument document;
            try (var h = host()) {
                if (area) {
                    var field = TextAreaWidget.controlled(source, changes::add);
                    document = field.editor().fonts(TestFonts.chain()).document();
                    h.mount(field);
                } else {
                    var editor = (TextEditorWidget) TextEditor.controlled(source, changes::add)
                            .monospace(TestFonts.chain()).materialize();
                    document = editor.document();
                    h.mount(editor);
                }
                h.runtime().runEventBatch(() -> source.set("external"));
                h.commit();
                assertEquals("external", document.snapshot().fullText());
                document.updatePreedit(0, 0, "candidate");
                document.clearPreedit();
                assertTrue(changes.isEmpty());
                h.runtime().runEventBatch(() -> {
                    source.set("pending");
                    document.insert(0, "!");
                });
                h.commit();
                assertEquals("!external", document.snapshot().fullText());
                assertEquals(List.of("!external"), changes);
                h.runtime().runEventBatch(() -> source.set("latest"));
                h.commit();
                assertEquals("latest", document.snapshot().fullText());
            }
            document.insert(0, "detached");
            assertEquals(List.of("!external"), changes);
        }
    }
}
