package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.spi.host.NavigationHistoryCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.NavigationPath;
import org.glavo.oruto.widgets.NavigationStackWidget;
import org.glavo.oruto.widgets.RouteCodec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link NavigationPath}, {@link RouteCodec}, {@link NavigationStackWidget}, Back handling, and history sync.
@NotNullByDefault
final class NavigationPathAndStackTest {
    /// Sample Java 25 sealed route hierarchy.
    private sealed interface AppRoute permits Item, Edit {}
    /// Item detail route.
    private record Item(int id) implements AppRoute {}
    /// Item edit route.
    private record Edit(int id) implements AppRoute {}

    /// Codec encoding Item and Edit routes as URL path segments.
    private static final RouteCodec<AppRoute> CODEC = RouteCodec.pathSegments(
            route -> switch (route) {
                case Item(var id) -> "item-" + id;
                case Edit(var id) -> "edit-" + id;
            },
            seg -> {
                if (seg.startsWith("item-")) return new Item(Integer.parseInt(seg.substring(5)));
                if (seg.startsWith("edit-")) return new Edit(Integer.parseInt(seg.substring(5)));
                return null;
            }
    );

    /// In-memory mock history capability recording pushes, replaces, and popstate events.
    @NotNullByDefault
    private static final class MockHistory implements NavigationHistoryCapability {
        String location;
        final List<String> pushes = new ArrayList<>();
        final List<String> replaces = new ArrayList<>();
        @Nullable Consumer<String> listener;

        MockHistory(String initial) { location = initial; }

        @Override public String currentLocation() { return location; }
        @Override public void pushLocation(String loc) {
            location = NavigationHistoryCapability.sanitizeRelativeLocation(loc);
            pushes.add(location);
        }
        @Override public void replaceLocation(String loc) {
            location = NavigationHistoryCapability.sanitizeRelativeLocation(loc);
            replaces.add(location);
        }
        @Override public void setLocationListener(@Nullable Consumer<String> l) { listener = l; }

        void popTo(String loc) {
            location = loc;
            if (listener != null) listener.accept(loc);
        }
    }

    /// Exercises NavigationPath mutations and reactive readers.
    @Test void pathOperations() {
        var path = NavigationPath.<AppRoute>empty();
        assertTrue(path.isEmpty());
        assertFalse(path.canPop());
        assertEquals(0, path.depth());
        assertNull(path.top());

        path.push(new Item(1));
        path.push(new Item(2));
        path.push(new Edit(2));
        assertEquals(3, path.depth());
        assertTrue(path.canPop());
        assertEquals(new Edit(2), path.top());
        assertEquals(NavigationPath.NavigationDirection.PUSH, path.lastDirection());

        assertTrue(path.pop());
        assertEquals(NavigationPath.NavigationDirection.POP, path.lastDirection());
        assertEquals(2, path.depth());

        path.replaceTop(new Edit(9));
        assertEquals(NavigationPath.NavigationDirection.REPLACE, path.lastDirection());
        assertEquals(new Edit(9), path.top());

        assertEquals(2, path.popToRoot());
        assertTrue(path.isEmpty());
    }

    /// Preserves state when enabled and unmounts pages when disabled.
    @Test void preserveVsEvictBackStackState() {
        var path = NavigationPath.<AppRoute>empty();
        var rootBuilds = new AtomicInteger();
        var itemBuilds = new AtomicInteger();
        var stack = NavigationStackWidget.of(path,
                        () -> { rootBuilds.incrementAndGet(); return BoxWidget.create().fixedSize(100, 40); },
                        route -> { itemBuilds.incrementAndGet(); return BoxWidget.create().fixedSize(100, 40); })
                .preserveBackStackState(true);

        var ui = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE);
        ui.runtime().mount(stack);
        ui.runtime().commitFrame(1L);
        ui.runtime().commitFrame(2L);
        var rootWidget = stack.activePage();
        assertNotNull(rootWidget);
        assertEquals(1, rootBuilds.get());

        path.push(new Item(42));
        ui.runtime().commitFrame(3L);
        ui.runtime().commitFrame(4L);
        var itemWidget = stack.activePage();
        assertNotSame(rootWidget, itemWidget);
        assertTrue(rootWidget.isMounted(), "Root page must remain mounted when preserveBackStackState=true");

        path.pop();
        ui.runtime().commitFrame(5L);
        ui.runtime().commitFrame(6L);
        assertSame(rootWidget, stack.activePage());
        assertFalse(itemWidget.isMounted(), "Popped page must unmount");
        assertEquals(1, rootBuilds.get());

