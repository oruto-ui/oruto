package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.interaction.DragInteraction;
import org.glavo.oruto.core.interaction.FocusInteraction;
import org.glavo.oruto.core.interaction.HoverInteraction;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.interaction.IndicationInstance;
import org.glavo.oruto.core.interaction.Interaction;
import org.glavo.oruto.core.interaction.InteractionListener;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests synchronous {@link MutableInteractionSource} lifecycle semantics, lazy signals,
/// {@link Indication} directives, and zero-default-allocation {@link org.glavo.oruto.core.control.Control} support.
@NotNullByDefault
final class InteractionSourceTest {
    /// Creates a baseline environment with in-memory fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    @Test
    void deliversPairedEventsSynchronouslyIncludingSameFramePressRelease() {
        var source = MutableInteractionSource.create();
        var log = new ArrayList<Interaction>();
        try (var _ = source.subscribe(log::add)) {
            var p1 = new PressInteraction.Press(12f, 24f);
            var r1 = new PressInteraction.Release(p1);
            var p2 = new PressInteraction.Press(5f, 6f, null, true);
            var c2 = new PressInteraction.Cancel(p2);
            var h = new HoverInteraction.Enter();
            var hx = new HoverInteraction.Exit(h);
            var f = new FocusInteraction.Focus(true);
            var fu = new FocusInteraction.Unfocus(f);
            var d = new DragInteraction.Start(1f, 2f);
            var ds = new DragInteraction.Stop(d);

            source.emit(p1);
            source.emit(r1);
            source.emit(p2);
            source.emit(c2);
            source.emit(h);
            source.emit(hx);
            source.emit(f);
            source.emit(fu);
            source.emit(d);
            source.emit(ds);

            assertEquals(List.of(p1, r1, p2, c2, h, hx, f, fu, d, ds), log);
            assertFalse(source.peekPressed());
            assertFalse(source.peekHovered());
            assertFalse(source.peekFocused());
            assertFalse(source.peekDragged());
        }
    }

    @Test
    void tracksOverlappingInteractionsByIdentityAndPartIdScoping() {
        var source = MutableInteractionSource.create();
        var partA = PartId.of("a");
        var partB = PartId.of("b");
        var pressed = source.isPressed();
        var hovered = source.isHovered();
        var focused = source.isFocused();
        var focusVisible = source.isFocusVisible();
        var dragged = source.isDragged();

        var p1 = new PressInteraction.Press(10f, 10f, partA);
        var p2 = new PressInteraction.Press(10f, 10f, partA); // Identical coordinates, distinct instance.
        var pB = new PressInteraction.Press(20f, 20f, partB);

        source.emit(p1);
        source.emit(p2);
        source.emit(pB);
        assertTrue(pressed.peek());
        assertTrue(source.peekPressed(partA));
        assertTrue(source.peekPressed(partB));
        assertFalse(source.peekPressed(null));

        source.emit(new PressInteraction.Release(p1));
        assertTrue(pressed.peek());
        assertTrue(source.peekPressed(partA));

        source.emit(new PressInteraction.Release(p2));
        assertTrue(pressed.peek());
        assertFalse(source.peekPressed(partA));
        assertTrue(source.peekPressed(partB));

        var hA = new HoverInteraction.Enter(partA);
        source.emit(hA);
        assertTrue(hovered.peek());
        assertTrue(source.peekHovered(partA));
        assertFalse(source.peekHovered(partB));

        var f1 = new FocusInteraction.Focus(partA, false);
        var f2 = new FocusInteraction.Focus(partB, true);
        source.emit(f1);
        assertTrue(focused.peek());
        assertFalse(focusVisible.peek());
        source.emit(f2);
        assertTrue(focusVisible.peek());
        source.emit(new FocusInteraction.Unfocus(f2));
        assertTrue(focused.peek());
        assertFalse(focusVisible.peek());

        var d1 = new DragInteraction.Start(0f, 0f, partA);
        source.emit(d1);
        assertTrue(dragged.peek());

        var resetLog = new ArrayList<Interaction>();
        try (var _ = source.subscribe(resetLog::add)) {
            source.reset();
        }
        assertEquals(4, resetLog.size());
        assertInstanceOf(PressInteraction.Cancel.class, resetLog.get(0));
        assertInstanceOf(DragInteraction.Cancel.class, resetLog.get(1));
        assertInstanceOf(HoverInteraction.Exit.class, resetLog.get(2));
        assertInstanceOf(FocusInteraction.Unfocus.class, resetLog.get(3));
        assertFalse(pressed.peek());
        assertFalse(hovered.peek());
        assertFalse(focused.peek());
        assertFalse(focusVisible.peek());
        assertFalse(dragged.peek());
    }

    @Test
    void handlesReentrantSubscribeAndUnsubscribeDuringDispatch() {
        var source = MutableInteractionSource.create();
        var order = new ArrayList<String>();
        var holder = new org.glavo.oruto.base.reactive.Subscription[1];
        InteractionListener late = _ -> order.add("late");
        holder[0] = source.subscribe(interaction -> {
            order.add("first:" + interaction.getClass().getSimpleName());
            holder[0].unsubscribe();
            source.subscribe(late);
        });
        source.emit(new HoverInteraction.Enter());
        source.emit(new HoverInteraction.Enter());
        assertEquals(List.of("first:Enter", "late"), order);
    }

