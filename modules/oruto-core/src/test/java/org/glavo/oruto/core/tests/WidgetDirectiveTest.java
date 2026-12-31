package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.LongPressEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.PortalKey;
import org.glavo.oruto.core.widgets.StackWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link WidgetDirective}, {@link WidgetModifiers} builder consolidation,
/// {@link UIRuntime#onOutsidePointerPress}, and built-in {@link WidgetDirectives}.
@NotNullByDefault
final class WidgetDirectiveTest {
    /// Dispatches a mouse press at logical coordinates {@code (x, y)}.
    private static void pointerDown(UIRuntime ui, float x, float y, long timestampNanos) {
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                x, y, timestampNanos, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Dispatches a mouse release at logical coordinates {@code (x, y)}.
    private static void pointerUp(UIRuntime ui, float x, float y, long timestampNanos) {
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                x, y, timestampNanos, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Verifies zero-wrapper attachment, direct-child layout preservation, composition ordering, and imperative use().
    @Test
    void zeroWrapperAttachmentAndCompositionOrder() {
        var order = new ArrayList<String>();
        var sheet = StyleSheet.of(b -> b.set(StyleKey.OPACITY, 0.5f));
        WidgetDirective d1 = w -> {
            order.add("d1:" + w.testTag() + ":" + (w.fixedSize() != null));
        };
        WidgetDirective d2 = w -> order.add("d2:" + w.testTag());
        WidgetDirective composed = WidgetDirective.compose(
                List.of(WidgetDirective.EMPTY, d1.andThen(WidgetDirective.EMPTY), d2));

        assertSame(WidgetModifiers.EMPTY, WidgetModifiers.EMPTY.withDirective(WidgetDirective.EMPTY));
        assertSame(d1, WidgetDirective.EMPTY.andThen(d1));
        assertSame(d1, d1.andThen(WidgetDirective.EMPTY));

        var boxSpec = Box.empty()
                .fixedSize(40f, 30f)
                .style(sheet)
                .testTag("card")
                .use(composed);
        var flex = FlexWidget.create(FlexDirection.INLINE)
                .children(FlexLayoutData.grow(1).applyTo(boxSpec.materialize()));
        assertEquals(1, flex.children().size());
        Widget directChild = flex.children().getFirst();
        assertInstanceOf(BoxWidget.class, directChild);
        assertEquals(List.of("d1:card:true", "d2:card"), order);

        var imp = BoxWidget.create().testTag("imp");
        order.clear();
        imp.use(d1).use(d2);
        assertEquals(List.of("d1:imp:false", "d2:imp"), order);
    }

    /// Verifies last-write-wins scalar modifiers and additive list modifiers after Builder consolidation.
    @Test
    void widgetModifiersPreservesScalarAndAdditiveSemantics() {
        var calls = new ArrayList<String>();
        var box = Box.empty()
                .opacity(0.2f)
                .opacity(0.8f)
                .testTag("first")
                .testTag("second")
                .onPointer(EventPhase.AT_TARGET, _ -> calls.add("p1"))
                .onPointer(EventPhase.AT_TARGET, _ -> calls.add("p2"))
                .whenActive(_ -> calls.add("a1"))
                .whenActive(_ -> calls.add("a2"))
                .use(_ -> calls.add("d1"))
                .use(_ -> calls.add("d2"))
                .materialize();

        assertEquals("second", box.testTag());
        assertEquals(List.of("d1", "d2"), calls);
        calls.clear();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(box);
            ui.commitFrame(1_000_000L);
            assertEquals(List.of("a1", "a2"), calls);
            calls.clear();

            pointerDown(ui, 10f, 10f, 2_000_000L);
            assertEquals(List.of("p1", "p2"), calls);
        }
    }

    /// Verifies autoFocus on mount, onReactivate control inside Activity, and reactive enabled signal.
    @Test
    void autoFocusSupportsInitialMountReactivationAndReactiveCondition() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var onceTarget = BoxWidget.create().fixedSize(40f, 20f).focusable(true)
                .use(WidgetDirectives.autoFocus());
        var other = BoxWidget.create().fixedSize(40f, 20f).focusable(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(FlexWidget.create(FlexDirection.BLOCK).children(
                    ActivityWidget.of(mode, onceTarget), other));
            ui.commitFrame(1_000_000L);
            assertEquals(onceTarget, ui.focusManager().currentFocus().widget());

            // Hiding and showing with onReactivate=false must NOT steal focus from other.
            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(16_000_000L);
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(other), FocusOrigin.POINTER));
            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(32_000_000L);
            assertEquals(other, ui.focusManager().currentFocus().widget());
        }

        // onReactivate=true re-focuses after returning to VISIBLE.
        var reactMode = Signal.of(ActivityMode.VISIBLE);
        var reactTarget = BoxWidget.create().fixedSize(40f, 20f).focusable(true)
                .use(WidgetDirectives.autoFocus(FocusOrigin.KEYBOARD, true));
        var distractor = BoxWidget.create().fixedSize(40f, 20f).focusable(true);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(FlexWidget.create(FlexDirection.BLOCK).children(
                    ActivityWidget.of(reactMode, reactTarget), distractor));
            ui.commitFrame(1_000_000L);
            assertEquals(reactTarget, ui.focusManager().currentFocus().widget());

            reactMode.set(ActivityMode.HIDDEN);
            ui.commitFrame(16_000_000L);
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(distractor), FocusOrigin.POINTER));
            reactMode.set(ActivityMode.VISIBLE);
            ui.commitFrame(32_000_000L);
            assertEquals(reactTarget, ui.focusManager().currentFocus().widget());
        }

        // Reactive enabled condition requests focus when flipping false -> true.
        var enableFocus = Signal.ofBoolean(false);
        var condTarget = BoxWidget.create().fixedSize(40f, 20f).focusable(true)
                .use(WidgetDirectives.autoFocus(enableFocus, FocusOrigin.PROGRAMMATIC));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(condTarget);
            ui.commitFrame(1_000_000L);
            assertNull(ui.focusManager().currentFocus());

            enableFocus.set(true);
            ui.commitFrame(16_000_000L);
            assertNotNull(ui.focusManager().currentFocus());
            assertEquals(condTarget, ui.focusManager().currentFocus().widget());
        }
    }

    /// Verifies clickOutside ignores self/descendant/portaled presses, respects Activity hibernation,
    /// unmount teardown, modal barriers, and multiple independent observers.
    @Test
    void clickOutsideRespectsSubtreePortalActivityUnmountAndModalBarrier() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var showModal = Signal.ofBoolean(false);
        var showPanel = Signal.ofBoolean(true);
        var popupKey = PortalKey.of("popup");
        var hitsA = new AtomicInteger();
        var hitsB = new AtomicInteger();

        var child = BoxWidget.create().fixedSize(30f, 30f).hitTestPolicy(HitTestPolicy.OPAQUE);
        var portaledPopup = BoxWidget.create().fixedSize(40f, 40f).hitTestPolicy(HitTestPolicy.OPAQUE);
        var panelA = new ContainerWidget()
                .children(child, PortalWidget.to(popupKey, portaledPopup))
                .fixedSize(80f, 60f)
                .use(WidgetDirectives.clickOutside(hitsA::incrementAndGet));
        var panelB = BoxWidget.create()
                .fixedSize(80f, 60f)
                .use(WidgetDirectives.clickOutside(hitsB::incrementAndGet));
        var modal = new ContainerWidget() {
            {
                fixedSize(320f, 240f);
                hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            }

            @Override
            public boolean isOverlay() {
                return true;
            }
        };
        var content = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(
                        ShowWidget.when(showPanel, () -> ActivityWidget.of(mode, panelA)),
                        panelB,
                        PortalTargetWidget.stack(popupKey));
        var root = StackWidget.create().children(
                content,
                ShowWidget.when(showModal, () -> modal));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 240f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1_000_000L);

            // panelA: [0,0..80,60], panelB: [0,60..80,120], portalTarget(popup): [0,120..40,160].
            // Click inside panelA's direct child: outside for panelB only.
            pointerDown(ui, 15f, 15f, 2_000_000L);
            assertEquals(0, hitsA.get());
            assertEquals(1, hitsB.get());

            // Click inside portaledPopup (logical descendant of panelA): outside for panelB only!
            pointerDown(ui, 15f, 135f, 3_000_000L);
            assertEquals(0, hitsA.get(), "Press inside logical portal descendant must count as inside");
            assertEquals(2, hitsB.get());

            // Click in empty space outside both panels: fires both!
            pointerDown(ui, 250f, 200f, 4_000_000L);
            assertEquals(1, hitsA.get());
            assertEquals(3, hitsB.get());

            // Hibernating panelA pauses its outside-press listener.
            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(16_000_000L);
            pointerDown(ui, 250f, 200f, 17_000_000L);
            assertEquals(1, hitsA.get());
            assertEquals(4, hitsB.get());

            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(32_000_000L);

            // Modal barrier above panels blocks click-outside on both.
            showModal.set(true);
            ui.commitFrame(48_000_000L);
            pointerDown(ui, 250f, 200f, 49_000_000L);
            assertEquals(1, hitsA.get());
            assertEquals(4, hitsB.get());

            // Unmounting panelA permanently removes its observer.
            showModal.set(false);
            showPanel.set(false);
            ui.commitFrame(64_000_000L);
            pointerDown(ui, 250f, 200f, 65_000_000L);
            assertEquals(1, hitsA.get());
            assertEquals(5, hitsB.get());
        }
    }

    /// Verifies longPress directive fires after deadline and cancels on early release.
    @Test
    void longPressDirectiveFiresAfterDurationAndCancelsOnEarlyRelease() {
        var events = new ArrayList<LongPressEvent>();
        var target = BoxWidget.create().fixedSize(80f, 40f)
                .use(WidgetDirectives.longPress(Duration.ofMillis(200), events::add));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 120f), 1f, Color.WHITE);
            ui.mount(target);
            ui.commitFrame(1_000_000L);

            // Early release cancels without firing.
            pointerDown(ui, 20f, 20f, 10_000_000L);
            assertFalse(ui.dispatchDueDeadlines(150_000_000L));
            pointerUp(ui, 20f, 20f, 160_000_000L);
            assertFalse(ui.dispatchDueDeadlines(300_000_000L));
            assertTrue(events.isEmpty());

            // Holding past 200ms fires onLongPressStart.
            pointerDown(ui, 20f, 20f, 400_000_000L);
            assertTrue(ui.dispatchDueDeadlines(610_000_000L));
            assertEquals(1, events.size());
        }
    }

    /// Verifies observeSize and observeViewport compose additively with onEffectiveViewportChanged.
    @Test
    void observeSizeAndViewportComposeAdditively() {
        var callbackEvents = new ArrayList<EffectiveViewport>();
        var observedSizes = new ArrayList<Size>();
        var observedViewports = new ArrayList<EffectiveViewport>();
        var box = BoxWidget.create()
                .onEffectiveViewportChanged(callbackEvents::add)
                .use(WidgetDirectives.observeSize(observedSizes::add))
                .use(WidgetDirectives.observeViewport(observedViewports::add));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(box);
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);

            assertEquals(new Size(200f, 100f), observedSizes.getLast());
            assertEquals(200f, callbackEvents.getLast().localBounds().width(), 0.01f);
            assertEquals(200f, observedViewports.getLast().localBounds().width(), 0.01f);

            ui.configureViewport(new Size(320f, 150f), 1f, Color.WHITE);
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L);

            assertEquals(new Size(320f, 150f), observedSizes.getLast());
            assertEquals(320f, callbackEvents.getLast().localBounds().width(), 0.01f);
            assertEquals(320f, observedViewports.getLast().localBounds().width(), 0.01f);
        }
    }
}