        // Non-preserving stack unmounts previous pages on push.
        var path2 = NavigationPath.<AppRoute>empty();
        var evictedBuilds = new AtomicInteger();
        var evicting = NavigationStackWidget.of(path2,
                        () -> { evictedBuilds.incrementAndGet(); return BoxWidget.create().fixedSize(80, 40); },
                        r -> BoxWidget.create().fixedSize(80, 40))
                .preserveBackStackState(false);
        var ui2 = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE);
        ui2.runtime().mount(evicting);
        ui2.runtime().commitFrame(1L);
        ui2.runtime().commitFrame(2L);
        var firstRoot = evicting.activePage();
        path2.push(new Item(7));
        ui2.runtime().commitFrame(3L);
        ui2.runtime().commitFrame(4L);
        assertFalse(firstRoot.isMounted());
        path2.pop();
        ui2.runtime().commitFrame(5L);
        ui2.runtime().commitFrame(6L);
        assertEquals(2, evictedBuilds.get());
    }

    /// Deep-link initial load, push/replace echo avoidance, RTL polarity, and sanitization.
    @Test void historySyncRTLAndSystemBack() {
        var history = new MockHistory("/item-42");
        var path = NavigationPath.<AppRoute>empty();
        var stack = NavigationStackWidget.of(path, () -> BoxWidget.create(), r -> BoxWidget.create())
                .historyCodec(CODEC);

        var env = Environment.empty()
                .with(Environment.NAVIGATION_HISTORY, history)
                .with(Environment.TEXT_DIRECTION, TextDirection.RTL);

        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Nav", new Size(320, 240), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            window.setFocused(true);
            session.mount(stack, env);
            session.commit();
            // Check deep-link initial load (seeded during post-commit of mount).
            session.commit();
            assertEquals(List.of(new Item(42)), path.entries());
            assertTrue(history.pushes.isEmpty());

            path.push(new Edit(42));
            session.commit();
            session.commit();
            assertEquals(List.of("/item-42/edit-42"), history.pushes);
            assertEquals(-1, stack.lastSlideSign(), "RTL push must slide opposite to LTR");

            // Popstate updates path without calling pushLocation.
            history.popTo("/item-42");
            session.commit();
            assertEquals(List.of(new Item(42)), path.entries());
            assertEquals(1, history.pushes.size());

            // System Back pops the remaining entry and returns false when empty.
            assertTrue(host.dispatchBack());
            assertTrue(path.isEmpty());
            assertFalse(host.dispatchBack());
        }

        // Cross-origin and unsafe URL injections are rejected.
        assertThrows(IllegalArgumentException.class,
                () -> NavigationHistoryCapability.sanitizeRelativeLocation("https://evil.example/x"));
        assertThrows(IllegalArgumentException.class,
                () -> NavigationHistoryCapability.sanitizeRelativeLocation("//evil.example"));
        assertThrows(IllegalArgumentException.class,
                () -> NavigationHistoryCapability.sanitizeRelativeLocation("javascript:alert(1)"));
        assertEquals("/ok?a=1#b", NavigationHistoryCapability.sanitizeRelativeLocation("/ok?a=1#b"));
    }

    /// SAVEABLE stacks keep only the top page mounted, restore below-top pages, clear popped pages,
    /// and isolate duplicate route values on the same stack.
    @Test void saveablePolicyKeepsOnlyTopMountedRestoresBelowAndClearsPopped() {
        var path = NavigationPath.<AppRoute>empty();
        var activeDraft = new AtomicReference<@Nullable Signal<String>>();
        var activeScroll = new AtomicReference<@Nullable ScrollViewWidget>();
        var allWidgets = new ArrayList<Component>();

        var stack = NavigationStackWidget.of(
                path,
                () -> makePage("root", activeDraft, activeScroll, allWidgets),
                route -> makePage(route.toString(), activeDraft, activeScroll, allWidgets))
                .retentionPolicy(BranchRetentionPolicy.SAVEABLE);

        try (var ui = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            ui.mount(stack);
            ui.commit();
            ui.commit();
            var rootPage = allWidgets.getLast();
            activeDraft.get().set("root-draft");
            activeScroll.get().scrollTo(0.0, 90.0);

            // Push Item(1) #1.
            path.push(new Item(1));
            ui.commit();
            ui.commit();
            assertFalse(rootPage.isMounted());
            assertEquals(1, stack.savedStateCount());
            var item1First = allWidgets.getLast();
            assertTrue(item1First.isMounted());
            activeDraft.get().set("item1-first");
            activeScroll.get().scrollTo(0.0, 150.0);

            // Push an identical Item(1) #2 onto the stack: must have independent saveable state.
            path.push(new Item(1));
            ui.commit();
            ui.commit();
            assertFalse(item1First.isMounted());
            assertEquals(2, stack.savedStateCount());
            assertEquals("Item[id=1]", activeDraft.get().peek(), "Duplicate route must not share state");
            activeDraft.get().set("item1-second");

            // Pop Item(1) #2: clears #2 and restores #1.
            path.pop();
            ui.commit();
            ui.commit();
            assertEquals(1, stack.savedStateCount());
            assertEquals("item1-first", activeDraft.get().peek());
            assertEquals(150.0, activeScroll.get().scrollY(), 0.5);

            // Pop Item(1) #1: clears #1 and restores root.
            path.pop();
            ui.commit();
            ui.commit();
            assertEquals(0, stack.savedStateCount());
            assertEquals("root-draft", activeDraft.get().peek());
            assertEquals(90.0, activeScroll.get().scrollY(), 0.5);
        }
    }

    /// Creates a saveable navigation page recording mounted component instances, draft, and scroll view.
    private static Component makePage(String initial,
                                      AtomicReference<@Nullable Signal<String>> activeDraft,
                                      AtomicReference<@Nullable ScrollViewWidget> activeScroll,
                                      List<Component> allWidgets) {
        var page = new Component() {
            @Override
            protected WidgetSource build(BuildContext cx) {
                activeDraft.set(cx.saveableString("draft", initial));
                var sv = ScrollViewWidget.of(BoxWidget.create().fixedSize(320f, 1000f)).saveableKey("scroll");
                activeScroll.set(sv);
                return sv;
            }
        };
        allWidgets.add(page);
        return page;
    }
}
