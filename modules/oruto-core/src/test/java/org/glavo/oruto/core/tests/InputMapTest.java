package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.AcceleratorScope;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 109C layered {@link InputMap}, tombstones, specificity, shortcut override, and presets.
@NotNullByDefault
final class InputMapTest {
    private static Environment env(int primaryMask, KeymapPreset preset) {
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.PRIMARY_MODIFIER_MASK, primaryMask)
                .with(KeymapPreset.KEY, preset);
    }

    @Test
    void precedenceTombstoneSpecificityAndZeroAllocationSharing() {
        var clicks = new AtomicInteger();
        var customHits = new AtomicInteger();
        var b1 = Button.of("A", clicks::incrementAndGet);
        var b2 = Button.of("B");
        assertSame(b1.behavior().defaultInputMap(), b2.behavior().defaultInputMap());
        assertSame(Button.DEFAULT_INPUT_MAP, b1.behavior().defaultInputMap());

        var override = InputMap.<Button>builder()
                .unbind(KeyPattern.down(PhysicalKey.ENTER))
                .bind(KeyPattern.down(PhysicalKey.LEFT, ModifierSpec.PRIMARY.withShift(ModifierMatch.ANY)),
                        c -> customHits.addAndGet(1))
                .bind(KeyPattern.down(PhysicalKey.LEFT, ModifierSpec.PRIMARY_SHIFT),
                        c -> customHits.addAndGet(100))
                .build();
        b1.inputMapOverride(override);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(b1, env(KeyEvent.CTRL, KeymapPreset.STANDARD));
            ui.commitFrame(1L);
            ui.focusManager().requestFocus(new FocusTarget(b1, null), false);

            // Unbind tombstone suppresses CONTROL_DEFAULT Enter activation.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ENTER, null, null, false, null, 0, 2L));
            assertEquals(0, clicks.get());

            // Space still falls through to CONTROL_DEFAULT.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.SPACE, null, null, false, " ", 0, 3L));
            assertEquals(1, clicks.get());

            // Specificity: exact Ctrl+Shift+Left (+100) beats Ctrl+ANY(Shift)+Left (+1).
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.LEFT, null, null, false, null,
                    KeyEvent.CTRL | KeyEvent.SHIFT, 4L));
            assertEquals(100, customHits.get());
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.LEFT, null, null, false, null,
                    KeyEvent.CTRL, 5L));
            assertEquals(101, customHits.get());
        }
    }

    @Test
    void shortcutOverrideArbitrationWithWindowAccelerator() {
        var windowHits = new AtomicInteger();
        var controlHits = new AtomicInteger();
        var btn = Button.of("Target");
        btn.inputMapOverride(InputMap.<Button>builder()
                .bindWithOverride(KeyPattern.primary(PhysicalKey.K), (c, cx) -> {
                    controlHits.incrementAndGet();
                    cx.preventDefault();
                })
                .build());
        var root = BoxWidget.create().child(btn);
        root.accelerator(KeyboardAccelerator.primary(PhysicalKey.K).withScope(AcceleratorScope.WINDOW),
                windowHits::incrementAndGet);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(root, env(KeyEvent.CTRL, KeymapPreset.STANDARD));
            ui.commitFrame(1L);
            ui.focusManager().requestFocus(new FocusTarget(btn, null), false);

            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.K, null, null, false, null, KeyEvent.CTRL, 2L));
            assertEquals(1, controlHits.get());
            assertEquals(0, windowHits.get(), "bindWithOverride must claim ShortcutOverrideEvent before window accelerator");
        }
    }

    @Test
    void textInputSwitchesKeymapPresetCleanly() {
        var input = TextInput.of("hello world");
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 60f), 1f, Color.WHITE);
            ui.mount(input, env(KeyEvent.CTRL, KeymapPreset.EMACS_TEXT));
            ui.commitFrame(1L);
            ui.focusManager().requestFocus(new FocusTarget(input, null), false);

            // Emacs Ctrl+A jumps to line start (0).
            input.select(5, 5);
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.A, null, null, false, null, KeyEvent.CTRL, 2L));
            assertEquals(0, input.selectionStartUTF16());
            assertEquals(0, input.selectionEndUTF16());

            // Emacs Ctrl+E jumps to end of line.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.E, null, null, false, null, KeyEvent.CTRL, 3L));
            assertEquals(11, input.selectionStartUTF16());

            // Emacs Ctrl+K kills to end of line from caret 5.
            input.select(5, 5);
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.K, null, null, false, null, KeyEvent.CTRL, 4L));
            assertEquals("hello", input.text());
        }

        // macOS preset uses Alt+Left/Right for word navigation.
        var macInput = TextInput.of("one two");
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 60f), 1f, Color.WHITE);
            ui.mount(macInput, env(KeyEvent.META, KeymapPreset.MACOS));
            ui.commitFrame(1L);
            ui.focusManager().requestFocus(new FocusTarget(macInput, null), false);
            macInput.select(7, 7);
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.LEFT, null, null, false, null, KeyEvent.ALT, 5L));
            assertTrue(macInput.selectionStartUTF16() <= 4, "Alt+Left should jump left by a word on MACOS preset");
        }
    }
}