    @Test
    void sharedSourceDrivesMultipleObserversAndEffectScopeAutoUnsubscribes() {
        var source = MutableInteractionSource.create();
        var boxA = BoxWidget.create().size(80, 40);
        var boxB = BoxWidget.create().size(80, 40);
        var seenA = new AtomicInteger();
        var seenB = new AtomicInteger();
        var detachA = new AtomicInteger();
        var detachB = new AtomicInteger();

        Indication counterInd = (owner, src) -> {
            var counter = owner == boxA ? seenA : seenB;
            var detacher = owner == boxA ? detachA : detachB;
            var sub = src.subscribe(_ -> counter.incrementAndGet());
            return new IndicationInstance() {
                @Override public void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink, @Nullable PartId part) {}
                @Override public void detach() {
                    sub.unsubscribe();
                    detacher.incrementAndGet();
                }
            };
        };

        boxA.use(WidgetDirectives.clickable(source, () -> {}))
                .use(WidgetDirectives.indication(source, counterInd));
        boxB.use(WidgetDirectives.indication(source, counterInd));

        var mode = Signal.of(ActivityMode.VISIBLE);
        var activity = ActivityWidget.of(mode, ColumnWidget.create().children(boxA, boxB));

        try (var h = HeadlessTestPlatform.create(new Size(240, 160), 1f, Color.WHITE)) {
            h.mount(activity, env());
            h.click(40f, 20f);
            assertTrue(seenA.get() >= 2);
            assertEquals(seenA.get(), seenB.get());

            // Standalone EffectScope subscription unsubscribes on close.
            var scopedCount = new AtomicInteger();
            try (var scope = new EffectScope()) {
                source.subscribe(scope, _ -> scopedCount.incrementAndGet());
                source.emit(new HoverInteraction.Enter());
                assertEquals(1, scopedCount.get());
            }
            source.emit(new HoverInteraction.Enter());
            assertEquals(1, scopedCount.get());

            // Hibernating activity detaches both observers cleanly.
            int beforeHideA = seenA.get();
            int beforeHideB = seenB.get();
            mode.set(ActivityMode.HIDDEN);
            h.commit();
            assertTrue(detachA.get() >= 1);
            assertTrue(detachB.get() >= 1);
            source.emit(new PressInteraction.Press(1f, 1f));
            assertEquals(beforeHideA, seenA.get());
            assertEquals(beforeHideB, seenB.get());
        }
    }

    @Test
    void controlKeepsNullSourceByDefaultAndEmitsWhenOptedIn() {
        var plain = Button.of("Plain", () -> {});
        assertNull(plain.interactionSource());

        var optedIn = Button.of("Opted", () -> {});
        var source = optedIn.getOrCreateInteractionSource();
        assertSame(source, optedIn.interactionSource());
        var log = new ArrayList<Interaction>();
        source.subscribe(log::add);

        try (var h = HeadlessTestPlatform.create(new Size(240, 120), 1f, Color.WHITE)) {
            h.mount(ColumnWidget.create().children(plain, optedIn), env());
            assertNull(plain.interactionSource());

            h.runtime().focusManager().requestFocus(new FocusTarget(optedIn), FocusOrigin.KEYBOARD);
            h.click(60f, 50f);
            assertTrue(log.stream().anyMatch(FocusInteraction.Focus.class::isInstance));
            assertTrue(log.stream().anyMatch(PressInteraction.Press.class::isInstance));
            assertTrue(log.stream().anyMatch(PressInteraction.Release.class::isInstance));

            // Disabling cancels any open hover/focus/press on the control.
            optedIn.disabled(true);
            h.commit();
            assertFalse(source.peekPressed());
            assertFalse(source.peekFocused());
        }
    }

    @Test
    void indicationDirectiveFollowsDynamicEnvironmentAndKeyboardSetsCenteredFlag() {
        var source = MutableInteractionSource.create();
        var log = new ArrayList<Interaction>();
        source.subscribe(log::add);

        var indOneAttached = new AtomicInteger();
        var indOneDetached = new AtomicInteger();
        var indTwoAttached = new AtomicInteger();
        var indOne = (Indication) (_, _) -> {
            indOneAttached.incrementAndGet();
            return new IndicationInstance() {
                @Override public void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink, @Nullable PartId part) {}
                @Override public void detach() { indOneDetached.incrementAndGet(); }
            };
        };
        var indTwo = (Indication) (_, _) -> {
            indTwoAttached.incrementAndGet();
            return new IndicationInstance() {
                @Override public void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink, @Nullable PartId part) {}
            };
        };

        var box = BoxWidget.create().size(120, 40)
                .use(WidgetDirectives.clickable(source, () -> {}))
                .use(WidgetDirectives.indication(source));
        var scope = new EnvironmentProvider(env().with(Environment.INDICATION, indOne), box);

        try (var h = HeadlessTestPlatform.create(new Size(240, 120), 1f, Color.WHITE)) {
            h.mount(scope, env());
            assertEquals(1, indOneAttached.get());
            assertEquals(0, indTwoAttached.get());

            scope.setOverrides(env().with(Environment.INDICATION, indTwo));
            h.advanceTime(Duration.ofMillis(16));
            assertEquals(1, indOneDetached.get());
            assertEquals(1, indTwoAttached.get());

            h.runtime().focusManager().requestFocus(new FocusTarget(box), FocusOrigin.KEYBOARD);
            h.pressKey(PhysicalKey.ENTER, 0, "");
            var kbdPress = log.stream()
                    .filter(PressInteraction.Press.class::isInstance)
                    .map(PressInteraction.Press.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertTrue(kbdPress.keyboard());
        }
    }
}
