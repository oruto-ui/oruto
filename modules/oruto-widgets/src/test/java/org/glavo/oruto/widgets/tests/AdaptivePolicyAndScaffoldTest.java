package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.core.semantics.SemanticRole;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.core.widgets.AdaptiveContext;
import java.util.concurrent.atomic.AtomicReference;
import static org.glavo.oruto.theme.AdaptiveNavigationMode.*;
import static org.junit.jupiter.api.Assertions.*;

/// Policy boundaries and live navigation behavior.
@NotNullByDefault
class AdaptivePolicyAndScaffoldTest {
    /// Two enabled destinations and a disabled one.
    private static final @Unmodifiable List<AdaptiveDestination> ITEMS = List.of(
            AdaptiveDestination.of("home", "Home", StandardIcon.INFO),
            AdaptiveDestination.of("search", "Search", StandardIcon.SEARCH),
            new AdaptiveDestination("later", "Later", null, "5", false));


    /// Classifies a local rectangle.
    private static AdaptiveNavigationMode at(AdaptivePolicy policy, float w, float h) {
        return policy.navigationModeResolver().apply(new AdaptiveContext(w, h, Environment.empty()));
    }

    /// Width breakpoints are inclusive, and short landscape screens may preserve height.
    @Test void policies() {
        assertSame(AdaptivePolicy.DEFAULT, AdaptivePolicy.from(Environment.empty()));
        for (var policy : List.of(AdaptivePolicy.DEFAULT, AdaptivePolicy.FLUENT_2, AdaptivePolicy.SPECTRUM_2,
                AdaptivePolicy.MATERIAL_3, AdaptivePolicy.APPLE_HIG)) {
            int rail = policy == AdaptivePolicy.FLUENT_2 ? 641 : policy == AdaptivePolicy.SPECTRUM_2 ? 768 : 600;
            int sidebar = policy == AdaptivePolicy.FLUENT_2 ? 1008 : policy == AdaptivePolicy.SPECTRUM_2 ? 1024
                    : policy == AdaptivePolicy.APPLE_HIG ? 700 : 840;
            var small = policy == AdaptivePolicy.MATERIAL_3 || policy == AdaptivePolicy.APPLE_HIG ? BOTTOM_BAR : DRAWER;
            assertEquals(small, at(policy, 500, 800));
            assertEquals(small, at(policy, rail - 1, 800));
            if (policy != AdaptivePolicy.APPLE_HIG) assertEquals(RAIL, at(policy, rail, 800));
            assertEquals(policy == AdaptivePolicy.APPLE_HIG ? BOTTOM_BAR : RAIL, at(policy, sidebar - 1, 800));
            assertEquals(SIDEBAR, at(policy, sidebar, 800));
            assertEquals(SIDEBAR, at(policy, 1024, 800));
        }
        assertEquals(RAIL, at(AdaptivePolicy.MATERIAL_3, 500, 420));
        assertEquals(BOTTOM_BAR, at(AdaptivePolicy.MATERIAL_3, 500, 480));
        assertEquals(BOTTOM_BAR, at(AdaptivePolicy.MATERIAL_3, 320, 420));
        assertEquals(DRAWER, at(AdaptivePolicy.FLUENT_2, 620, 800));
        assertEquals(DRAWER, at(AdaptivePolicy.SPECTRUM_2, 700, 420));
        assertEquals(RAIL, at(AdaptivePolicy.SPECTRUM_2, 900, 800));
        assertThrows(IllegalArgumentException.class, () -> AdaptivePolicy.DEFAULT.withDrawerWidth(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> AdaptivePolicy.DEFAULT.withInspectorBreakpoint(0));
        assertThrows(IllegalArgumentException.class, () -> AdaptivePolicy.DEFAULT.withRailWidth(Float.POSITIVE_INFINITY));
    }

    /// Attaches an application policy without any visual theme dependency.
    private static Theme theme(AdaptivePolicy policy) {
        return Themes.light().withExtension(AdaptivePolicy.class, policy);
    }

    /// Selection, safe area and changing chrome all work on a fixed-size window.
    @Test void horizontal() {
        var selected = Signal.of("home");
        var theme = Signal.of(theme(AdaptivePolicy.SPECTRUM_2));
        var body = new AtomicReference<BoxWidget>();
        var shell = AdaptiveScaffoldWidget.controlled(ITEMS, selected, selected::set,
                () -> body.updateAndGet(_ -> BoxWidget.create())).header(() -> BoxWidget.create().width(50).height(20));
        try (var app = HeadlessTestPlatform.create(new Size(500, 800), 1, Color.WHITE)) {
            app.mount(shell, Theme.dynamic(theme).environment().with(Environment.SAFE_INSETS, new Rect(0, 8, 0, 40)));
            app.commit();
            assertEquals(DRAWER, shell.activeMode().get());
            theme.set(theme(AdaptivePolicy.MATERIAL_3));
            app.commit();
            assertEquals(BOTTOM_BAR, shell.activeMode().get());
            var bounds = Objects.requireNonNull(body.get().layoutGeometry()).logicalBounds();
            assertEquals(28, bounds.y());
            assertTrue(bounds.y() + bounds.height() < 760);
            app.click(Objects.requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Search")));
            app.commit();
            assertEquals("search", selected.peek());
            theme.set(theme(AdaptivePolicy.DEFAULT.withNavigationModeResolver(_ -> TOP_BAR)));
            app.commit();
            assertEquals(TOP_BAR, shell.activeMode().get());
            app.click(Objects.requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Home")));
            app.commit();
            assertEquals("home", selected.peek());
        }
    }

    /// Explicit thresholds, size classes and context classifiers have increasing precedence.
    @Test void overrides() {
        var selected = Signal.of("home");
        for (int i = 0; i < 3; i++) {
            var shell = AdaptiveScaffoldWidget.controlled(ITEMS, selected, selected::set, BoxWidget::create).compactBreakpoint(510);
            if (i > 0) shell.modeResolver(_ -> RAIL);
            if (i > 1) shell.contextModeResolver(ctx -> ctx.isPortrait() ? TOP_BAR : SIDEBAR);
            try (var app = HeadlessTestPlatform.create(new Size(500, 800), 1, Color.WHITE)) {
                app.mount(shell, theme(AdaptivePolicy.MATERIAL_3).environment());
                app.commit();
                assertEquals(List.of(DRAWER, RAIL, TOP_BAR).get(i), shell.activeMode().peek());
            }
        }
    }

    /// A custom renderer can replace the entire destination set and invoke controlled selection.
    @Test void custom() {
        var selected = Signal.of("home");
        var slot = new AtomicReference<AdaptiveNavigationSlot>();
        var mode = Signal.of(TOP_BAR);
        var shell = AdaptiveScaffoldWidget.controlled(ITEMS, selected, selected::set, BoxWidget::create)
                .contextModeResolver(_ -> mode.get()).navigationBuilder(nav -> {
                    slot.set(nav);
                    return ActionButtonWidget.of("Custom", () -> nav.onSelect().accept("search"));
                });
        try (var app = HeadlessTestPlatform.create(new Size(600, 800), 1, Color.WHITE)) {
            app.mount(shell, Environment.empty());
            for (var next : AdaptiveNavigationMode.values()) {
                mode.set(next);
                app.commit();
                if (next == DRAWER) {
                    shell.openDrawer();
                    app.commit();
                }
                assertEquals(next, slot.get().mode());
                assertEquals(ITEMS, slot.get().destinations());
                assertSame(selected, slot.get().selectedId());
                assertNull(app.findByRoleAndName(SemanticRole.BUTTON, "Search"));
                slot.get().onSelect().accept("later");
                assertEquals("home", selected.peek());
                app.click(Objects.requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Custom")));
                app.commit();
                assertEquals("search", selected.peek());
                selected.set("home");
            }
        }
    }

    /// A same-mode theme change may affect the width. Instance overrides stay in force.
    @Test void railWidths() {
        for (boolean override : new boolean[] {false, true}) {
            var theme = Signal.of(theme(AdaptivePolicy.DEFAULT));
            var body = new AtomicReference<BoxWidget>();
            var shell = AdaptiveScaffoldWidget.controlled(ITEMS, Signal.of("home"), _ -> {},
                    () -> body.updateAndGet(_ -> BoxWidget.create()));
            if (override) shell.railWidth(100);
            try (var app = HeadlessTestPlatform.create(new Size(800, 800), 1, Color.WHITE)) {
                app.mount(shell, Theme.dynamic(theme).environment());
                app.commit();
                assertEquals(override ? 100 : 76, Objects.requireNonNull(body.get().layoutGeometry()).logicalBounds().x());
                theme.set(theme(AdaptivePolicy.SPECTRUM_2));
                app.commit();
                assertEquals(override ? 100 : 64, Objects.requireNonNull(body.get().layoutGeometry()).logicalBounds().x());
            }
        }
    }

    /// Changing a policy in place also reclassifies a list/detail container.
    @Test void listDetail() {
        for (boolean override : new boolean[] {false, true}) {
            var theme = Signal.of(theme(AdaptivePolicy.DEFAULT));
            var pane = ListDetailPaneWidget.controlled(Signal.ofBoolean(false), () -> {}, BoxWidget::create, BoxWidget::create);
            if (override) pane.breakpoint(800);
            try (var app = HeadlessTestPlatform.create(new Size(860, 800), 1, Color.WHITE)) {
                app.mount(pane, Theme.dynamic(theme).environment());
                app.commit();
                assertTrue(pane.isDualPane().peek());
                theme.set(theme(AdaptivePolicy.FLUENT_2));
                app.commit();
                assertEquals(override, pane.isDualPane().peek());
            }
        }
    }
}
