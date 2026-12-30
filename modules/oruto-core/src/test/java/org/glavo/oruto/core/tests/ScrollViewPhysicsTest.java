package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/// Gesture ownership and scroll physics against a virtual frame clock.
@NotNullByDefault
final class ScrollViewPhysicsTest {
    /// Publishes a square viewport.
    private static UIRuntime mount(ScrollViewWidget scroll, boolean reduced) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(100, 100), 1, Color.WHITE);
        ui.mount(scroll, Environment.empty().with(Environment.REDUCED_MOTION, reduced));
        ui.commitFrame(0);
        return ui;
    }

    /// Dispatches a single contact and advances the frame.
    private static void touch(UIRuntime ui, PointerAction action, float y, long ms) {
        long time = ms * 1_000_000L;
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.TOUCH, action, 50, y, time,
                ui.surfaceGeneration(), ui.commitVersion()));
        ui.commitFrame(time);
    }

    /// Sends logical vertical wheel motion.
    private static void wheel(UIRuntime ui, float dy) {
        ui.inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, StylusTool.NONE,
                PointerAction.SCROLL, 50, 50, 0, 0, dy, false, 0, 0, 0, 1,
                ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// A child taller than the viewport has three distinct alignments.
    @Test void children() {
        var column = ColumnWidget.create().children(BoxWidget.create().size(100, 150), BoxWidget.create().size(100, 140),
                BoxWidget.create().size(100, 200));
        var scroll = ScrollViewWidget.of(column);
        try (var ui = mount(scroll, true)) {
            scroll.snapAlignY(ScrollSnapAlign.START).scrollTo(0, 165).snapToNearest();
            assertEquals(150, scroll.scrollY());
            scroll.snapAlignY(ScrollSnapAlign.CENTER).scrollTo(0, 165).snapToNearest();
            assertEquals(170, scroll.scrollY());
            scroll.snapAlignY(ScrollSnapAlign.END).scrollTo(0, 165).snapToNearest();
            assertEquals(190, scroll.scrollY());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A fast release and a large wheel tick each advance one stop.
    @Test void grid() {
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(500, 500)).scrollOne(true)
                .snapIntervalY(50).snapAlignY(ScrollSnapAlign.START)
                .snapIntervalX(25).snapAlignX(ScrollSnapAlign.CENTER);
        try (var ui = mount(scroll, true)) {
            scroll.scrollTo(32, 0).snapToNearest();
            assertEquals(25, scroll.scrollX());
            touch(ui, PointerAction.DOWN, 85, 1);
            touch(ui, PointerAction.MOVE, 10, 17);
            touch(ui, PointerAction.UP, 10, 20);
            assertEquals(50, scroll.scrollY());
            wheel(ui, 300);
            assertEquals(100, scroll.scrollY());
            wheel(ui, -1);
            assertEquals(50, scroll.scrollY());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Taps activate a button, while dragging disarms it and coasts to rest.
    @Test void gesture() {
        var clicks = new AtomicInteger();
        var button = Button.of("Tap", clicks::incrementAndGet);
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(100, 500).child(button));
        try (var ui = mount(scroll, false)) {
            touch(ui, PointerAction.DOWN, 80, 1);
            touch(ui, PointerAction.MOVE, 76, 10);
            touch(ui, PointerAction.UP, 76, 20);
            assertEquals(1, clicks.get());
            touch(ui, PointerAction.DOWN, 80, 30);
            touch(ui, PointerAction.MOVE, 40, 50);
            assertEquals(40, scroll.scrollY());
            assertEquals(0, button.pseudoStateMask() & PseudoState.PRESSED.mask());
            assertSame(scroll, ui.inputDispatcher().capturedTarget(1).widget());
            touch(ui, PointerAction.UP, 40, 60);
            assertNull(ui.inputDispatcher().capturedTarget(1));
            assertEquals(1, clicks.get());
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(180_000_000);
            double landing = scroll.physics().projectLanding(scroll.verticalScrollPosition().metrics(), 40, 2000);
            assertTrue(scroll.scrollY() > 40 && scroll.scrollY() < landing);
            ui.commitFrame(600_000_000);
            assertEquals(landing, scroll.scrollY(), 0.01);
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A boundary can contain or forward wheel motion.
    @Test void chaining() {
        var inner = ScrollViewWidget.of(BoxWidget.create().size(100, 200)).scrollTo(0, 100).scrollChaining(false);
        var outer = ScrollViewWidget.of(ColumnWidget.create().children(BoxWidget.create().size(100, 100).child(inner),
                BoxWidget.create().size(100, 200)));
        try (var ui = mount(outer, false)) {
            wheel(ui, 27);
            assertEquals(0, outer.scrollY());
            inner.scrollChaining(true);
            wheel(ui, 27);
            assertEquals(27, outer.scrollY());
        }
    }

    /// Explicit changes, new contacts and disposal stop animation.
    @Test void interruption() {
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(100, 500)).snapIntervalY(50).snapAlignY(ScrollSnapAlign.START);
        try (var ui = mount(scroll, false)) {
            wheel(ui, 1);
            assertEquals(1, ui.activeTickers());
            scroll.scrollTo(0, 10);
            assertEquals(0, ui.activeTickers());
            scroll.snapToNearest();
            touch(ui, PointerAction.DOWN, 50, 1);
            assertEquals(0, ui.activeTickers());
            touch(ui, PointerAction.UP, 50, 2);
            wheel(ui, 1);
            ui.unmount();
            ui.commitFrame(3_000_000);
            assertEquals(0, ui.activeTickers());
        }
    }
}
