package org.glavo.oruto.widgets.osk.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.osk.OSKGamepadTriggerMode;
import org.glavo.oruto.widgets.osk.OSKHostWidget;
import org.glavo.oruto.widgets.osk.OSKInputMethodEngine;
import org.glavo.oruto.widgets.osk.OSKInputState;
import org.glavo.oruto.widgets.osk.OSKKeyboardWidget;
import org.glavo.oruto.widgets.osk.OSKTriggerPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// End-to-end gamepad closed-loop tests driving real {@link VirtualControllerCapability} presses through
/// {@link WindowHostSession}, {@link OSKHostWidget}, and {@link OSKKeyboardWidget}.
@NotNullByDefault
final class OSKFullGamepadLoopTest {
    /// Deterministic mock Pinyin engine mapping `"ni"` -> `["\u4f60", "\u6ce5", "\u62df"]`.
    @NotNullByDefault
    private static final class MockPinyinEngine implements OSKInputMethodEngine {
        @Override public String id() { return "mock-pinyin"; }
        @Override public String displayName() { return "Pinyin"; }

        @Override public OSKInputState onText(String currentPreedit, String input) {
            return stateFor(currentPreedit + input);
        }

        @Override public OSKInputState onBackspace(String currentPreedit) {
            return currentPreedit.isEmpty()
                    ? OSKInputState.EMPTY
                    : stateFor(currentPreedit.substring(0, currentPreedit.length() - 1));
        }

        @Override public OSKInputState selectCandidate(String currentPreedit, int candidateIndex) {
            var cands = stateFor(currentPreedit).candidates();
            return candidateIndex >= 0 && candidateIndex < cands.size()
                    ? OSKInputState.commit(cands.get(candidateIndex))
                    : OSKInputState.EMPTY;
        }

        @Override public OSKInputState commitPreedit(String currentPreedit) {
            return currentPreedit.isEmpty() ? OSKInputState.EMPTY : OSKInputState.commit(currentPreedit);
        }

        @Override public void reset() {}

        private static OSKInputState stateFor(String preedit) {
            if (preedit.isEmpty()) return OSKInputState.EMPTY;
            var cands = "ni".equals(preedit)
                    ? List.of("\u4f60", "\u6ce5", "\u62df")
                    : List.of(preedit);
            return new OSKInputState(preedit, cands, null);
        }
    }

    /// Creates a standard Xbox-style controller descriptor.
    private static ControllerInfo xboxPad(long id) {
        return new ControllerInfo(id, "Xbox Pad", 0x045e, 0x028e, "xbox-" + id,
                ControllerKind.GAMEPAD, ControllerGlyphStyle.XBOX, true, false, false, -1, false, "test");
    }

