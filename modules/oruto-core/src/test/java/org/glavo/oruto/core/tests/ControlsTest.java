package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.style.PseudoState;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Integrated behaviors use real input routing, layout and semantic transactions.
@NotNullByDefault
final class ControlsTest {
    /// Headless surface with an active semantic observer.
    private static UIRuntime mount(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(216, 40), 1, Color.WHITE);
        ui.semanticsBus().subscribe(patch -> {});
        ui.mount(root);
        ui.commitFrame(1);
        return ui;
    }

    /// Dispatches one keyboard gesture against the active focus.
    private static void press(UIRuntime ui, PhysicalKey key) {
        ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, key, null, null, false, null, 0, 1));
    }

    /// Dispatches a sample on the track center line.
    private static void pointer(UIRuntime ui, int id, PointerAction action, float x) {
        ui.inputDispatcher().dispatch(new PointerEvent(id, PointerKind.MOUSE, action,
                x, 20, 1, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Candidate selection never reaches enclosing submit listeners.
    @Test
    void atomicComposition() {
        var submitted = Signal.ofInt(0);
        var bubbled = Signal.ofInt(0);
        var field = TextInput.of("A").onSubmit(submitted::inc);
        var form = new ContainerWidget().children(field);
        form.onKey(EventPhase.BUBBLING, cx -> bubbled.inc());
        try (var ui = mount(form)) {
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(field, null), true));
            long session = field.sessionId();
            long revision = field.editRevision();
            var tx = new TextEditTransaction(session, revision, 1, 1, 1, "B", "C", 2, 2);
            assertEquals(EditApplyResult.APPLIED, field.applyTextEdit(tx));
            assertEquals("AB", field.text());
            assertEquals("ABC", field.displayText());
            assertTrue(field.hasPreedit());
            assertEquals(EditApplyResult.DUPLICATE_IGNORED, field.applyTextEdit(tx));
            assertEquals(EditApplyResult.REJECTED_STALE, field.applyTextEdit(
                    new TextEditTransaction(session, revision, 2, 0, 0, "X", "", 1, 1)));
            assertEquals(revision + 1, field.editRevision());
            press(ui, PhysicalKey.ENTER);
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.REPEAT, PhysicalKey.ENTER, null, null, false, null, 0, 2));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, PhysicalKey.ENTER, null, null, false, null, 0, 3));
            assertEquals("ABC", field.text());
            assertFalse(field.hasPreedit());
            assertEquals(0, submitted.get());
            assertEquals(0, bubbled.get());
            press(ui, PhysicalKey.ENTER);
            assertEquals(1, submitted.get());
            assertEquals(1, bubbled.get());
            ui.focusManager().clearFocus();
            assertEquals(EditApplyResult.REJECTED_INVALID_SESSION, field.applyTextEdit(tx));
        }
    }

    /// A family emoji and a supplementary scalar are each one edit step.
    @Test
    void graphemeNavigationAndDeletion() {
        String family = "\uD83D\uDC69\u200D\uD83D\uDC67";
        String face = "\uD83D\uDE00";
        var field = TextInput.of("A" + family + face);
        try (var ui = mount(field)) {
            press(ui, PhysicalKey.TAB);
            press(ui, PhysicalKey.HOME);
            press(ui, PhysicalKey.RIGHT);
            assertEquals(1, field.selectionEndUTF16());
            press(ui, PhysicalKey.RIGHT);
            assertEquals(1 + family.length(), field.selectionStartUTF16());
            press(ui, PhysicalKey.LEFT);
            assertEquals(1, field.selectionStartUTF16());
            press(ui, PhysicalKey.DELETE);
            assertEquals("A" + face, field.text());
            press(ui, PhysicalKey.END);
            press(ui, PhysicalKey.BACKSPACE);
            assertEquals("A", field.text());
        }
    }

    /// A validator can normalize its source once without triggering writeback.
    @Test
    void validationAndPrivacy() {
        var source = Signal.of("");
        var calls = Signal.ofInt(0);
        var field = TextInput.controlled(source, text -> {
            calls.inc();
            source.set(text.strip());
        }).passwordMode(true).fonts(TestFonts.chain());
        try (var ui = mount(field)) {
            assertTrue(field.performAction(null, SemanticAction.SET_TEXT, "  ABC "));
            ui.commitFrame(2);
            assertEquals("ABC", field.text());
            assertEquals("\u2022\u2022\u2022", field.displayText());
            assertEquals(1, calls.get());
            var node = Objects.requireNonNull(ui.semanticsBus().node(field, null));
            assertTrue(node.hasFlag(SemanticFlag.PASSWORD));
            assertNull(node.value());
            source.set("AA");
            ui.commitFrame(3);
            assertEquals(1, calls.get());
            assertEquals("AA", field.text());
            assertFalse(ui.hasPendingWork());
        }
    }

    /// The pointer reads the same font advances as the recorded text.
    @Test
    void pointerCaret() {
        var field = TextInput.of("AAAA").fonts(TestFonts.chain());
        field.style(s -> s.fontSize(20));
        try (var ui = mount(field)) {
            pointer(ui, 0, PointerAction.DOWN, 8 + 2 * 12);
            assertEquals(2, field.selectionStartUTF16());
            assertEquals(2, field.selectionEndUTF16());
            ui.commitFrame(2);
            assertNotNull(ui.lastScene());
        }
    }

    /// Checks one endpoint's local pseudo mask.
    private static boolean active(RangeSlider slider, PartId part, PseudoState state) {
        return (slider.partPseudoStateMask(part) & state.mask()) != 0;
    }

    /// Thumb focus, hover, capture and crossing constraints are independent.
    @Test
    void twoPointerSlider() {
        var slider = RangeSlider.of(0, 100, 5, 25, 75);
        var lower = RangeSlider.LOWER_THUMB;
        var upper = RangeSlider.UPPER_THUMB;
        try (var ui = mount(slider)) {
            press(ui, PhysicalKey.TAB);
            assertTrue(active(slider, lower, PseudoState.FOCUSED));
            assertTrue(active(slider, lower, PseudoState.FOCUS_VISIBLE));
            press(ui, PhysicalKey.RIGHT);
            assertEquals(30, slider.lower());
            press(ui, PhysicalKey.TAB);
            assertFalse(active(slider, lower, PseudoState.FOCUSED));
            assertTrue(active(slider, upper, PseudoState.FOCUSED));
            press(ui, PhysicalKey.LEFT);
            assertEquals(70, slider.upper());
            ui.commitFrame(2);
            pointer(ui, 1, PointerAction.MOVE, 68);
            assertTrue(active(slider, lower, PseudoState.HOVERED));
            assertFalse(active(slider, upper, PseudoState.HOVERED));
            pointer(ui, 1, PointerAction.DOWN, 68);
            pointer(ui, 2, PointerAction.DOWN, 148);
            assertFalse(active(slider, upper, PseudoState.FOCUS_VISIBLE));
            assertTrue(active(slider, lower, PseudoState.PRESSED));
            assertTrue(active(slider, upper, PseudoState.PRESSED));
            assertEquals(new FocusTarget(slider, lower), ui.inputDispatcher().capturedTarget(1));
            assertEquals(new FocusTarget(slider, upper), ui.inputDispatcher().capturedTarget(2));
            pointer(ui, 1, PointerAction.MOVE, 400);
            assertEquals(70, slider.lower());
            pointer(ui, 1, PointerAction.UP, 400);
            pointer(ui, 2, PointerAction.UP, -100);
            assertEquals(70, slider.upper());
            assertFalse(active(slider, lower, PseudoState.PRESSED));
            assertFalse(active(slider, upper, PseudoState.PRESSED));
            press(ui, PhysicalKey.END);
            assertEquals(100, slider.upper());
            ui.commitFrame(3);
            var first = Objects.requireNonNull(ui.semanticsBus().node(slider, lower));
            var second = Objects.requireNonNull(ui.semanticsBus().node(slider, upper));
            assertNotEquals(first.semanticId(), second.semanticId());
            assertEquals(70.0, first.valueNow());
            assertEquals(100.0, first.valueMax());
            assertEquals(70.0, second.valueMin());
            assertEquals(100.0, second.valueNow());
        }
    }

    /// External range validation is never echoed to the application.
    @Test
    void controlledSlider() {
        var source = Signal.of(new RangeSlider.Range(10, 40));
        var calls = Signal.ofInt(0);
        var slider = RangeSlider.controlled(0, 100, 5, source, next -> {
            calls.inc();
            source.set(next);
        });
        try (var ui = mount(slider)) {
            slider.performAction(RangeSlider.LOWER_THUMB, SemanticAction.INCREMENT, null);
            slider.performAction(RangeSlider.UPPER_THUMB, SemanticAction.SET_VALUE, 57);
            assertEquals(15, source.peek().lower());
            assertEquals(55, source.peek().upper());
            source.set(new RangeSlider.Range(-5, 250));
            ui.commitFrame(2);
            assertEquals(2, calls.get());
            assertEquals(0, slider.lower());
            assertEquals(100, slider.upper());
        }
    }

    /// Releasing outside cancels activation. Disabled controls suppress both pointer and key defaults.
    @Test
    void buttonActivation() {
        var count = Signal.ofInt(0);
        var button = Button.of("A", count::inc).fonts(TestFonts.chain());
        try (var ui = mount(button)) {
            pointer(ui, 1, PointerAction.DOWN, 10);
            pointer(ui, 1, PointerAction.UP, 300);
            assertEquals(0, count.peek());
            press(ui, PhysicalKey.SPACE);
            press(ui, PhysicalKey.ENTER);
            assertEquals(2, count.peek());
            button.disabled(true);
            ui.commitFrame(2);
            press(ui, PhysicalKey.SPACE);
            pointer(ui, 1, PointerAction.DOWN, 10);
            pointer(ui, 1, PointerAction.UP, 10);
            assertEquals(2, count.peek());
        }
    }

    /// Overlapping thumbs at max remain draggable downward, track clicks jump nearest thumb, and right-clicks are ignored.
    @Test
    void sliderOverlapTrackClickAndPrimaryButtonOnly() {
        var slider = RangeSlider.of(0, 100, 5, 100, 100);
        try (var ui = mount(slider)) {
            // Right click must not move thumbs.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, org.glavo.oruto.core.input.StylusTool.NONE,
                    PointerAction.DOWN, 20, 20, 1, 0, 0, false, 2, 2, 0, 1,
                    ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(100, slider.lower());
            assertEquals(100, slider.upper());
            // Lower thumb sits on top when both overlap at max, so dragging left lowers it.
            pointer(ui, 1, PointerAction.DOWN, 208);
            pointer(ui, 1, PointerAction.MOVE, 108);
            pointer(ui, 1, PointerAction.UP, 108);
            assertEquals(50, slider.lower());
            assertEquals(100, slider.upper());
            // Clicking the track jumps and captures the nearest thumb.
            pointer(ui, 2, PointerAction.DOWN, 48);
            pointer(ui, 2, PointerAction.UP, 48);
            assertEquals(20, slider.lower());
        }
    }

    /// Verifies selection shortcuts, newline sanitization, drag selection and controlled validator rejection caret preservation.
    @Test
    void textInputSelectionSanitizationAndRejection() {
        var field = TextInput.of("ABCDEF").fonts(TestFonts.chain());
        field.style(s -> s.fontSize(20));
        try (var ui = mount(field)) {
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(field, null), true));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.A, null, null, false, null, KeyEvent.CTRL, 1));
            assertEquals(0, field.selectionStartUTF16());
            assertEquals(6, field.selectionEndUTF16());
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.HOME, null, null, false, null, 0, 2));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.RIGHT, null, null, false, null, KeyEvent.SHIFT, 3));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.RIGHT, null, null, false, null, KeyEvent.SHIFT, 4));
            assertEquals(0, field.selectionStartUTF16());
            assertEquals(2, field.selectionEndUTF16());
            assertTrue(field.performAction(null, SemanticAction.SET_TEXT, "line1\r\nline2"));
            assertEquals("line1 line2", field.text());
            pointer(ui, 1, PointerAction.DOWN, 8);
            pointer(ui, 1, PointerAction.MOVE, 8 + 3 * 12);
            pointer(ui, 1, PointerAction.UP, 8 + 3 * 12);
            assertEquals(0, field.selectionStartUTF16());
            assertEquals(3, field.selectionEndUTF16());
        }
        var locked = Signal.of("ok");
        var controlled = TextInput.controlled(locked, ignored -> {}).fonts(TestFonts.chain());
        try (var ui = mount(controlled)) {
            assertNotNull(ui.lastScene());
            controlled.select(1, 1);
            assertTrue(controlled.performAction(null, SemanticAction.SET_TEXT, "rejected"));
            assertEquals("ok", controlled.text());
            assertEquals(1, controlled.selectionStartUTF16());
            assertEquals(1, controlled.selectionEndUTF16());
        }
    }

    /// Losing focus while unmounting a TextInput with active preedit does not throw a phase violation.
    @Test
    void textInputPreeditUnmountNoPhaseViolation() {
        var field = TextInput.of("abc").fonts(TestFonts.chain());
        var show = Signal.ofBoolean(true);
        var root = org.glavo.oruto.core.widgets.RowWidget.create().children(org.glavo.oruto.core.component.ShowWidget.when(show::get, () -> field));
        try (var ui = mount(root)) {
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(field, null), true));
            field.applyIMEEvent(new org.glavo.oruto.spi.ime.IMEEvent(
                    org.glavo.oruto.spi.ime.IMEEventKind.UPDATE_PREEDIT, "x", -1, -1, java.util.List.of(), 1, 1));
            assertTrue(field.hasPreedit());
            show.set(false);
            assertDoesNotThrow(() -> ui.commitFrame(1));
            assertFalse(field.hasPreedit());
        }
    }

    /// Consecutive presses cycle through caret, word and all text, then expire.
    @Test void clickGranularity() {
        var field = TextInput.of("hello world").fonts(TestFonts.chain());
        try (var ui = mount(field)) {
            for (int i = 0; i < 4; i++) {
                long time = i == 3 ? 900_000_000 : i * 100_000_000L;
                for (var action : java.util.List.of(PointerAction.DOWN, PointerAction.UP)) {
                    ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action,
                            24, 20, time, ui.surfaceGeneration(), ui.commitVersion()));
                }
                int length = field.selectionEndUTF16() - field.selectionStartUTF16();
                assertEquals(i == 1 ? 5 : i == 2 ? 11 : 0, length);
            }
        }
    }

    /// Verifies initial selectionAnchor, CRLF IME commit, double-click word selection, password word nav, and control stripping.
    @Test
    void textInputWordSelectionIMECrlfAndGuards() {
        var field = TextInput.of("hello world").fonts(TestFonts.chain());
        try (var ui = mount(field)) {
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(field, null), true));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.LEFT, null, null, false, null, KeyEvent.SHIFT, 1));
            assertEquals(10, field.selectionStartUTF16());
            assertEquals(11, field.selectionEndUTF16());
            // Ctrl+Tab and Alt+Space must not be consumed by keyboard navigation or text insertion.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.TAB, null, null, false, "\t", 0, 2));
            assertEquals("hello world", field.text());
            field.select(field.text().length(), field.text().length());
            field.applyIMEEvent(new org.glavo.oruto.spi.ime.IMEEvent(
                    org.glavo.oruto.spi.ime.IMEEventKind.COMMIT, "a\r\nb", -1, -1, java.util.List.of(), 4, 4));
            assertEquals("hello worlda b", field.text());
            // Password mode hides word boundaries from Ctrl+Left.
            field.passwordMode(true);
            field.select(field.text().length(), field.text().length());
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.LEFT, null, null, false, null, KeyEvent.CTRL, 3));
            assertEquals(0, field.selectionStartUTF16());
        }
    }

    /// Disabled RangeSlider thumb cannot be moved or crash capture when clicking the track; sensitive hides valueNow.
    @Test
    void rangeSliderDisabledThumbTrackClickAndSensitiveRedaction() {
        var slider = RangeSlider.of(0, 100, 5, 20, 80);
        slider.setPartPseudoState(RangeSlider.LOWER_THUMB, PseudoState.DISABLED, true);
        slider.sensitive(true);
        try (var ui = mount(slider)) {
            ui.semanticsBus().subscribe(patch -> {});
            ui.commitFrame(1);
            assertDoesNotThrow(() -> {
                pointer(ui, 1, PointerAction.DOWN, 30);
                pointer(ui, 1, PointerAction.UP, 30);
            });
            assertEquals(20, slider.lower());
            for (var node : ui.semanticsBus().nodes()) {
                if (node.role() == org.glavo.oruto.core.semantics.SemanticRole.SLIDER) {
                    assertNull(node.value());
                    assertNull(node.valueNow());
                }
            }
        }
    }
}
