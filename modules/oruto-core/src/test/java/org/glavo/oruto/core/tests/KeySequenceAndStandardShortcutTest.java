package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusedValueKey;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.ActiveKeySequence;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.SequenceMatch;
import org.glavo.oruto.core.input.ShortcutPlatform;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for multi-step {@link KeyboardAccelerator} sequences and {@link StandardShortcut}.
@NotNullByDefault
final class KeySequenceAndStandardShortcutTest {
    /// Helper creating a key event with optional printable text.
    private static KeyEvent key(KeyAction action, PhysicalKey pk, int mods, @Nullable String text, long nanos) {
        return new KeyEvent(action, pk, null, null, false, text, mods, nanos);
    }

    /// Callers cannot change a widget's accelerator registrations or focused values through accessors.
    @Test
    void widgetBindingsAreReadOnly() {
        var widget = BoxWidget.create();
        var key = FocusedValueKey.<String>of("document");
        widget.focusedValue(key, "first");
        widget.accelerator(KeyboardAccelerator.primary(PhysicalKey.C), () -> {});
        var values = widget.localFocusedValuesMap();
        var bindings = widget.acceleratorBindings();
        assertThrows(UnsupportedOperationException.class, values::clear);
        assertThrows(UnsupportedOperationException.class, bindings::clear);

        widget.focusedValue(key, "second");
        widget.accelerator(KeyboardAccelerator.primary(PhysicalKey.X), () -> {});
        assertEquals("second", values.get(key));
        assertEquals(1, bindings.size());
        assertEquals(2, widget.acceleratorBindings().size());
    }

    /// Verifies `PARTIAL_MATCH` / `EXACT_MATCH` progression, formatting, and modifier-only tolerance.
    @Test
    void sequenceMatchingAndFormatting() {
        var chord = KeyboardAccelerator.primary(PhysicalKey.K).then(KeyboardAccelerator.primary(PhysicalKey.C));
        assertTrue(chord.isMultiStep());
        assertEquals(2, chord.stepCount());
        assertEquals("Ctrl+K, Ctrl+C", chord.formatDisplay(KeyEvent.CTRL, false));
        assertEquals("⌘K ⌘C", chord.formatDisplay(KeyEvent.META, true));
        assertEquals("Control+K, Control+C", chord.formatA11y(KeyEvent.CTRL));

        var first = key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, 0L);
        var second = key(KeyAction.DOWN, PhysicalKey.C, KeyEvent.CTRL, null, 10L);
        assertEquals(SequenceMatch.PARTIAL_MATCH, chord.matchSequence(List.of(first), KeyEvent.CTRL));
        assertEquals(SequenceMatch.EXACT_MATCH, chord.matchSequence(List.of(first, second), KeyEvent.CTRL));
        assertEquals(SequenceMatch.NO_MATCH, chord.matchSequence(List.of(second), KeyEvent.CTRL));
        assertEquals(SequenceMatch.NO_MATCH, chord.matchSequence(List.of(first, second, second), KeyEvent.CTRL));
        assertTrue(PhysicalKey.CONTROL_LEFT.isModifier());
        assertTrue(PhysicalKey.CAPS_LOCK.isModifier());
        assertFalse(PhysicalKey.K.isModifier());