    /// Creates a resource tracker with the shared synthetic test font registered.
    private static ResourceLifecycleTracker newTracker() {
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new ResourceKey(ResourceKind.FONT, 1L), () -> {});
        return tracker;
    }

    /// Presses and releases a single gamepad button and commits the session.
    private static void tap(VirtualControllerCapability pads, long id, GamepadButton button, WindowHostSession session) {
        pads.pressButton(id, button);
        pads.releaseButton(id, button);
        session.commit();
    }

    /// Navigates the OSK virtual cursor onto the keycap whose label matches {@code label} using real D-pad taps.
    private static void moveToKey(VirtualControllerCapability pads, long id, OSKKeyboardWidget kb,
                                  String label, WindowHostSession session) {
        var rows = kb.layout().layer(kb.activeLayerId()).rows();
        int targetRow = -1;
        int targetCol = -1;
        for (int r = 0; r < rows.size() && targetRow < 0; r++) {
            var keys = rows.get(r).keys();
            for (int c = 0; c < keys.size(); c++) {
                if (keys.get(c).effectiveLabel(false).equals(label)) {
                    targetRow = r;
                    targetCol = c;
                    break;
                }
            }
        }
        assertTrue(targetRow >= 0, "Key not found: " + label);
        while (kb.cursorRow() < targetRow) tap(pads, id, GamepadButton.DPAD_DOWN, session);
        while (kb.cursorRow() > targetRow) tap(pads, id, GamepadButton.DPAD_UP, session);
        while (kb.cursorCol() < targetCol) tap(pads, id, GamepadButton.DPAD_RIGHT, session);
        while (kb.cursorCol() > targetCol) tap(pads, id, GamepadButton.DPAD_LEFT, session);
    }

    /// Verifies ON_CONFIRM default, full D-pad/face-button typing, backspace, space, Start submit, and B dismiss.
    @Test void confirmToTypeFullGamepadLoop() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("OSK", new Size(800, 600), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var button = Button.of("Start");
            var field = TextFieldWidget.of("");
            var oskHost = OSKHostWidget.of(ColumnWidget.create().gap(8).children(button, field))
                    .triggerPolicy(OSKTriggerPolicy.AUTO_WHEN_NO_NATIVE_IME);
            assertEquals(OSKGamepadTriggerMode.ON_CONFIRM, oskHost.gamepadTriggerMode());
            session.mount(oskHost, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            pads.connect(xboxPad(1L));

            // First D-pad focuses button and enters GAMEPAD modality.
            tap(pads, 1L, GamepadButton.DPAD_DOWN, session);
            assertEquals(InputModality.GAMEPAD, session.inputModality());
            assertSame(button, session.runtime().focusManager().currentFocus().widget());
            assertFalse(oskHost.isVisible().peek());

            // Passing focus onto the text field must NOT pop up the OSK under default ON_CONFIRM.
            tap(pads, 1L, GamepadButton.DPAD_DOWN, session);
            assertSame(field.input(), session.runtime().focusManager().currentFocus().widget());
            assertFalse(oskHost.isVisible().peek());

            // Pressing CONFIRM (SOUTH) opens the OSK and activates the keycap cursor.
            tap(pads, 1L, GamepadButton.SOUTH, session);
            assertTrue(oskHost.isVisible().peek());
            assertSame(field.input(), session.runtime().focusManager().currentFocus().widget());

            var kb = oskHost.keyboard();
            // Move right/down across keycaps without stealing focus or closing the OSK.
            tap(pads, 1L, GamepadButton.DPAD_RIGHT, session);
            tap(pads, 1L, GamepadButton.DPAD_RIGHT, session);
            tap(pads, 1L, GamepadButton.DPAD_DOWN, session);
            assertEquals(1, kb.cursorRow());
            assertEquals(2, kb.cursorCol());
            assertTrue(oskHost.isVisible().peek());
            assertSame(field.input(), session.runtime().focusManager().currentFocus().widget());

            // A types 'd', X backspaces, A types 'd', Y inserts space.
            tap(pads, 1L, GamepadButton.SOUTH, session);
            assertEquals("d", field.text());
            tap(pads, 1L, GamepadButton.WEST, session);
            assertEquals("", field.text());
            tap(pads, 1L, GamepadButton.SOUTH, session);
            tap(pads, 1L, GamepadButton.NORTH, session);
            assertEquals("d ", field.text());

            // B (EAST) closes OSK while keeping focus and visible focus ring intact on TextField.
            tap(pads, 1L, GamepadButton.EAST, session);
            assertFalse(oskHost.isVisible().peek());
            assertSame(field.input(), session.runtime().focusManager().currentFocus().widget());
            assertTrue(session.runtime().focusManager().isFocusVisible());

            // Re-open with A and close cleanly with Start (MENU).
            tap(pads, 1L, GamepadButton.SOUTH, session);
            assertTrue(oskHost.isVisible().peek());
            tap(pads, 1L, GamepadButton.START, session);
            assertFalse(oskHost.isVisible().peek());
            assertSame(field.input(), session.runtime().focusManager().currentFocus().widget());
            assertTrue(session.runtime().focusManager().isFocusVisible());
        }
    }

    /// Verifies IME candidate bar selection via LB/RB and UP from row 0, and preedit cancel before close.
    @Test void imeCandidateBarGamepadNavigationAndPreeditCancel() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("OSK-IME", new Size(800, 600), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var field = TextFieldWidget.of("");
            var oskHost = OSKHostWidget.of(field)
                    .triggerPolicy(OSKTriggerPolicy.AUTO_WHEN_NO_NATIVE_IME)
                    .inputMethods(List.of(new MockPinyinEngine()));
            session.mount(oskHost, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            pads.connect(xboxPad(1L));

            // Focus field via gamepad, then confirm to open.
            tap(pads, 1L, GamepadButton.DPAD_DOWN, session);
            assertFalse(oskHost.isVisible().peek());
            tap(pads, 1L, GamepadButton.SOUTH, session);
            assertTrue(oskHost.isVisible().peek());

            var kb = oskHost.keyboard();
            moveToKey(pads, 1L, kb, "n", session);
            tap(pads, 1L, GamepadButton.SOUTH, session);
            moveToKey(pads, 1L, kb, "i", session);
            tap(pads, 1L, GamepadButton.SOUTH, session);
            assertEquals("ni", kb.preedit().peek());
            assertEquals(List.of("\u4f60", "\u6ce5", "\u62df"), kb.candidates().peek());

            // LB / RB cycle candidates directly without leaving the current row.
            tap(pads, 1L, GamepadButton.RIGHT_SHOULDER, session);
            assertEquals(0, kb.candidateCursor());
            tap(pads, 1L, GamepadButton.RIGHT_SHOULDER, session);
            assertEquals(1, kb.candidateCursor());
            tap(pads, 1L, GamepadButton.LEFT_SHOULDER, session);
            assertEquals(0, kb.candidateCursor());
            // DOWN returns to keycap matrix row 0.
            tap(pads, 1L, GamepadButton.DPAD_DOWN, session);
            assertEquals(-1, kb.candidateCursor());

            // UP from row 0 enters candidate bar; RIGHT moves to index 1 ("\u6ce5"); SOUTH commits it.
            assertEquals(0, kb.cursorRow());
            tap(pads, 1L, GamepadButton.DPAD_UP, session);
            assertEquals(0, kb.candidateCursor());
            tap(pads, 1L, GamepadButton.DPAD_RIGHT, session);
            assertEquals(1, kb.candidateCursor());
            tap(pads, 1L, GamepadButton.SOUTH, session);
            assertEquals("\u6ce5", field.text());
            assertEquals("", kb.preedit().peek());
            assertEquals(-1, kb.candidateCursor());

            // Typing a new preedit then pressing B cancels preedit first without dismissing OSK.
            moveToKey(pads, 1L, kb, "n", session);
            tap(pads, 1L, GamepadButton.SOUTH, session);
            assertEquals("n", kb.preedit().peek());
            tap(pads, 1L, GamepadButton.EAST, session);
            assertEquals("", kb.preedit().peek());
            assertTrue(oskHost.isVisible().peek());

            // Second B closes OSK while preserving focus and visible focus ring.
            tap(pads, 1L, GamepadButton.EAST, session);
            assertFalse(oskHost.isVisible().peek());
            assertSame(field.input(), session.runtime().focusManager().currentFocus().widget());
            assertTrue(session.runtime().focusManager().isFocusVisible());
        }
    }

    /// Verifies opt-in {@link OSKGamepadTriggerMode#ON_FOCUS} opens immediately when gamepad focus enters.
    @Test void onFocusModeOpensImmediatelyUnderGamepad() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("OSK-Focus", new Size(800, 600), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var field = TextFieldWidget.of("");
            var oskHost = OSKHostWidget.of(field)
                    .triggerPolicy(OSKTriggerPolicy.TOUCH_OR_GAMEPAD)
                    .gamepadTriggerMode(OSKGamepadTriggerMode.ON_FOCUS);
            session.mount(oskHost, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            pads.connect(xboxPad(1L));

            tap(pads, 1L, GamepadButton.DPAD_DOWN, session);
            assertTrue(oskHost.isVisible().peek());
        }
    }
}
