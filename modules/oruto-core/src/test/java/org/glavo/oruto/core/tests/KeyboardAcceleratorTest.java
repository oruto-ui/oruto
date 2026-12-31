package org.glavo.oruto.core.tests;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.AcceleratorScope;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests single-source {@link KeyboardAccelerator} formatting, scoping, text-input safety, and semantics.
@NotNullByDefault
final class KeyboardAcceleratorTest {
    /// Formatting adapts cleanly between Windows/Linux and macOS conventions.
    @Test void formattingMatchesPlatform() {
        var save = KeyboardAccelerator.primary(PhysicalKey.S);
        assertEquals("Ctrl+S", save.formatDisplay(KeyEvent.CTRL, false));
        assertEquals("⌘S", save.formatDisplay(KeyEvent.META, true));
        assertEquals("Control+S", save.formatA11y(KeyEvent.CTRL));
        assertEquals("Meta+S", save.formatA11y(KeyEvent.META));
        var saveAs = KeyboardAccelerator.primaryShift(PhysicalKey.S);
        assertEquals("⇧⌘S", saveAs.formatDisplay(KeyEvent.META, true));
        assertEquals("Ctrl+Shift+S", saveAs.formatDisplay(KeyEvent.CTRL, false));
    }

    /// Respects disabled state, modal barriers, FOCUS_SUBTREE scoping, and text-input protection.
    @Test void dispatchRespectsScopeModalAndTextInput() {
        var winCount = new AtomicInteger();
        var subCount = new AtomicInteger();
        var bareCount = new AtomicInteger();
        var owner = BoxWidget.create().fixedSize(80f, 40f).focusable(true);
        owner.accelerator(KeyboardAccelerator.primary(PhysicalKey.S), winCount::incrementAndGet);
        owner.accelerator(KeyboardAccelerator.of(PhysicalKey.A), bareCount::incrementAndGet);

        var subTarget = BoxWidget.create().fixedSize(80f, 40f).focusable(true);
        var subRoot = BoxWidget.create().child(subTarget);
        subRoot.accelerator(KeyboardAccelerator.primary(PhysicalKey.R).withScope(AcceleratorScope.FOCUS_SUBTREE),
                subCount::incrementAndGet);

        var editor = TextInput.of("hello");
        var root = new EnvironmentProvider(
                Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL),
                FlexWidget.create(FlexDirection.BLOCK).children(owner, subRoot, editor));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 200f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0L);

            // Window accelerator fires without focus.
            assertTrue(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.S, null, null, false, "", KeyEvent.CTRL, 1L)));
            assertEquals(1, winCount.get());

            // FOCUS_SUBTREE does not fire outside subtree.
            assertFalse(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.R, null, null, false, "", KeyEvent.CTRL, 2L)));
            assertEquals(0, subCount.get());

            // FOCUS_SUBTREE fires when focus is inside subtree.
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(subTarget), FocusOrigin.KEYBOARD));
            assertTrue(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.R, null, null, false, "", KeyEvent.CTRL, 3L)));
            assertEquals(1, subCount.get());

            // Inside TextInput: bare 'A' must NOT fire, Ctrl+S still fires.
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.A, null, null, false, "a", 0, 4L));
            assertEquals(0, bareCount.get());
            assertTrue(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.S, null, null, false, "", KeyEvent.CTRL, 5L)));
            assertEquals(2, winCount.get());

            // Disabled owner does not fire.
            owner.disabled(true);
            ui.commitFrame(16_000_000L);
            assertFalse(ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.S, null, null, false, "", KeyEvent.CTRL, 6L)));
            assertEquals(2, winCount.get());

            // Modal barrier blocks accelerators outside the modal.
            var modalOwner = BoxWidget.create().fixedSize(80f, 40f).focusable(true);
            modalOwner.accelerator(KeyboardAccelerator.primary(PhysicalKey.S), winCount::incrementAndGet);
            var modalOverlay = BoxWidget.create().fixedSize(300f, 200f).hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            var modalRoot = new EnvironmentProvider(
                    Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL),
                    modalOwner, modalOverlay);
            ui.mount(modalRoot);
            ui.commitFrame(32_000_000L);
            assertFalse(ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.S, null, null, false, "", KeyEvent.CTRL, 7L)));
            assertEquals(2, winCount.get());
        }
    }

    /// SemanticProjection automatically exposes acceleratorKey on the owning SemanticNode.
    @Test void semanticProjectionExposesAcceleratorKey() {
        var btn = BoxWidget.create().fixedSize(80f, 30f).focusable(true);
        btn.accelerator(KeyboardAccelerator.primary(PhysicalKey.K), () -> {});
        var root = new EnvironmentProvider(
                Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL),
                btn);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            var sub = ui.semanticsBus().subscribe(ignored -> {});
            try {
                ui.mount(root);
                ui.commitFrame(0L);
                var node = ui.semanticsBus().nodes().stream()
                        .filter(n -> n.widgetNodeId() == btn.nodeId())
                        .findFirst()
                        .orElseThrow();
                assertEquals("Control+K", node.acceleratorKey());
            } finally {
                sub.close();
            }
        }
    }

    /// Verifies canonical 3-field record semantics, layout matching, and FocusHandle ShortcutOverride preemption.
    @Test void canonicalRecordAndFocusHandlePreemption() {
        var acc = KeyboardAccelerator.primaryChar('z');
        assertEquals(AcceleratorScope.WINDOW, acc.scope());
        var azerty = new KeyEvent(KeyAction.DOWN, PhysicalKey.W,
                org.glavo.oruto.core.input.LogicalKey.of('z'),
                org.glavo.oruto.core.input.LogicalKey.of('Z'),
                false, null, KeyEvent.CTRL, 1L);
        assertTrue(acc.matches(azerty, KeyEvent.CTRL));
        assertEquals("Ctrl+Z", acc.formatDisplay(KeyEvent.CTRL, false));

        var paneHits = new AtomicInteger();
        var childHits = new AtomicInteger();
        var child = BoxWidget.create().fixedSize(80, 40).focusable(true);
        child.onShortcutOverride(ev -> {
            if (ev.keyEvent().physicalKey() == PhysicalKey.F && (ev.keyEvent().modifiersMask() & KeyEvent.CTRL) != 0) {
                ev.acceptOverride();
                childHits.incrementAndGet();
            }
        });
        var pane = BoxWidget.create().child(child)
                .focusHandle(org.glavo.oruto.core.focus.FocusHandle.create()
                        .onShortcut(KeyboardAccelerator.primary(PhysicalKey.F), paneHits::incrementAndGet));

        var root = new EnvironmentProvider(
                Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL), pane);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0L);
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(child), FocusOrigin.KEYBOARD));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.F, null, null, false, null, KeyEvent.CTRL, 2L));
            assertEquals(1, childHits.get());
            assertEquals(0, paneHits.get());
        }
    }
}
