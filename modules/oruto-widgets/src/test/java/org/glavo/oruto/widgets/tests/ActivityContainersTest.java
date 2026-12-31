package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.DisclosureWidget;
import org.glavo.oruto.widgets.NavigationPath;
import org.glavo.oruto.widgets.NavigationStackWidget;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@code Activity}-backed keep-alive hibernation across NavigationStack, Tabs, Disclosure, and Switch.
@NotNullByDefault
final class ActivityContainersTest {
    /// Returns a light-theme test environment with animations enabled and test fonts installed.
    private static Environment testEnv() {
        return Themes.light().environment()
                .with(Environment.ANIMATIONS_ENABLED, true)
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Creates a mounted widget holding an always-active UI {@link FrameTicker} on its mount scope.
    private static ContainerWidget activeTickerWidget() {
        return new ContainerWidget() {
            @Override
            protected void onMount() {
                runtime().addTicker(mountScope(), new FrameTicker() {
                    @Override public boolean isActive() { return true; }
                    @Override public void tick(long nowNanos) {}
                });
            }
        };
    }

    /// Verifies NavigationStack hibernates off-screen tickers and spinners and preserves scroll offset on pop.
    @Test
    void navigationStackHibernatesBackStackAndPreservesScroll() {
        var path = NavigationPath.<String>empty();
        var scrollController = new ScrollController();
        var spinner = Spinner.create().materialize();
        var page1 = FlexWidget.create(FlexDirection.BLOCK).children(
                spinner,
                activeTickerWidget(),
                new ScrollViewWidget(BoxWidget.create().fixedSize(200f, 800f))
                        .verticalController(scrollController)
                        .fixedSize(200f, 150f));
        var stack = NavigationStackWidget.of(path, () -> page1, route -> BoxWidget.create().fixedSize(200f, 100f))
                .preserveBackStackState(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 240f), 1f, Color.WHITE);
            ui.mount(stack, testEnv());
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);
            assertSame(page1, stack.activePage());
            assertTrue(spinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers(), "Visible page 1 ticker must be active");

            scrollController.jumpTo(140d);
            ui.commitFrame(3_000_000L);

