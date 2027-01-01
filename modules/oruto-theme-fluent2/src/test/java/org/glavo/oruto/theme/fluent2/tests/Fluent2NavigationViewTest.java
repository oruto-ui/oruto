package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavigationEntry;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavigationView;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavigationViewController;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavigationViewWidget;
import org.glavo.oruto.theme.fluent2.component.Fluent2PaneDisplayMode;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.tests.Fluent2TestFonts;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@link Fluent2NavigationViewWidget} responsive breakpoints, hierarchy, top overflow,
/// Back stack, minimal overlay drawer focus restoration, and compact search expansion.
@NotNullByDefault
final class Fluent2NavigationViewTest {
    private static List<Fluent2NavigationEntry<String>> sampleItems() {
        return List.of(
                Fluent2NavigationEntry.item("home", "Home", StandardIcon.INFO),
                Fluent2NavigationEntry.<String>header("Library"),
                Fluent2NavigationEntry.item("docs", "Documents", StandardIcon.SEARCH)
                        .children(
                                Fluent2NavigationEntry.item("docs-recent", "Recent"),
                                Fluent2NavigationEntry.item("docs-starred", "Starred")),
                Fluent2NavigationEntry.separator(),
                Fluent2NavigationEntry.item("account", "Account", StandardIcon.EYE)
        );
    }

    private static void settle(WindowHostSession session) {
        session.commit();
        session.commit();
    }

    @Test
    void autoModeTransitionsCleanlyWithoutOscillation() {
        var selected = Signal.of("home");
        var nav = Fluent2NavigationViewWidget.controlled(selected, selected::set)
                .menuItems(sampleItems())
                .showSettingsItem(true, "settings")
                .paneDisplayMode(Fluent2PaneDisplayMode.AUTO)
                .content(Box.create());

        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Nav", new Size(1200, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(),
                     (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(nav);
            settle(session);
            assertEquals(Fluent2PaneDisplayMode.LEFT, nav.resolvedMode());

            int[] widths = {1100, 1008, 1007, 800, 641, 640, 500, 640, 641, 800, 1007, 1008, 1100};
            for (int w : widths) {
                window.resize(new Size(w, 800), 1f);
                settle(session);
                var expected = w >= 1008 ? Fluent2PaneDisplayMode.LEFT
                        : w > 640 ? Fluent2PaneDisplayMode.LEFT_COMPACT
                        : Fluent2PaneDisplayMode.LEFT_MINIMAL;
                assertEquals(expected, nav.resolvedMode(), "Width " + w + " resolved unexpectedly");
                // Extra commits at the same threshold width must never oscillate between modes.
                session.commit();
                assertEquals(expected, nav.resolvedMode(), "Width " + w + " oscillated on second commit");
                session.commit();
                assertEquals(expected, nav.resolvedMode(), "Width " + w + " oscillated on third commit");
            }
        }
    }

