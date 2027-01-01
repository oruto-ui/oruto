package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link TabsWidget} anti-misclick close-button width locking and sliding pill indicator motion.
@NotNullByDefault
final class TabsCloseLockAndIndicatorTest {
    /// Pointer close engages width lock; pointer exit releases it cleanly with zero idle wakeups.
    @Test void pointerCloseLocksWidthUntilExit() {
        var list = Signal.of(List.of(
                TabItem.closable("a", "One", () -> BoxWidget.create()),
                TabItem.closable("b", "Two", () -> BoxWidget.create()),
                TabItem.closable("c", "Three", () -> BoxWidget.create()),
                TabItem.closable("d", "Four", () -> BoxWidget.create())));
        var selected = Signal.of("a");
        var tabs = TabsWidget.dynamic(list, selected, selected::set)
                .onClose(key -> {
                    var next = new ArrayList<>(list.peek());
                    next.removeIf(item -> item.key().equals(key));
                    list.set(List.copyOf(next));
                });

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 120f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(
                    Environment.empty().with(Environment.REDUCED_MOTION, true),
                    tabs));
            ui.commitFrame(0L);

            var bar = tabs.bar();
            assertFalse(bar.isCloseWidthLocked());
            var entry = ui.lastHitTestSnapshot().entry(bar, bar.closePart(0));
            assertNotNull(entry);

            // Click close button of tab 0 via pointer.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    entry.worldBounds().centerX(), entry.worldBounds().centerY(),
                    1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.commitFrame(16_000_000L);
            assertTrue(bar.isCloseWidthLocked(), "Pointer close must lock tab widths");
            assertEquals(3, list.peek().size());

            // Exiting the tab bar releases the lock immediately under REDUCED_MOTION.
            bar.onHoverWithin(false);
            ui.commitFrame(32_000_000L);
            assertFalse(bar.isCloseWidthLocked());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Selection switch snaps indicator cleanly under REDUCED_MOTION and animates otherwise.
    @Test void slidingIndicatorFollowsSelection() {
        var selected = Signal.of("a");
        var tabs = TabsWidget.controlled(List.of(
                TabItem.of("a", "First", () -> BoxWidget.create()),
                TabItem.of("b", "Second", () -> BoxWidget.create())), selected, selected::set);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 100f), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(
                    Environment.empty().with(Environment.REDUCED_MOTION, true),
                    tabs));
            ui.commitFrame(0L);
            float initialStart = tabs.bar().indicatorStart();
            selected.set("b");
            ui.commitFrame(16_000_000L);
            assertTrue(tabs.bar().indicatorStart() > initialStart);
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Disabling an enclosing ancestor suppresses edit-mode support on TabsWidget.
    @Test void ancestorDisabledSuppressesEditMode() {
        var selected = Signal.of("a");
        var tabs = TabsWidget.controlled(List.of(
                TabItem.of("a", "First", () -> BoxWidget.create()),
                TabItem.of("b", "Second", () -> BoxWidget.create())), selected, selected::set);
        var wrapper = BoxWidget.create().child(tabs);
        wrapper.disabled(true);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 100f), 1f, Color.WHITE);
            ui.mount(wrapper);
            ui.commitFrame(0L);
            assertFalse(tabs.supportsEditMode(null));
        }
    }
}