        var redoWin = StandardShortcut.REDO.resolve(ShortcutPlatform.WINDOWS);
        assertEquals(2, redoWin.size());
        assertEquals("Ctrl+Y", redoWin.getFirst().formatDisplay(KeyEvent.CTRL, false));
        assertEquals("Ctrl+Shift+Z", redoWin.get(1).formatDisplay(KeyEvent.CTRL, false));
        var redoMac = StandardShortcut.REDO.resolve(ShortcutPlatform.MACOS);
        assertEquals(1, redoMac.size());
        assertEquals("⇧⌘Z", redoMac.getFirst().formatDisplay(KeyEvent.META, true));
    }

    /// Verifies multi-step chords execute cleanly inside a focused TextInput without leaking characters,
    /// while tolerating intermediate modifier presses.
    @Test
    void multiStepChordDoesNotLeakIntoFocusedTextInput() {
        var editor = TextInput.of("hello");
        var fired = new AtomicInteger();
        var root = ColumnWidget.create().children(editor);
        root.accelerator(
                KeyboardAccelerator.primary(PhysicalKey.K).then(PhysicalKey.C),
                null,
                fired::incrementAndGet,
                "Comment line");

        var env = Environment.empty().with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.WINDOWS);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300, 120), 1f, Color.WHITE);
            ui.mount(root, env);
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(editor, null), FocusOrigin.PROGRAMMATIC);

            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, 1_000_000L));
            @Nullable ActiveKeySequence active = ui.activeKeySequenceSignal().peek();
            assertNotNull(active);
            assertEquals(1, active.enteredPrefix().size());
            assertEquals(1, active.continuations().size());
            assertEquals("Comment line", active.continuations().getFirst().label());

            // Intermediate lone modifier key must not interrupt the pending chord.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.CONTROL_LEFT, KeyEvent.CTRL, null, 2_000_000L));
            assertNotNull(ui.activeKeySequenceSignal().peek());

            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.C, 0, "c", 3_000_000L));
            assertEquals(1, fired.get());
            assertEquals("hello", editor.text());
            assertNull(ui.activeKeySequenceSignal().peek());
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());

            // Stray non-matching tail cancels the sequence and is consumed without typing into editor.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, 4_000_000L));
            assertNotNull(ui.activeKeySequenceSignal().peek());
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.X, 0, "x", 5_000_000L));
            assertEquals("hello", editor.text());
            assertNull(ui.activeKeySequenceSignal().peek());
            assertEquals(1, fired.get());
        }
    }

    /// Verifies Escape, pointer press, timeout, and window blur each cancel pending sequences cleanly.
    @Test
    void cancellationPathsAndTimeoutClearPendingSequence() {
        var host = new VirtualOutputHost();
        var root = BoxWidget.create().size(200, 120);
        var fired = new AtomicInteger();
        root.accelerator(KeyboardAccelerator.primary(PhysicalKey.K).then(KeyboardAccelerator.primary(PhysicalKey.S)),
                fired::incrementAndGet);
        var env = Environment.empty().with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.WINDOWS);
        try (var window = host.createWindow(new WindowDescriptor("Chord", new Size(200, 120), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var ui = session.runtime();
            ui.setKeySequenceTimeout(Duration.ofMillis(1500));
            session.mount(root, env);

            // Escape cancellation.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, 0L));
            assertNotNull(ui.activeKeySequenceSignal().peek());
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.ESCAPE, 0, null, 1_000_000L));
            assertNull(ui.activeKeySequenceSignal().peek());

            // Pointer press cancellation.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, 2_000_000L));
            assertNotNull(ui.activeKeySequenceSignal().peek());
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    10, 10, 3_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertNull(ui.activeKeySequenceSignal().peek());

            // Timeout cancellation.
            long start = ui.deadlines().nowNanos();
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, start));
            @Nullable ActiveKeySequence pending = ui.activeKeySequenceSignal().peek();
            assertNotNull(pending);
            ui.dispatchDueDeadlines(pending.expiresAtNanos());
            assertNull(ui.activeKeySequenceSignal().peek());
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());

            // Window focus loss cancellation.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, start + 2_000_000L));
            assertNotNull(ui.activeKeySequenceSignal().peek());
            session.onFocusChanged(false);
            host.drainPending();
            assertNull(ui.activeKeySequenceSignal().peek());
            assertEquals(0, fired.get());
        } finally {
            host.close();
        }
    }

    /// Verifies `ShortcutOverrideEvent` preempts prefix entry and exact-vs-prefix collision notifies diagnostics.
    @Test
    void shortcutOverrideAndCollisionDiagnostics() {
        var editor = BoxWidget.create().size(100, 40).focusable(true);
        editor.onShortcutOverride(ev -> {
            if (ev.keyEvent().physicalKey() == PhysicalKey.K && (ev.keyEvent().modifiersMask() & KeyEvent.CTRL) != 0) {
                ev.acceptOverride();
            }
        });
        var root = ColumnWidget.create().children(editor);
        var fired = new AtomicInteger();
        root.accelerator(KeyboardAccelerator.primary(PhysicalKey.K).then(PhysicalKey.C), fired::incrementAndGet);

        var env = Environment.empty().with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.WINDOWS);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 100), 1f, Color.WHITE);
            ui.mount(root, env);
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(editor, null), FocusOrigin.PROGRAMMATIC);

            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, 0L));
            assertNull(ui.activeKeySequenceSignal().peek());
            assertEquals(0, fired.get());
        }

        // Exact single-step Ctrl+K and multi-step Ctrl+K, C collide: diagnostic fires and exact wins.
        var exactFired = new AtomicInteger();
        var chordFired = new AtomicInteger();
        var ambiguous = new AtomicReference<List<org.glavo.oruto.core.component.Widget>>();
        var host = BoxWidget.create().size(200, 100);
        host.accelerator(KeyboardAccelerator.primary(PhysicalKey.K), exactFired::incrementAndGet);
        host.accelerator(KeyboardAccelerator.primary(PhysicalKey.K).then(PhysicalKey.C), chordFired::incrementAndGet);
        try (var ui = new UIRuntime()) {
            ui.setAmbiguousShortcutListener((_, owners) -> ambiguous.set(owners));
            ui.configureViewport(new Size(200, 100), 1f, Color.WHITE);
            ui.mount(host, env);
            ui.commitFrame(0L);

            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.K, KeyEvent.CTRL, null, 0L));
            assertEquals(1, exactFired.get());
            assertEquals(0, chordFired.get());
            assertNotNull(ambiguous.get());
            assertEquals(2, ambiguous.get().size());
            assertNull(ui.activeKeySequenceSignal().peek());
        }
    }

    /// Verifies `StandardShortcut.REDO` dispatches both `Ctrl+Y` and `Ctrl+Shift+Z` on Windows.
    @Test
    void standardShortcutRedoDispatchesPlatformAlternates() {
        var redoCount = new AtomicInteger();
        var box = BoxWidget.create().size(100, 40);
        box.standardShortcut(StandardShortcut.REDO, redoCount::incrementAndGet);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 40), 1f, Color.WHITE);
            ui.mount(box, Environment.empty().with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.WINDOWS));
            ui.commitFrame(0L);

            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.Y, KeyEvent.CTRL, null, 0L));
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.Z, KeyEvent.CTRL | KeyEvent.SHIFT, null, 1L));
            assertEquals(2, redoCount.get());
        }
    }
}
