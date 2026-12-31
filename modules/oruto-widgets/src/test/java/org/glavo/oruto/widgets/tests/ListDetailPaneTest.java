package org.glavo.oruto.widgets.tests;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.ListDetailPaneWidget;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Selection and system navigation across layout transitions.
@NotNullByDefault
class ListDetailPaneTest {
    /// Preserves the selected item and switches only the wide detail slot.
    @Test void selection() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1000, 600), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            Signal<@Nullable String> selected = Signal.of(null);
            var list = new AtomicReference<BoxWidget>();
            var detail = new AtomicReference<BoxWidget>();
            var empty = new AtomicReference<BoxWidget>();
            var pane = ListDetailPaneWidget.ofSelection(selected, selected::set,
                    () -> list.updateAndGet(_ -> BoxWidget.create()),
                    item -> detail.updateAndGet(_ -> BoxWidget.create().width(item.length())),
                    () -> empty.updateAndGet(_ -> BoxWidget.create()));
            session.mount(pane);
            window.setFocused(true);
            assertTrue(pane.isDualPane().peek());
            assertTrue(empty.get().isMounted());
            var first = list.get();
            selected.set("one");
            session.commit();
            assertTrue(first.isMounted());
            assertFalse(empty.get().isMounted());
            var previous = detail.get();
            selected.set("two");
            session.commit();
            assertFalse(previous.isMounted());
            assertTrue(detail.get().isMounted());
            assertFalse(host.dispatchBack());
            window.resize(new Size(500, 600), 1);
            session.commit();
            assertFalse(pane.isDualPane().peek());
            assertFalse(list.get().isMounted());
            assertTrue(detail.get().isMounted());
            window.resize(new Size(1000, 600), 1);
            session.commit();
            assertEquals("two", selected.peek());
            assertTrue(list.get().isMounted());
            assertTrue(detail.get().isMounted());
            window.resize(new Size(500, 600), 1);
            session.commit();
            assertTrue(host.dispatchBack());
            session.commit();
            assertNull(selected.peek());
            assertTrue(list.get().isMounted());
            assertFalse(detail.get().isMounted());
            assertFalse(host.dispatchBack());
        }
    }

    /// Fixed leading pane follows RTL and a disabled Back registration leaves navigation to the host.
    @Test void controlled() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1000, 600), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var list = BoxWidget.create();
            var visible = Signal.ofBoolean(true);
            var pane = ListDetailPaneWidget.controlled(visible, () -> visible.set(false), () -> list, BoxWidget::create)
                    .safeArea(true).breakpoint(900).listWidth(250).resizable(false).handleSystemBack(false);
            session.mount(pane, Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            window.setFocused(true);
            var bounds = Objects.requireNonNull(list.layoutGeometry()).logicalBounds();
            assertEquals(250, bounds.width());
            assertEquals(750, bounds.x());
            window.resize(new Size(880, 600), 1);
            session.commit();
            assertFalse(pane.isDualPane().get());
            assertFalse(host.dispatchBack());
            assertTrue(visible.peek());
        }
    }
}
