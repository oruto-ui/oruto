package org.glavo.oruto.widgets.tests;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.DrawerWidget;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.SheetWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link PresentationDetent} resolution and {@link SheetWidget} pass-through, veto, and reduced motion.
@NotNullByDefault
final class SheetTest {
    /// Monotonic synthetic event timestamp so consecutive drags never move backwards in time.
    private long nextPointerTimeNanos;
    /// Verifies Fraction, Height, and FitContent resolution and clamping.
    @Test void detentResolutionAndValidation() {
        assertEquals(400f, PresentationDetent.MEDIUM.resolveHeight(800f, 300f), 1e-4f);
        assertEquals(200f, PresentationDetent.height(200f).resolveHeight(800f, 500f), 1e-4f);
        assertEquals(150f, PresentationDetent.height(500f).resolveHeight(150f, 500f), 1e-4f);
        assertEquals(220f, PresentationDetent.fitContent().resolveHeight(800f, 220f), 1e-4f);
        assertEquals(400f, PresentationDetent.fitContent(0.5f).resolveHeight(800f, 900f), 1e-4f);
        assertThrows(IllegalArgumentException.class, () -> PresentationDetent.fraction(0f));
        assertThrows(IllegalArgumentException.class, () -> PresentationDetent.height(-10f));
    }

