package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Focus, pointer ownership and hit geometry share the lifetime of a binding.
@NotNullByDefault
final class FocusAndErrorRecoveryTest {
    /// A viewport large enough for several adjacent controls.
    private static UIRuntime window(Widget root) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(360, 180), 1.25f, Color.WHITE);
        ui.mount(root);
        ui.commitFrame(0);
        return ui;
    }

    /// Query the active target, failing if focus was lost.
    private static FocusTarget current(UIRuntime ui) {
        return Objects.requireNonNull(ui.focusManager().currentFocus());
    }

    /// Sends an unhandled physical navigation command.
    private static void key(UIRuntime ui, PhysicalKey key, int modifiers) {
        ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, key, null, null, false, null, modifiers, 0));
    }

    /// Reads the current hit bounds rather than guessing the control's position.
    private static void down(UIRuntime ui, Widget widget) {
        var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
        var box = Objects.requireNonNull(hits.entry(widget, null)).worldBounds();
        assertTrue(ui.inputDispatcher().dispatch(new PointerEvent(7, PointerKind.MOUSE,
                PointerAction.DOWN, box.centerX(), box.centerY(), 0, hits.surfaceGeneration(), hits.commitVersion())));
    }

    /// A pointer switches modality on the same widget. Disabled controls are skipped.
    @Test
    void tabOrderAndModality() {
        var a = Button.of("A");
        var b = Button.of("B");
        var c = Button.of("C");
        b.disabled(true);
        c.focusScope(new FocusScopeConfig(false, 1));
        try (var ui = window(RowWidget.create().children(a, b, c))) {
            key(ui, PhysicalKey.TAB, 0);
            assertSame(c, current(ui).widget());
            key(ui, PhysicalKey.TAB, 0);
            assertSame(a, current(ui).widget());
            assertTrue((a.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0);
            down(ui, a);
            assertSame(a, current(ui).widget());
            assertEquals(0, a.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask());
            assertTrue((a.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0);
            key(ui, PhysicalKey.TAB, KeyEvent.SHIFT);
            assertSame(c, current(ui).widget());
            assertFalse(ui.focusManager().requestFocus(new FocusTarget(b), true));
            assertFalse(ui.focusManager().requestFocus(new FocusTarget(Button.of("Detached")), true));
            ui.focusManager().clearFocus();
            assertNull(ui.focusManager().currentFocus());
        }
    }

    /// A trapped scope wraps in both directions, including the two independent thumbs.
    @Test
    void modalScope() {
        var before = Button.of("outside");
        var first = Button.of("inside");
        var slider = RangeSlider.of(0, 10, 1, 2, 8);
        var modal = ColumnWidget.create().children(first, slider).focusScope(new FocusScopeConfig(true, 0));
        try (var ui = window(RowWidget.create().children(before, modal))) {
            var focus = ui.focusManager();
            assertTrue(focus.moveFocusNext());
            assertSame(first, current(ui).widget());
            assertTrue(focus.moveFocusNext());
            assertSame(RangeSlider.LOWER_THUMB, current(ui).partId());
            assertTrue(focus.moveFocusNext());
            assertSame(RangeSlider.UPPER_THUMB, current(ui).partId());
            assertTrue(focus.moveFocusNext());
            assertSame(first, current(ui).widget());
            assertTrue(focus.moveFocusPrevious());
            assertSame(RangeSlider.UPPER_THUMB, current(ui).partId());
            assertFalse(focus.requestFocus(new FocusTarget(before), true));
        }
    }

    /// Navigation uses physical projected centers and never wraps on a missing direction.
    @Test
    void directionalNavigation() {
        var a = Button.of("A");
        var b = Button.of("B");
        var c = Button.of("C");
        var d = Button.of("D");
        try (var ui = window(ColumnWidget.create().gap(6).children(RowWidget.create().children(a, b), RowWidget.create().children(c, d)))) {
            var focus = ui.focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(a), false));
            assertTrue(focus.moveFocusDirection(FocusDirection.RIGHT));
            assertSame(b, current(ui).widget());
            assertTrue(focus.moveFocusDirection(FocusDirection.DOWN));
            assertSame(d, current(ui).widget());
            assertFalse(focus.moveFocusDirection(FocusDirection.DOWN));
            assertTrue(focus.moveFocusDirection(FocusDirection.LEFT));
            assertSame(c, current(ui).widget());
            assertTrue(focus.moveFocusDirection(FocusDirection.UP));
            assertSame(a, current(ui).widget());
        }
    }

    /// An error retires the entire captured branch and restores the nearest surviving focus owner.
    @Test
    void recoveryReleasesCaptureAndRestoresFocus() {
        var crash = Signal.ofBoolean(false);
        var button = Button.of("Press");
        var cancellations = new AtomicInteger();
        button.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.CANCEL) cancellations.incrementAndGet();
        });
        var broken = new ContainerWidget().children(button);
        broken.focusable(true);
        broken.style(s -> s.opacity(() -> {
            if (crash.get()) throw new IllegalStateException("Injected failure");
            return 1f;
        }));
        var fallback = new ContainerWidget();
        var survivor = new ContainerWidget().children(new ErrorBoundary(broken, ignored -> fallback));
        survivor.focusable(true);
        var root = new ContainerWidget().children(survivor).focusable(true);
        try (var ui = window(root)) {
            var releases = new ArrayList<Widget>();
            ui.setUnmountHook(releases::add);
            var guard = button.mountGuard();
            var scope = button.mountScope();
            down(ui, button);
            assertNotNull(ui.inputDispatcher().capturedTarget(7));
            assertSame(button, current(ui).widget());
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(button), true));
            crash.set(true);
            ui.commitFrame(1);
            assertTrue(fallback.isMounted());
            assertFalse(guard.isAlive());
            assertTrue(scope.isDisposed());
            assertTrue(releases.contains(button));
            assertEquals(1, cancellations.get());
            assertNull(ui.inputDispatcher().capturedTarget(7));
            assertSame(survivor, current(ui).widget());
            assertTrue((survivor.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0);
            assertNull(Objects.requireNonNull(ui.lastHitTestSnapshot()).entry(button, null));
            ui.unmount();
            ui.commitFrame(2);
            assertNull(ui.focusManager().currentFocus());
        }
    }

    /// An atomic publish failure leaves scene, hit geometry and subscriber state at the same version.
    @Test
    void rejectedSnapshot() {
        var button = Button.of("A");
        button.testTag("target");
        try (var ui = window(button)) {
            var versions = new ArrayList<Long>();
            ui.semanticsBus().subscribe(patch -> versions.add(patch.commitVersion()));
            ui.commitFrame(1);
            var scene = Objects.requireNonNull(ui.lastScene());
            var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> { throw new IllegalStateException("Rejected"); });
            button.disabled(true);
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(2));
            assertSame(hits, ui.lastHitTestSnapshot());
            assertSame(scene, ui.lastScene());
            assertEquals(List.of(2L), versions);
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {});
            ui.commitFrame(3);
            assertEquals(List.of(2L, 3L), versions);
            assertEquals(3, Objects.requireNonNull(ui.lastHitTestSnapshot()).commitVersion());
        }
    }

    /// Mounting a modal focus trap clears focus held by a background control, and disabled parts block input.
    @Test
    void modalTrapValidationAndDisabledPart() {
        var outside = Button.of("Outside");
        var showModal = Signal.ofBoolean(false);
        var modal = ColumnWidget.create().children(Button.of("Inside")).focusScope(new FocusScopeConfig(true, 0));
        var root = RowWidget.create().children(outside, org.glavo.oruto.core.component.ShowWidget.when(showModal::get, () -> modal));
        try (var ui = window(root)) {
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(outside), true));
            showModal.set(true);
            ui.commitFrame(1);
            assertNull(ui.focusManager().currentFocus());
        }
        var part = org.glavo.oruto.core.control.PartId.of("disabledPart");
        /// Minimal control exposing one disabled part without disabling the widget itself.
        @NotNullByDefault
        final class PartControl extends org.glavo.oruto.core.control.Control<PartControl, org.glavo.oruto.core.control.ControlBehavior<PartControl>> {
            /// Initializes with a no-op behavior and skin.
            PartControl() {
                super(new org.glavo.oruto.core.control.ControlBehavior<>() {
                    @Override public boolean perform(PartControl c, org.glavo.oruto.core.control.@org.jetbrains.annotations.Nullable PartId p,
                                                     org.glavo.oruto.core.semantics.SemanticAction a, @org.jetbrains.annotations.Nullable Object arg) {
                        return true;
                    }
                }, new org.glavo.oruto.core.control.ControlSkin<>() {
                    @Override public org.glavo.oruto.core.layout.LayoutMetrics measure(PartControl c, org.glavo.oruto.core.layout.LayoutContext cx,
                                                                                   org.glavo.oruto.core.layout.BoxConstraints limits) {
                        var size = limits.constrain(new Size(10, 10));
                        return org.glavo.oruto.core.layout.LayoutMetrics.of(size.width(), size.height());
                    }
                    @Override public void paint(PartControl c, org.glavo.oruto.scene.Canvas canvas, org.glavo.oruto.base.geometry.Rect bounds, float scale) {}
                });
            }
            /// Marks the test part as disabled without setting widget PseudoState.DISABLED.
            @Override public boolean isPartDisabled(org.glavo.oruto.core.control.PartId p) {
                return p == part;
            }
        }
        var control = new PartControl();
        try (var ui = window(control)) {
            assertNotNull(ui.lastHitTestSnapshot());
            assertFalse(control.performAction(part, org.glavo.oruto.core.semantics.SemanticAction.CLICK, null));
            assertTrue(control.performAction(null, org.glavo.oruto.core.semantics.SemanticAction.CLICK, null));
        }
    }

    /// Unmounting a branch prunes remembered focus entries stored on descendants inside that branch.
    @Test
    void unmountPrunesRememberedDescendants() {
        var visible = Signal.ofBoolean(true);
        var first = Button.of("First");
        var second = Button.of("Second");
        var innerScope = new ContainerWidget().children(first, second)
                .focusScope(FocusScopeConfig.DEFAULT.withRememberLastFocus(true));
        var branch = new ContainerWidget().children(innerScope);
        var host = RowWidget.create().children(org.glavo.oruto.core.component.ShowWidget.when(visible::get, () -> branch));
        try (var ui = window(host)) {
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(second), true));
            visible.set(false);
            ui.commitFrame(1);
            visible.set(true);
            ui.commitFrame(2);
            assertTrue(ui.focusManager().focusInitial(innerScope, org.glavo.oruto.core.focus.FocusOrigin.KEYBOARD));
            assertSame(first, current(ui).widget());
        }
    }
}
