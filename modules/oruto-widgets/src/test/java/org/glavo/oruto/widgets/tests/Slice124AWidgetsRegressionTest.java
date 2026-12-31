package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.SliverBox;
import org.glavo.oruto.core.widgets.SliverViewportWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.PopoverWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.TooltipWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Regression tests for Slice 124A widget fixes.
@NotNullByDefault
final class Slice124AWidgetsRegressionTest {
    private static Environment env() {
        return Environment.empty().with(Theme.KEY, Themes.light());
    }

    private static void collectButtons(Widget node, List<ActionButtonWidget> out) {
        if (node instanceof ActionButtonWidget btn) out.add(btn);
        for (var child : node.children()) collectButtons(child, out);
    }

    /// Badge.count(...) forwards its configured Tone to the materialized BadgeWidget.
    @Test
    void badgeCountPreservesCustomTone() {
        var staticBadge = assertInstanceOf(BadgeWidget.class, Badge.count(5).tone(Tone.WARNING).materialize());
        assertEquals(Tone.WARNING, staticBadge.tone());

        var count = Signal.ofInt(12);
        var reactiveBadge = assertInstanceOf(BadgeWidget.class,
                Badge.count(count, 99).tone(Tone.POSITIVE).materialize());
        assertEquals(Tone.POSITIVE, reactiveBadge.tone());
    }

    /// DialogWidget.actions(confirm, null) renders a single action button with no blank cancel button.
    @Test
    void dialogSingleActionOmitsCancelButton() {
        var open = Signal.ofBoolean(true);
        var dialog = DialogWidget.controlled(open, open::set, "Notice", BoxWidget.create().size(40f, 20f))
                .actions("OK", null);
        try (var host = HeadlessTestPlatform.create(new Size(480, 320), 1f, Color.WHITE)) {
            host.mount(StackWidget.create().children(dialog), env());
            var buttons = new ArrayList<ActionButtonWidget>();
            collectButtons(dialog, buttons);
            assertEquals(1, buttons.size());
            assertEquals("OK", buttons.getFirst().semanticName());
        }
    }

    /// Anchored overlays inside SliverViewportWidget apply scroll translation when flipping near edges.
    @Test
    void popoverInsideSliverViewportWidgetAccountsForScrollOffset() {
        var open = Signal.ofBoolean(true);
        var anchor = BoxWidget.create().size(60f, 30f);
        var popover = PopoverWidget.controlled(anchor, open, open::set, () -> BoxWidget.create().size(80f, 80f))
                .placement(PopoverPlacement.BOTTOM);
        var sliver = SliverViewportWidget.vertical().slivers(
                SliverBox.of(BoxWidget.create().size(200f, 180f)),
                SliverBox.of(popover),
                SliverBox.of(BoxWidget.create().size(200f, 300f)));
        try (var host = HeadlessTestPlatform.create(new Size(240, 200), 1f, Color.WHITE)) {
            host.mount(sliver, env());
            host.commit();
            // Before scrolling, anchor is at y=180..210 in a 200px viewport so bottom popover flips above.
            float anchorYBefore = popover.layoutGeometry().logicalBounds().y();
            float yBefore = popover.children().get(1).layoutGeometry().logicalBounds().y();
            assertTrue(yBefore < anchorYBefore,
                    "Expected popover near bottom edge to flip above anchor (" + anchorYBefore + "), got y=" + yBefore);

            // Scroll so anchor moves to y=20..50 where plenty of space exists below, then reopen popover.
            open.set(false);
            sliver.scrollTo(160);
            host.commit();
            open.set(true);
            host.commit();
            float anchorYAfter = popover.layoutGeometry().logicalBounds().y();
            float yAfter = popover.children().get(1).layoutGeometry().logicalBounds().y();
            assertTrue(yAfter > anchorYAfter,
                    "Expected scrolled popover near top edge to open below anchor (" + anchorYAfter + "), got y=" + yAfter);
        }
    }

    /// TooltipWidget mirrors START/END placement in RTL environments.
    @Test
    void tooltipRespectsRtlDirection() {
        var anchor = BoxWidget.create().size(40f, 20f);
        var tip = TooltipWidget.of(anchor, "Hint").placement(TooltipPlacement.LEFT).openDelayMillis(0);
        try (var host = HeadlessTestPlatform.create(new Size(300, 120), 1f, Color.WHITE)) {
            var root = BoxWidget.create().width(300f).height(120f)
                    .style(s -> s.paddingInline(100f).paddingBlock(40f)).child(tip);
            host.mount(root, env().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            tip.onHoverWithin(true);
            host.commit();
            float xRtl = tip.children().get(1).layoutGeometry().logicalBounds().x();
            assertTrue(xRtl > 0f, "In RTL, START/LEFT tooltip should appear on the right (positive x), got x=" + xRtl);
        }
    }
}
