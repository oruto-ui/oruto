package org.glavo.oruto.core.tests;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies bubbling {@link org.glavo.oruto.core.scroll.BringIntoViewEvent} traversal and focus reveal.
@NotNullByDefault
final class BringIntoViewTest {
    /// Nested scroll views relay adjusted rectangles outward so the target becomes fully visible.
    @Test void nestedScrollViewsRevealTarget() {
        var target = BoxWidget.create().fixedSize(100f, 40f);
        var innerContent = FlexWidget.create(FlexDirection.BLOCK).children(
                BoxWidget.create().fixedSize(100f, 1200f),
                target,
                BoxWidget.create().fixedSize(100f, 200f));
        var inner = new ScrollViewWidget(innerContent);
        inner.fixedSize(200f, 300f);
        var outerContent = FlexWidget.create(FlexDirection.BLOCK).children(
                BoxWidget.create().fixedSize(200f, 800f),
                inner,
                BoxWidget.create().fixedSize(200f, 200f));
        var outer = new ScrollViewWidget(outerContent);

        var latest = new AtomicReference<EffectiveViewport>();
        target.onEffectiveViewportChanged(latest::set);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 400f), 1f, Color.WHITE);
            ui.mount(outer);
            ui.commitFrame(0L);
            assertEquals(0f, latest.get().visibilityRatio(), 1e-3f);

            target.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
            ui.commitFrame(16_000_000L);

            assertTrue(inner.scrollY() > 900d, "expected inner scroll view to scroll down");
            assertTrue(outer.scrollY() > 600d, "expected outer scroll view to scroll down");
            assertEquals(1f, latest.get().visibilityRatio(), 1e-2f);
        }
    }

    /// Centered alignment positions the target at the middle of the viewport.
    @Test void centeredAlignment() {
        var target = BoxWidget.create().fixedSize(100f, 40f);
        var content = FlexWidget.create(FlexDirection.BLOCK).children(
                BoxWidget.create().fixedSize(100f, 500f),
                target,
                BoxWidget.create().fixedSize(100f, 500f));
        var scroll = new ScrollViewWidget(content);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 240f), 1f, Color.WHITE);
            ui.mount(scroll);
            ui.commitFrame(0L);

            target.bringIntoView(BringIntoViewOptions.CENTERED.withAnimate(false));
            ui.commitFrame(16_000_000L);

            // Target top is 500, height 40, viewport 240 -> centered scrollY = 500 + 0.5*(40-240) = 400.
            assertEquals(400d, scroll.scrollY(), 1e-2d);
        }
    }

    /// Calling markHandled stops further bubbling to outer ancestors.
    @Test void markHandledStopsBubbling() {
        var target = BoxWidget.create().fixedSize(100f, 40f);
        var inner = BoxWidget.create().child(target);
        var outerCalled = new AtomicBoolean(false);
        var outer = BoxWidget.create().child(inner);
        inner.onBringIntoView(event -> {
            event.markRevealed();
            event.markHandled();
        });
        outer.onBringIntoView(event -> outerCalled.set(true));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 200f), 1f, Color.WHITE);
            ui.mount(outer);
            ui.commitFrame(0L);

            target.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT);
            assertFalse(outerCalled.get());
        }
    }

    /// Focus traversal reveals an offscreen focusable target through nested scroll views.
    @Test void focusTraversalRevealsOffscreenTarget() {
        var first = BoxWidget.create().fixedSize(100f, 40f).focusable(true);
        var offscreen = BoxWidget.create().fixedSize(100f, 40f).focusable(true);
        var inner = new ScrollViewWidget(FlexWidget.create(FlexDirection.BLOCK).children(
                first,
                BoxWidget.create().fixedSize(100f, 600f),
                offscreen));
        inner.fixedSize(200f, 200f);
        var outer = new ScrollViewWidget(FlexWidget.create(FlexDirection.BLOCK).children(
                BoxWidget.create().fixedSize(200f, 500f),
                inner));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 300f), 1f, Color.WHITE);
            ui.mount(outer);
            ui.commitFrame(0L);

            assertTrue(ui.focusManager().moveFocusNext());
            assertSame(first, ui.focusManager().currentFocus().widget());
            assertTrue(ui.focusManager().moveFocusNext());
            assertSame(offscreen, ui.focusManager().currentFocus().widget());
            ui.commitFrame(16_000_000L);

            assertTrue(inner.scrollY() > 400d);
            assertTrue(outer.scrollY() > 300d);
        }
    }
}
