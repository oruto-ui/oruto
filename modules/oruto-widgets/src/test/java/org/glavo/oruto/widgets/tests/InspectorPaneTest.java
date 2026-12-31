package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.core.semantics.SemanticRole;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Docked and compact inspector geometry, visibility and navigation.
@NotNullByDefault
class InspectorPaneTest {
    /// Reads measured bounds after a committed frame.
    private static Rect bounds(Widget widget) {
        return Objects.requireNonNull(widget.layoutGeometry()).logicalBounds();
    }

    /// A docked inspector only takes space when visible. Resizing preserves visibility.
    @Test void dockAndCollapse() {
        var primary = new AtomicReference<BoxWidget>();
        var inspector = new AtomicReference<BoxWidget>();
        var pane = InspectorPaneWidget.of(() -> primary.updateAndGet(_ -> BoxWidget.create()),
                () -> inspector.updateAndGet(_ -> BoxWidget.create())).inspectorRatio(.25f);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1200, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(pane);
            window.setFocused(true);
            assertTrue(pane.isDocked().get());
            assertFalse(pane.isOpen().get());
            assertEquals(1200, bounds(primary.get()).width());
            assertNull(inspector.get());
            pane.open();
            session.commit();
            assertEquals(300, bounds(inspector.get()).width(), 5);
            assertTrue(bounds(primary.get()).width() < 900);
            assertFalse(host.dispatchBack());
            assertTrue(pane.isOpen().peek());
            pane.toggle();
            session.commit();
            assertEquals(1200, bounds(primary.get()).width());
            assertFalse(inspector.get().isMounted());
            pane.open();
            session.commit();
            window.resize(new Size(600, 800), 1);
            session.commit();
            assertFalse(pane.isDocked().peek());
            assertEquals(600, bounds(primary.get()).width());
            assertTrue(inspector.get().isMounted());
            assertTrue(host.dispatchBack());
            session.commit();
            assertFalse(pane.isOpen().peek());
            assertFalse(host.dispatchBack());
        }
    }

    /// Both logical edges mirror under RTL for fixed and adjustable layouts.
    @Test void logicalEdges() {
        for (var side : List.of(DrawerSide.START, DrawerSide.END)) {
            for (boolean resizable : new boolean[] {true, false}) {
                var panel = BoxWidget.create();
                var pane = InspectorPaneWidget.of(BoxWidget::create, () -> panel).side(side).resizable(resizable)
                        .inspectorMinWidth(200).inspectorMaxWidth(260).inspectorWidth(300).safeArea(true);
                pane.open();
                try (var app = HeadlessTestPlatform.create(new Size(1200, 800), 1, Color.WHITE)) {
                    app.mount(pane, Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
                    app.commit();
                    assertEquals(260, bounds(panel).width(), 1);
                    assertEquals(side == DrawerSide.END ? 0 : 940, bounds(panel).x(), 1);
                }
            }
        }
    }

    /// Keyboard and pointer dismissals update the controlling signal without replacing compact content.
    @Test void dismiss() {
        for (var presentation : InspectorCompactPresentation.values()) {
            var open = Signal.ofBoolean(false);
            var primary = BoxWidget.create();
            var pane = InspectorPaneWidget.controlled(open, open::set, () -> primary,
                    () -> ActionButtonWidget.of("Apply", () -> {}))
                    .title("Properties").compactPresentation(presentation).compactSheetHeight(220);
            try (var app = HeadlessTestPlatform.create(new Size(600, 800), 1, Color.WHITE)) {
                app.mount(pane, Environment.empty());
                app.commit();
                assertSame(open, pane.isOpen());
                pane.open();
                app.commit();
                assertEquals(600, bounds(primary).width());
                // Semantic bounds include the sheet offset and its internal scroll viewport.
                var rect = Objects.requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Apply")).bounds();
                if (presentation == InspectorCompactPresentation.BOTTOM_SHEET) assertTrue(rect.y() >= 580, rect::toString);
                else assertTrue(rect.x() >= 280, rect::toString);
                app.pressKey(PhysicalKey.ESCAPE, 0, null);
                app.commit();
                assertFalse(open.peek());
                open.set(true);
                app.commit();
                app.click(10, 10);
                app.commit();
                assertFalse(open.peek());
                assertTrue(primary.isMounted());
            }
        }
    }

    /// Switching policies docks and resizes a fixed inspector even without window changes.
    @Test void themeChanges() {
        var policy = AdaptivePolicy.DEFAULT;
        var theme = Signal.of(Themes.light().withExtension(AdaptivePolicy.class, policy));
        var panel = new AtomicReference<BoxWidget>();
        var pane = InspectorPaneWidget.of(BoxWidget::create, () -> panel.updateAndGet(_ -> BoxWidget.create())).resizable(false);
        pane.open();
        try (var app = HeadlessTestPlatform.create(new Size(980, 800), 1, Color.WHITE)) {
            app.mount(pane, Theme.dynamic(theme).environment());
            app.commit();
            assertFalse(pane.isDocked().peek());
            theme.set(Themes.light().withExtension(AdaptivePolicy.class, AdaptivePolicy.APPLE_HIG));
            app.commit();
            assertTrue(pane.isDocked().peek());
            assertEquals(300, bounds(panel.get()).width());
            theme.set(Themes.light().withExtension(AdaptivePolicy.class,
                    policy.withInspectorBreakpoint(980).withInspectorWidth(265)));
            app.commit();
            assertEquals(265, bounds(panel.get()).width());
        }
    }

    /// Opting out of system Back does not implicitly dismiss the inspector via a synthetic Escape.
    @Test void leaveBackToHost() {
        var pane = InspectorPaneWidget.of(BoxWidget::create, BoxWidget::create).breakpoint(1300).handleSystemBack(false);
        pane.open();
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1200, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(pane);
            window.setFocused(true);
            assertFalse(pane.isDocked().peek());
            assertFalse(host.dispatchBack());
            assertTrue(pane.isOpen().peek());
        }
    }

    /// The innermost compact presentation unwinds first, then the detail, then any outer drawer.
    @Test void nestedBack() {
        for (boolean outer : new boolean[] {false, true}) {
            var detail = Signal.ofBoolean(true);
            var open = Signal.ofBoolean(true);
            var shell = AdaptiveScaffoldWidget.controlled(List.of(), Signal.of("home"), _ -> {},
                    () -> ListDetailPaneWidget.controlled(detail, () -> detail.set(false), BoxWidget::create,
                            () -> InspectorPaneWidget.controlled(open, open::set, BoxWidget::create, BoxWidget::create)));
            try (var host = new VirtualOutputHost();
                 var window = host.createWindow(new WindowDescriptor("Test", new Size(500, 800), true, true));
                 var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                         new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                session.mount(shell);
                window.setFocused(true);
                if (outer) shell.openDrawer();
                session.commit();
                assertTrue(host.dispatchBack());
                session.commit();
                assertFalse(open.peek());
                assertTrue(detail.peek());
                assertTrue(host.dispatchBack());
                session.commit();
                assertFalse(detail.peek());
                open.set(true);
                assertEquals(outer, host.dispatchBack());
                session.commit();
                assertTrue(open.peek());
                assertFalse(host.dispatchBack());
            }
        }
    }

    /// A focused ordinary dialog still owns Back ahead of the inspector.
    @Test void nestedModal() {
        var dialog = ModalWidget.of(BoxWidget::create);
        var pane = InspectorPaneWidget.of(BoxWidget::create, () -> dialog);
        pane.open();
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(600, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(pane);
            window.setFocused(true);
            dialog.open();
            session.commit();
            assertTrue(host.dispatchBack());
            session.commit();
            assertFalse(dialog.isOpen());
            assertTrue(pane.isOpen().peek());
            assertTrue(host.dispatchBack());
            session.commit();
            assertFalse(pane.isOpen().peek());
        }
    }
}
