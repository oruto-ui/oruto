package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.text.WritingMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.text.TextDirection;
import java.util.stream.IntStream;

/// Exercises captured viewport gestures over child targets.
@NotNullByDefault
final class ScrollBarInteractionTest {
    /// Starts a square viewport.
    private static UIRuntime mount(Widget widget, Environment env) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(100, 100), 1, Color.TRANSPARENT);
        ui.mount(widget, env);
        ui.commitFrame(0);
        return ui;
    }

    /// Dispatches a physical mouse sample and publishes the new position.
    private static void pointer(UIRuntime ui, PointerAction action, float x, float y) {
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action, x, y, 1,
                ui.surfaceGeneration(), ui.commitVersion()));
        ui.commitFrame(ui.commitVersion());
    }

    /// Tests inverted edge placement, capture and track clicks.
    @Test void verticalThumb() {
        for (var direction : new TextDirection[]{TextDirection.LTR, TextDirection.RTL}) {
            var scroll = ScrollViewWidget.of(BoxWidget.create().size(100, 500));
            float x = direction == TextDirection.LTR ? 96 : 4;
            try (var ui = mount(scroll, Environment.empty().with(Environment.TEXT_DIRECTION, direction))) {
                pointer(ui, PointerAction.DOWN, x, 8);
                pointer(ui, PointerAction.MOVE, 50, 44);
                pointer(ui, PointerAction.UP, 50, 44);
                assertEquals(200, scroll.scrollY(), .01);
                pointer(ui, PointerAction.DOWN, x, 96);
                pointer(ui, PointerAction.UP, x, 96);
                assertEquals(400, scroll.scrollY());
            }
        }
    }

    /// Suppressed chrome passes the entire edge to content.
    @Test void hidden() {
        var child = BoxWidget.create().size(100, 500);
        var presses = Signal.ofInt(0);
        child.onPointer(EventPhase.AT_TARGET, cx -> presses.inc());
        var scroll = ScrollViewWidget.of(child).scrollBarPolicy(ScrollBarPolicy.NEVER);
        try (var ui = mount(scroll, Environment.empty())) {
            pointer(ui, PointerAction.DOWN, 96, 80);
            assertTrue(presses.peek() > 0);
            assertEquals(0, scroll.scrollY());
        }
    }

    /// The first vertical column starts at the right end of the track.
    @Test void rightAnchor() {
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(500, 100)).fitHeight(true);
        try (var ui = mount(scroll, Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL))) {
            assertEquals(400, scroll.scrollX());
            pointer(ui, PointerAction.DOWN, 90, 96);
            pointer(ui, PointerAction.MOVE, 54, 80);
            assertEquals(200, scroll.scrollX(), .01);
        }
    }

    /// Thumb position reflects total estimated extent, not only realized rows.
    @Test void virtualRows() {
        var list = new VirtualListWidget<>(Signal.of(IntStream.range(0, 100).boxed().toList()), i -> i,
                (item, index) -> BoxWidget.create().size(100, 20), 20);
        try (var ui = mount(list, Environment.empty())) {
            pointer(ui, PointerAction.DOWN, 96, 12);
            pointer(ui, PointerAction.MOVE, 96, 84);
            pointer(ui, PointerAction.UP, 96, 84);
            assertEquals(1900, list.scrollOffset(), .01);
        }
    }
}