            path.push("page2");
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L);
            assertNotSame(page1, stack.activePage());
            assertFalse(spinner.isSubtreeActive());
            assertEquals(0, ui.activeTickers(), "Background page 1 ticker must hibernate on push");

            path.pop();
            ui.commitFrame(32_000_000L);
            ui.commitFrame(33_000_000L);
            assertSame(page1, stack.activePage());
            assertTrue(spinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers(), "Page 1 ticker must resume on pop");
            assertEquals(140d, scrollController.offset(), 0.5d);
        }
    }

    /// Verifies Tabs.keepAlive(true) hibernates inactive tab tickers and preserves text drafts.
    @Test
    void tabsKeepAliveHibernatesInactiveTabsAndPreservesDraft() {
        var selected = Signal.of("a");
        var draftField = (TextFieldWidget) TextField.of("initial draft").materialize();
        var spinner = Spinner.create().materialize();
        var tabABuilds = new AtomicInteger();
        var tabATicks = new AtomicInteger();
        var tabATicker = new ContainerWidget() {
            @Override
            protected void onMount() {
                runtime().addTicker(mountScope(), new FrameTicker() {
                    @Override public boolean isActive() { return true; }
                    @Override public void tick(long nowNanos) { tabATicks.incrementAndGet(); }
                });
            }
        };
        @SuppressWarnings("unchecked")
        var tabs = (org.glavo.oruto.widgets.TabsWidget<String>) Tabs.controlled(
                List.of(
                        TabItem.of("a", "A", () -> {
                            tabABuilds.incrementAndGet();
                            return FlexWidget.create(FlexDirection.BLOCK).children(
                                    spinner,
                                    tabATicker,
                                    draftField);
                        }),
                        TabItem.of("b", "B", () -> Text.of("Tab B").materialize())),
                selected, selected::set)
                .keepAlive(true)
                .materialize();
        // Suppress the tab bar's indicator pill spring so activeTickers() isolates tab panel tickers.
        tabs.bar().animationsEnabled(false);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 240f), 1f, Color.WHITE);
            ui.mount(tabs, testEnv());
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);
            assertEquals(1, tabABuilds.get());
            assertTrue(spinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers());
            int ticksBeforeSwitch = tabATicks.get();

            draftField.input().requestText("edited draft");
            selected.set("b");
            ui.commitFrame(16_000_000L);
            ui.commitFrame(17_000_000L);
            assertFalse(spinner.isSubtreeActive());
            assertEquals(0, ui.activeTickers(), "Inactive tab ticker must hibernate");
            int ticksAfterSwitch = tabATicks.get();
            assertTrue(ticksAfterSwitch >= ticksBeforeSwitch);
            ui.commitFrame(32_000_000L);
            assertEquals(ticksAfterSwitch, tabATicks.get(), "Hibernated tab ticker must not tick");

            selected.set("a");
            ui.commitFrame(48_000_000L);
            ui.commitFrame(49_000_000L);
            assertEquals(1, tabABuilds.get(), "Keep-alive tab must not rebuild");
            assertEquals("edited draft", draftField.text());
            assertTrue(spinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers(), "Returning to tab A must resume its ticker");
            assertEquals(ticksAfterSwitch + 1, tabATicks.get());
        }
    }

    /// Verifies Disclosure.keepMounted(true) hibernates collapsed content and auto-expands on bringIntoView.
    @Test
    void disclosureKeepMountedHibernatesAndAutoExpands() {
        var expanded = Signal.ofBoolean(false);
        var child = BoxWidget.create().fixedSize(100f, 60f);
        var spinner = Spinner.create().materialize();
        var body = FlexWidget.create(FlexDirection.BLOCK).children(spinner, activeTickerWidget(), child);
        var disclosure = DisclosureWidget.controlled(expanded, expanded::set, "Details", () -> body)
                .keepMounted(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 240f), 1f, Color.WHITE);
            ui.mount(disclosure, testEnv());
            ui.commitFrame(1_000_000L);
            assertFalse(spinner.isSubtreeActive());
            assertEquals(0, ui.activeTickers(), "Collapsed disclosure must hibernate ticker");

            expanded.set(true);
            ui.commitFrame(16_000_000L);
            assertTrue(spinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers(), "Expanded disclosure must resume ticker");

            expanded.set(false);
            ui.commitFrame(32_000_000L);
            assertFalse(spinner.isSubtreeActive());
            assertEquals(0, ui.activeTickers(), "Re-collapsed disclosure must hibernate ticker again");

            child.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
            ui.commitFrame(48_000_000L);
            assertTrue(expanded.peek(), "bringIntoView must auto-expand kept-alive disclosure");
            assertTrue(spinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers());
        }
    }

    /// Verifies Switch.keepAlive(true) caches visited branches and hibernates inactive branch tickers.
    @Test
    void switchKeepAliveHibernatesInactiveBranches() {
        var branch = Signal.of("first");
        var firstBuilds = new AtomicInteger();
        var secondBuilds = new AtomicInteger();
        var firstSpinner = Spinner.create().materialize();
        var switcher = SwitchWidget.keepAlive(branch, key -> switch (key) {
            case "first" -> {
                firstBuilds.incrementAndGet();
                yield FlexWidget.create(FlexDirection.BLOCK).children(firstSpinner, activeTickerWidget());
            }
            default -> {
                secondBuilds.incrementAndGet();
                yield BoxWidget.create().fixedSize(80f, 40f);
            }
        });

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(240f, 160f), 1f, Color.WHITE);
            ui.mount(switcher, testEnv());
            ui.commitFrame(1_000_000L);
            assertEquals(1, firstBuilds.get());
            assertEquals(0, secondBuilds.get());
            assertTrue(firstSpinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers());

            branch.set("second");
            ui.commitFrame(16_000_000L);
            assertEquals(1, secondBuilds.get());
            assertFalse(firstSpinner.isSubtreeActive());
            assertEquals(0, ui.activeTickers(), "Inactive switch branch must hibernate ticker");

            branch.set("first");
            ui.commitFrame(32_000_000L);
            assertEquals(1, firstBuilds.get(), "Keep-alive switch branch must be reused");
            assertTrue(firstSpinner.isSubtreeActive());
            assertEquals(1, ui.activeTickers(), "Returning to first branch must resume ticker");
        }
    }
}
