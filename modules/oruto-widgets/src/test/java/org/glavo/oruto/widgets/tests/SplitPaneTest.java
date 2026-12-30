package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import java.util.List;
import org.junit.jupiter.api.Test;


/// Deterministic desktop interactions.
@NotNullByDefault
final class SplitPaneTest {
    /// Creates a fixed logical viewport.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 320), 1, Color.WHITE);
    }

    /// Keeps drag and keyboard values within the same constraints.
    @Test void dragAndClamp() {
        try (var app = host()) {
            var pane = SplitPaneWidget.of(SplitOrientation.HORIZONTAL, List.of(
                    SplitPaneItem.of(BoxWidget.create()).minExtent(80).maxExtent(300),
                    SplitPaneItem.of(BoxWidget.create()).minExtent(60)));
            app.mount(pane);
            assertNotNull(app.findByRoleAndName(SemanticRole.SEPARATOR, "Divider 1"));
            app.drag(210, 90, 395, 150, 4, PointerKind.MOUSE);
            assertEquals(300f / 412, pane.ratios().getFirst(), .001);
            app.pressKey(HOME, 0, null);
            assertEquals(80f / 412, pane.ratios().getFirst(), .001);
            app.pressKey(RIGHT, KeyEvent.SHIFT, null);
            assertEquals(128f / 412, pane.ratios().getFirst(), .001);
            app.pressKey(END, 0, null);
            assertEquals(300f / 412, pane.ratios().getFirst(), .001);
        }
    }

    /// Verifies RTL traversal after a double click.
    @Test void collapseAndRestore() {
        try (var app = host()) {
            var pane = SplitPaneWidget.of(SplitOrientation.HORIZONTAL, List.of(
                    SplitPaneItem.of(BoxWidget.create()).collapsible(true), SplitPaneItem.of(BoxWidget.create())));
            app.mount(pane, Environment.empty().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            app.click(210, 100);
            app.click(210, 100);
            assertEquals(0f, pane.ratios().getFirst());
            app.pressKey(ENTER, 0, null);
            assertEquals(.5f, pane.ratios().getFirst(), .001);
            app.pressKey(LEFT, 0, null);
            assertEquals(.5f + 16f / 412, pane.ratios().getFirst(), .001);
        }
    }

    /// Resizing changes extents without mutating the controlled fraction.
    @Test void resizeControlledVertical() {
        try (var app = host()) {
            var value = org.glavo.oruto.base.reactive.Signal.of(.25f);
            var upper = BoxWidget.create();
            var pane = SplitPaneWidget.vertical(upper, BoxWidget.create()).controlledRatio(value, value::set);
            app.mount(pane);
            assertEquals(78, requireNonNull(upper.layoutGeometry()).snappedLogicalBounds().height());
            app.runtime().configureViewport(new Size(420, 408), 1, Color.WHITE);
            app.commit();
            assertEquals(100, requireNonNull(upper.layoutGeometry()).snappedLogicalBounds().height());
            app.pressKey(TAB, 0, null);
            app.pressKey(DOWN, 0, null);
            assertEquals(.29f, value.peek(), .001);
            assertEquals(.29f, pane.ratios().getFirst(), .001);
        }
    }

    /// A controlled collapsed pane marks its content inert on initial mount.
    @Test void controlledCollapsedPaneStartsInert() {
        try (var app = host()) {
            var ratio = org.glavo.oruto.base.reactive.Signal.of(0f);
            var inner = ActionButtonWidget.of("Hidden");
            var pane = SplitPaneWidget.of(SplitOrientation.HORIZONTAL, List.of(
                    SplitPaneItem.of(inner).collapsible(true),
                    SplitPaneItem.of(ActionButtonWidget.of("Visible"))))
                    .controlledRatio(ratio, ratio::set);
            app.mount(pane);
            app.commit();
            assertTrue(pane.children().getFirst().focusScope().inert());
            assertFalse(app.runtime().focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(inner), true));
            assertNotNull(app.findByRoleAndName(SemanticRole.BUTTON, "Visible"));
        }
    }
}
