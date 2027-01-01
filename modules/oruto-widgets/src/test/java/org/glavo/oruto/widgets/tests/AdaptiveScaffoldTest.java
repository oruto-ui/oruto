package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.core.semantics.SemanticRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.*;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.theme.AdaptiveNavigationMode.*;
import static org.junit.jupiter.api.Assertions.*;

/// Adaptive navigation across a real host session and synthetic pointer input.
@NotNullByDefault
class AdaptiveScaffoldTest {
    /// Two enabled destinations and a disabled one.
    private static final @Unmodifiable List<AdaptiveDestination> ITEMS = List.of(
            AdaptiveDestination.of("home", "Home", StandardIcon.INFO),
            AdaptiveDestination.of("search", "Search", StandardIcon.SEARCH),
            new AdaptiveDestination("later", "Later", null, "5", false));

    /// Finds one mounted widget of the requested kind.
    private static <T extends Widget> @Nullable T find(Widget root, Class<T> type) {
        if (type.isInstance(root))
            return type.cast(root);
        for (var child : root.children()) {
            @Nullable var found = find(child, type);
            if (found != null) return found;
        }
        return null;
    }

    /// Only one body is built on a desktop first frame. Navigation never remounts within a mode.
    @Test void widths() {
        var selected = Signal.of("home");
        var bodies = new ArrayList<BoxWidget>();
        var shell = AdaptiveScaffoldWidget.controlled(ITEMS, selected, selected::set, () -> {
            var body = BoxWidget.create();
            bodies.add(body);
            return body;
        });
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1280, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(shell);
            assertEquals(SIDEBAR, shell.activeMode().peek());
            assertEquals(1, bodies.size());
            for (int width : new int[] {1600, 840, 700, 500}) {
                window.resize(new Size(width, 800), 1);
                session.commit();
                assertEquals(width >= 840 ? SIDEBAR : width >= 600 ? RAIL : DRAWER, shell.activeMode().peek());
            }
            assertEquals(1, bodies.size(), "MovableContent must preserve the single body instance across breakpoints");
            shell.openDrawer();
            session.commit();
            var drawer = Objects.requireNonNull(find(shell, DrawerWidget.class));
            assertTrue(drawer.isOpen());
            window.resize(new Size(700, 800), 1);
            session.commit();
            assertFalse(drawer.isMounted());
            assertFalse(drawer.isOpen());
        }
    }

    /// Class policies, safe padding and modal selection follow the active branch.
    @Test void drawer() {
        var selected = Signal.of("home");
        var body = BoxWidget.create();
        var shell = AdaptiveScaffoldWidget.controlled(ITEMS, selected, selected::set, () -> body)
                .title("Navigation").modeResolver(size -> size.isBelow(WindowSizeClass.LARGE) ? DRAWER : SIDEBAR);
        try (var app = HeadlessTestPlatform.create(new Size(1000, 720), 1, Color.WHITE)) {
            app.mount(shell, Environment.empty().with(Environment.SAFE_INSETS, new Rect(10, 20, 30, 40)));
            app.commit();
            assertEquals(DRAWER, shell.activeMode().peek());
            var area = Objects.requireNonNull(body.layoutGeometry()).logicalBounds();
            assertEquals(10, area.x());
            assertEquals(960, area.width());
            assertEquals(680, area.y() + area.height());
            assertEquals(Rect.EMPTY, body.environment().get(Environment.SAFE_INSETS));
            shell.openDrawer();
            app.commit();
            var drawer = Objects.requireNonNull(find(shell, DrawerWidget.class));
            app.click(Objects.requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Search")));
            app.commit();
            assertEquals("search", selected.peek());
            assertFalse(drawer.isOpen());
        }
    }

    /// A compact detail handles Back before the enclosing navigation drawer.
    @Test void drawerBackOrder() {
        var detail = Signal.ofBoolean(true);
        var shell = AdaptiveScaffoldWidget.controlled(ITEMS, Signal.of("home"), _ -> {},
                () -> ListDetailPaneWidget.controlled(detail, () -> detail.set(false), BoxWidget::create, BoxWidget::create));
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(500, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(shell);
            window.setFocused(true);
            shell.openDrawer();
            session.commit();
            var drawer = Objects.requireNonNull(find(shell, DrawerWidget.class));
            assertTrue(host.dispatchBack());
            session.commit();
            assertFalse(detail.peek());
            assertTrue(drawer.isOpen());
            assertTrue(host.dispatchBack());
            session.commit();
            assertFalse(drawer.isOpen());
            assertFalse(host.dispatchBack());
        }
    }
}
