package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffoldWidget;
import org.glavo.oruto.theme.material3.component.M3ExtendedFabWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3NavigationRail;
import org.glavo.oruto.theme.material3.component.M3NavigationRailWidget;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Expressive Expanded Navigation Rail geometry, clamping, section headings,
/// Extended FAB expansion lockstep, keyboard Up/Down traversal, and zero idle tickers after settle.
@NotNullByDefault
final class M3ExpandedNavigationRailTest {

    private static Environment env() {
        return Material3Theme.of(org.glavo.oruto.theme.ThemeAppearance.LIGHT,
                        Material3Theme.DEFAULT_SEED,
                        org.glavo.oruto.theme.material3.color.Material3SchemeVariant.TONAL_SPOT,
                        0.0,
                        org.glavo.oruto.theme.material3.Material3MotionScheme.EXPRESSIVE,
                        org.glavo.oruto.theme.Density.COMFORTABLE)
                .environment()
                .with(TextWidget.FONTS, M3TestFonts.chain());
    }

    private static List<M3NavigationItem> itemsWithSections() {
        return List.of(
                M3NavigationItem.section("Primary"),
                M3NavigationItem.of("inbox", "Inbox", Icon.of(StandardIcon.INFO).size(20f), "3"),
                M3NavigationItem.of("sent", "Sent", Icon.of(StandardIcon.CHECK).size(20f)),
                M3NavigationItem.section("Library"),
                M3NavigationItem.of("saved", "Saved", Icon.of(StandardIcon.STAR).size(20f)));
    }

    @Test void collapsesTo80dpExpandsTo240dpClampsWidthAndStopsIdleTickers() {
        var expanded = Signal.ofBoolean(false);
        var selected = Signal.of("inbox");
        var fab = M3ExtendedFabWidget.of(Icon.of(StandardIcon.PLUS).materialize(), "Compose", () -> {});
        var rail = (M3NavigationRailWidget) M3NavigationRail.controlled(itemsWithSections(), selected, selected::set)
                .expanded(expanded)
                .showExpandToggle(true)
                .materialize();
        rail.header(fab);
        assertSame(rail.isExpanded(), fab.expandedSignal(), "Extended FAB should auto-bind to rail expanded signal");

        // Expanded width clamps to [220, 360].
        rail.expandedWidth(120f);
        assertEquals(220f, rail.expandedWidth(), 0.01f);
        rail.expandedWidth(500f);
        assertEquals(360f, rail.expandedWidth(), 0.01f);
        rail.expandedWidth(240f);
        assertEquals(240f, rail.expandedWidth(), 0.01f);

        try (var p = HeadlessTestPlatform.create(new Size(600f, 500f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(RowWidget.create().children(rail, BoxWidget.create()), env());
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(80f, rail.layoutGeometry().snappedLogicalBounds().width(), 0.5f);
            assertFalse(fab.expandedSignal().peek());
            assertEquals(0, p.runtime().activeTickers(), "Collapsed rail should have zero idle tickers");

            // Expand rail and step spring until settled.
            expanded.set(true);
            assertTrue(fab.expandedSignal().peek());
            for (int i = 0; i < 120; i++) {
                p.advanceTime(Duration.ofMillis(20));
            }
            assertEquals(240f, rail.layoutGeometry().snappedLogicalBounds().width(), 1.0f);
            assertEquals(0, p.runtime().activeTickers(), "Expanded rail should detach tickers once settled");
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test void keyboardUpDownSkipsSectionHeadingsAndAdaptiveScaffoldUsesExpandedRail() {
        var expanded = Signal.ofBoolean(true);
        var selected = Signal.of("inbox");
        var rail = M3NavigationRailWidget.controlled(itemsWithSections(), selected, selected::set)
                .expanded(expanded);

        try (var p = HeadlessTestPlatform.create(new Size(600f, 500f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(RowWidget.create().children(rail, BoxWidget.create()), env());
            p.advanceTime(Duration.ofMillis(100));

            // Find destination widgets (skipping section headings).
            var firstDest = findDestinationByName(rail, "Inbox");
            var secondDest = findDestinationByName(rail, "Sent");
            var thirdDest = findDestinationByName(rail, "Saved");
            assertNotNull(firstDest);
            assertNotNull(secondDest);
            assertNotNull(thirdDest);

            // Section heading "Primary" is active when expanded.
            var section = findWidgetByName(rail, "Primary");
            assertNotNull(section);
            assertFalse(section.activeChildren().isEmpty(), "Section heading should be visible when expanded");

            p.runtime().focusManager().requestFocus(new FocusTarget(firstDest, null), FocusOrigin.KEYBOARD, true);
            p.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals(secondDest, p.runtime().focusManager().currentFocus().widget());
            p.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals(thirdDest, p.runtime().focusManager().currentFocus().widget());

            // Collapsing hides section headings cleanly.
            expanded.set(false);
            for (int i = 0; i < 60; i++) p.advanceTime(Duration.ofMillis(16));
            assertTrue(section.activeChildren().isEmpty(), "Section heading should hide when collapsed");
        }

        var scaffold = M3AdaptiveNavigationScaffoldWidget.class.cast(
                org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffold.of(
                        itemsWithSections(), selected, selected::set, org.glavo.oruto.core.widgets.Box::create)
                        .useExpandedRailOnExpandedWidth(true)
                        .railExpanded(Signal.ofBoolean(true))
                        .materialize());
        try (var p = HeadlessTestPlatform.create(new Size(960f, 600f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(scaffold, env());
            p.advanceTime(Duration.ofMillis(100));
            assertNotNull(findWidgetByClass(scaffold, M3NavigationRailWidget.class),
                    "Expanded adaptive scaffold should host M3NavigationRailWidget when opted in");
        }
    }

    private static Widget findDestinationByName(Widget root, String name) {
        if (java.util.Objects.equals(root.semanticName(), name)
                && root.semanticRole() == org.glavo.oruto.core.semantics.SemanticRole.TAB) {
            return root;
        }
        for (var child : root.children()) {
            var found = findDestinationByName(child, name);
            if (found != null) return found;
        }
        return null;
    }

    private static Widget findWidgetByName(Widget root, String name) {
        if (java.util.Objects.equals(root.semanticName(), name)) return root;
        for (var child : root.children()) {
            var found = findWidgetByName(child, name);
            if (found != null) return found;
        }
        return null;
    }

    private static <T extends Widget> T findWidgetByClass(Widget root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        for (var child : root.children()) {
            var found = findWidgetByClass(child, type);
            if (found != null) return found;
        }
        return null;
    }
}