    @Test
    void hierarchicalGroupExpandsCollapsesViaClickAndArrowsAndSelectsChild() {
        var selected = Signal.of("home");
        var controller = new Fluent2NavigationViewController();
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(1120, 720), 1f, Color.WHITE)) {
            var nav = Fluent2NavigationViewWidget.controlled(selected, selected::set)
                    .menuItems(sampleItems())
                    .paneDisplayMode(Fluent2PaneDisplayMode.LEFT)
                    .paneTitle("Workspace")
                    .controller(controller)
                    .content(Box.create());
            h.mount(nav, env);
            h.commit();

            var docsNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Documents"));
            assertFalse(docsNode.hasFlag(SemanticFlag.EXPANDED));
            assertNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Recent"));

            // Click expands group and exposes SemanticFlag.EXPANDED + nested child entries.
            h.click(docsNode);
            h.commit();
            assertTrue(nav.isGroupExpanded("docs"),
                    "Click must expand docs group (bounds=" + docsNode.bounds()
                            + ", controller=" + controller.isGroupExpanded("docs") + ")");
            assertTrue(controller.isGroupExpanded("docs"), "Controller must observe expanded docs group");
            docsNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Documents"));
            assertTrue(docsNode.hasFlag(SemanticFlag.EXPANDED), "Expanded docs group must expose EXPANDED flag");

            var recentNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Recent"));
            h.advanceTime(Duration.ofMillis(500));
            h.commit();
            recentNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Recent"));
            h.click(recentNode);
            h.commit();
            assertEquals("docs-recent", selected.peek());

            // Keyboard Left collapses, Right expands again.
            h.click(docsNode);
            h.commit();
            assertFalse(controller.isGroupExpanded("docs"));
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            h.commit();
            assertTrue(controller.isGroupExpanded("docs"));
            docsNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.LIST_ITEM, "Documents"));
            assertTrue(docsNode.hasFlag(SemanticFlag.EXPANDED));
            h.pressKey(PhysicalKey.LEFT, 0, null);
            h.commit();
            assertFalse(controller.isGroupExpanded("docs"));
        }
    }

    @Test
    void topModeOverflowsExcessItemsIntoFlyout() {
        var selected = Signal.of("i1");
        var items = List.<Fluent2NavigationEntry<String>>of(
                Fluent2NavigationEntry.item("i1", "Dashboard"),
                Fluent2NavigationEntry.item("i2", "Analytics"),
                Fluent2NavigationEntry.item("i3", "Customers"),
                Fluent2NavigationEntry.item("i4", "Billing"),
                Fluent2NavigationEntry.item("i5", "Integrations"),
                Fluent2NavigationEntry.item("i6", "Security")
        );
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(360, 400), 1f, Color.WHITE)) {
            var nav = Fluent2NavigationViewWidget.controlled(selected, selected::set)
                    .menuItems(items)
                    .paneDisplayMode(Fluent2PaneDisplayMode.TOP)
                    .content(Box.create());
            h.mount(nav, env);
            h.commit();

            var moreBtn = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "More navigation items"));
            h.click(moreBtn);
            h.commit();

            var securityBtn = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Security"));
            h.click(securityBtn);
            h.commit();
            assertEquals("i6", selected.peek());
        }
    }

    @Test
    void backButtonAndMinimalDrawerDismissalRestoreFocus() {
        var backClicks = new AtomicInteger(0);
        var backEnabled = Signal.ofBoolean(true);
        var selected = Signal.of("home");
        var stageBtn = ActionButtonWidget.of("Stage Action", () -> {});
        var nav = Fluent2NavigationViewWidget.controlled(selected, selected::set)
                .menuItems(sampleItems())
                .paneDisplayMode(Fluent2PaneDisplayMode.LEFT_MINIMAL)
                .backButtonVisible(true)
                .backEnabled(backEnabled)
                .onBackRequested(backClicks::incrementAndGet)
                .content(stageBtn);

        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Minimal", new Size(500, 700), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(),
                     (surface, scene, pose, damage, id) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(nav);
            window.setFocused(true);
            settle(session);

            // Focus the stage button before opening the minimal overlay drawer.
            var fm = session.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(stageBtn), FocusOrigin.KEYBOARD));
            session.commit();
            assertSame(stageBtn, Objects.requireNonNull(fm.currentFocus()).widget());

            // Open minimal overlay drawer and verify system Back closes it first and restores focus.
            nav.openPane();
            settle(session);
            assertTrue(nav.isPaneOpen());

            // System Back closes the minimal drawer first and restores focus.
            assertTrue(host.dispatchBack());
            settle(session);
            assertFalse(nav.isPaneOpen());
            assertSame(stageBtn, Objects.requireNonNull(fm.currentFocus()).widget());
            assertFalse(host.dispatchBack());
        }
        assertEquals(0, backClicks.get());

        // Also test Back button click, Escape, and backdrop dismissal via HeadlessTestPlatform.
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(500, 700), 1f, Color.WHITE)) {
            var btn = ActionButtonWidget.of("Body Button", () -> {});
            var minNav = Fluent2NavigationViewWidget.controlled(Signal.of("home"), _ -> {})
                    .menuItems(sampleItems())
                    .paneDisplayMode(Fluent2PaneDisplayMode.LEFT_MINIMAL)
                    .backButtonVisible(true)
                    .backEnabled(Signal.ofBoolean(true))
                    .onBackRequested(backClicks::incrementAndGet)
                    .content(btn);
            h.mount(minNav, env);
            h.commit();

            var backBtnNode = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Back"));
            h.click(backBtnNode);
            h.commit();
            assertEquals(1, backClicks.get());

            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(btn), FocusOrigin.KEYBOARD));
            h.commit();
            minNav.openPane();
            h.commit();
            assertTrue(minNav.isPaneOpen());

            // Escape closes drawer and restores focus to body button.
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertFalse(minNav.isPaneOpen());
            assertSame(btn, Objects.requireNonNull(h.runtime().focusManager().currentFocus()).widget());

            // Backdrop click outside open drawer (x=460 > openPaneLength=280) closes drawer.
            minNav.openPane();
            h.commit();
            assertTrue(minNav.isPaneOpen());
            h.click(460f, 350f);
            h.commit();
            assertFalse(minNav.isPaneOpen());
        }
    }

    @Test
    void compactSearchIconExpandsPaneAndFocusesSearchInput() {
        var lastQuery = new AtomicReference<>("");
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(800, 600), 1f, Color.WHITE)) {
            var nav = Fluent2NavigationViewWidget.of("home")
                    .menuItems(sampleItems())
                    .paneDisplayMode(Fluent2PaneDisplayMode.LEFT_COMPACT)
                    .onSearchQueryChanged(lastQuery::set)
                    .content(Box.create());
            h.mount(nav, env);
            h.commit();
            assertFalse(nav.isPaneOpen());

            var searchBtn = Objects.requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Search"));
            h.click(searchBtn);
            h.commit();
            h.commit();
            assertTrue(nav.isPaneOpen(), "Clicking compact search button must open overlay pane");
            var focused = h.runtime().focusManager().currentFocus();
            assertNotNull(focused, "Search input must receive focus after expansion");
            assertInstanceOf(TextInput.class, focused.widget());
        }
    }

    @Test
    void declarativeNavigationViewMaterializesFreshInstances() {
        var spec = Fluent2NavigationView.of("home")
                .menuItems(sampleItems())
                .content(Box.create());
        assertNotSame(spec.materialize(), spec.materialize());
    }

    @Test
    void autoBreakpointsPreserveLiveContentState() {
        var text = Signal.of("Initial");
        var input = TextInput.controlled(text, text::set);
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(1200, 700), 1f, Color.WHITE)) {
            var nav = Fluent2NavigationViewWidget.of("home")
                    .menuItems(sampleItems())
                    .paneDisplayMode(Fluent2PaneDisplayMode.AUTO)
                    .content(input);
            h.mount(nav, env);
            h.commit();
            var mountId = input.mountId();
            text.set("Preserved across resize");
            h.commit();

            h.runtime().configureViewport(new Size(700, 700), 1f, Color.WHITE);
            h.commit();
            h.commit();
            assertEquals(mountId, input.mountId());
            assertEquals("Preserved across resize", input.text());

            h.runtime().configureViewport(new Size(420, 700), 1f, Color.WHITE);
            h.commit();
            h.commit();
            assertEquals(mountId, input.mountId());
            assertEquals("Preserved across resize", input.text());
        }
    }
}