    /// Undimmed detent passes clicks to background content; larger detent blocks them and closes on Escape.
    @Test void undimmedPassThroughAndAllowCloseVeto() {
        var bgClicks = new AtomicInteger();
        var background = BoxWidget.create().fixedSize(400, 600)
                .hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
        background.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) bgClicks.incrementAndGet();
        });
        var canClose = new AtomicBoolean(true);
        var sheet = SheetWidget.of(BoxWidget.create().fixedSize(320, 120))
                .detents(PresentationDetent.MEDIUM, PresentationDetent.LARGE)
                .largestUndimmedDetent(PresentationDetent.MEDIUM)
                .onCloseRequest(canClose::get);

        var ui = HeadlessTestPlatform.create(new Size(400, 600), 1f, Color.WHITE);
        ui.runtime().mount(StackWidget.create().children(background, sheet),
                Environment.empty().with(Environment.REDUCED_MOTION, true));
        ui.runtime().commitFrame(1L);
        assertFalse(sheet.isOpen());

        // Open at MEDIUM (undimmed -> clicks at top pass through to background).
        sheet.open(PresentationDetent.MEDIUM);
        ui.runtime().commitFrame(2L);
        assertTrue(sheet.isOpen());
        assertTrue(sheet.isUndimmed());
        assertEquals(300f, sheet.currentHeight(), 1e-2f);

        ui.runtime().inputDispatcher().dispatch(
                new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN, 50f, 50f, 10L, 1L, 1L));
        assertEquals(1, bgClicks.get(), "Clicks above undimmed sheet must reach background");

        // Expand to LARGE (dimmed -> blocks background clicks).
        sheet.open(PresentationDetent.LARGE);
        ui.runtime().commitFrame(3L);
        assertFalse(sheet.isUndimmed());
        ui.runtime().inputDispatcher().dispatch(
                new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN, 50f, 10f, 20L, 2L, 2L));
        assertEquals(1, bgClicks.get(), "Clicks above dimmed sheet must be intercepted by scrim");

        // Veto close refuses dismissal.
        canClose.set(false);
        assertFalse(sheet.close());
        assertTrue(sheet.isOpen());

        // Allowing close dismisses cleanly.
        canClose.set(true);
        assertTrue(sheet.close());
        ui.runtime().commitFrame(4L);
        assertFalse(sheet.isOpen());
        assertEquals(0f, sheet.currentHeight(), 1e-2f);
        assertFalse(sheet.isActive());
    }

    /// Modal sheet saves previously focused control on open and restores focus on dismiss and unmount.
    @Test void focusSaveAndRestoreOnOpenDismissAndUnmount() {
        var trigger = org.glavo.oruto.widgets.ActionButtonWidget.of("Open Sheet", () -> {});
        var inside = org.glavo.oruto.widgets.ActionButtonWidget.of("Sheet Action", () -> {});
        var sheet = SheetWidget.of(inside).detents(PresentationDetent.MEDIUM, PresentationDetent.LARGE)
                .showDragHandle(false);

        try (var h = HeadlessTestPlatform.create(new Size(400, 600), 1f, Color.WHITE)) {
            var root = StackWidget.create().children(trigger, sheet);
            h.mount(root, Environment.empty().with(Environment.REDUCED_MOTION, true));
            h.pressKey(PhysicalKey.TAB, 0, null);
            var fm = h.runtime().focusManager();
            assertSame(trigger, Objects.requireNonNull(fm.currentFocus()).widget());

            h.runtime().runEventBatch(sheet::open);
            h.commit();
            assertTrue(sheet.isOpen());
            assertSame(inside, Objects.requireNonNull(fm.currentFocus()).widget());

            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertFalse(sheet.isOpen());
            assertSame(trigger, Objects.requireNonNull(fm.currentFocus()).widget());

            // Open again and remove sheet from the tree: focus returns to the saved trigger.
            h.runtime().runEventBatch(sheet::open);
            h.commit();
            assertSame(inside, Objects.requireNonNull(fm.currentFocus()).widget());
            h.runtime().runEventBatch(() -> root.children(trigger));
            h.commit();
            assertSame(trigger, Objects.requireNonNull(fm.currentFocus()).widget());
        }
    }

    /// Dispatches a pointer sample against the current hit-test snapshot.
    private static void send(HeadlessTestPlatform h, PointerEvent event) {
        h.runtime().inputDispatcher().dispatch(event);
        h.commit();
    }

    /// Simulates a vertical touch drag from {@code y0} to {@code y1}.
    private void drag(HeadlessTestPlatform h, float x0, float y0, float x1, float y1, int steps) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        long t = nextPointerTimeNanos;
        send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.DOWN,
                x0, y0, 1f, 0f, 0f, false, 1, 1, 0, t, gen, ver));
        for (int i = 1; i <= steps; i++) {
            float f = i / (float) steps;
            float x = x0 + (x1 - x0) * f;
            float y = y0 + (y1 - y0) * f;
            t += 16_000_000L;
            send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.MOVE,
                    x, y, 1f, 0f, 0f, false, 0, 1, 0, t, gen, ver));
        }
        t += 16_000_000L;
        send(h, new PointerEvent(1, PointerKind.TOUCH, StylusTool.NONE, PointerAction.UP,
                x1, y1, 0f, 0f, 0f, false, 1, 0, 0, t, gen, ver));
        nextPointerTimeNanos = t + 32_000_000L;
    }

    /// Scrollable content inside SheetWidget coordinates expansion, inner scroll, collapse, and veto rubber-band.
    @Test void sheetCoordinatesNestedScrollWithInnerScrollViewAndVeto() {
        var listCtrl = new ScrollController();
        var scroller = ScrollViewWidget.of(BoxWidget.create().size(400, 1600)).verticalController(listCtrl);
        var allowClose = new AtomicBoolean(false);
        var sheet = SheetWidget.of(scroller)
                .detents(PresentationDetent.MEDIUM, PresentationDetent.LARGE)
                .onCloseRequest(allowClose::get);

        try (var h = HeadlessTestPlatform.create(new Size(400, 600), 1f, Color.WHITE)) {
            h.mount(StackWidget.create().children(sheet),
                    Themes.light().environment().with(Environment.REDUCED_MOTION, true));
            sheet.open(PresentationDetent.MEDIUM);
            h.commit();
            assertEquals(300f, sheet.currentHeight(), 1f);
            assertEquals(0.0, listCtrl.offset(), 0.5);

            // Dragging upward expands MEDIUM (300) to LARGE (552) first, then scrolls the inner list in one gesture.
            drag(h, 200f, 520f, 200f, 180f, 10);
            assertEquals(552f, sheet.currentHeight(), 1f);
            assertTrue(listCtrl.offset() > 20.0, "Leftover upward drag must scroll inner list");

            // Scrolling back to offset 0 and pulling further downward collapses sheet back toward MEDIUM.
            listCtrl.jumpTo(10.0);
            h.commit();
            drag(h, 200f, 200f, 200f, 520f, 10);
            assertEquals(0.0, listCtrl.offset(), 0.5);
            assertTrue(sheet.isOpen(), "Vetoed close must keep sheet open");
            assertEquals(300f, sheet.currentHeight(), 1f);
        }
    }

    /// Modal DrawerWidget supports swipe-to-dismiss in LTR and RTL and snaps back when close is vetoed.
    @Test void drawerSwipeToDismissHonorsRtlAndCloseVeto() {
        var allowClose = new AtomicBoolean(false);
        var drawer = DrawerWidget.of("Menu", BoxWidget.create().size(200, 200))
                .side(DrawerSide.END)
                .extent(240f)
                .onCloseRequest(allowClose::get);

        try (var h = HeadlessTestPlatform.create(new Size(400, 400), 1f, Color.WHITE)) {
            h.mount(drawer, Themes.light().environment().with(Environment.REDUCED_MOTION, true));
            h.runtime().runEventBatch(drawer::open);
            h.commit();
            assertTrue(drawer.isOpen());

            // END in LTR docks on right edge; swipe right while vetoed keeps drawer open.
            drag(h, 250f, 200f, 390f, 200f, 6);
            assertTrue(drawer.isOpen());

            // Allowing close lets swipe right dismiss cleanly.
            allowClose.set(true);
            drag(h, 240f, 200f, 395f, 200f, 6);
            h.advanceTime(Duration.ofMillis(200));
            assertFalse(drawer.isOpen());
        }

        // END in RTL docks on left edge; swipe left dismisses cleanly.
        var rtlDrawer = DrawerWidget.of("Menu", BoxWidget.create().size(200, 200))
                .side(DrawerSide.END)
                .extent(240f);
        try (var h = HeadlessTestPlatform.create(new Size(400, 400), 1f, Color.WHITE)) {
            h.mount(rtlDrawer, Themes.light().environment()
                    .with(Environment.REDUCED_MOTION, true)
                    .with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            h.runtime().runEventBatch(rtlDrawer::open);
            h.commit();
            assertTrue(rtlDrawer.isOpen());
            drag(h, 180f, 200f, 10f, 200f, 6);
            h.advanceTime(Duration.ofMillis(200));
            assertFalse(rtlDrawer.isOpen());
        }
    }
}
