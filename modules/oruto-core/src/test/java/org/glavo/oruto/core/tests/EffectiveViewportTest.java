package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests opt-in {@link EffectiveViewport} notifications, clip intersection, deduplication, and zero-cost fast path.
@NotNullByDefault
final class EffectiveViewportTest {
    /// Tracks transitions from offscreen -> half visible -> fully visible and suppresses duplicate frames.
    @Test void visibilityRatioAndDeduplication() {
        var target = BoxWidget.create().fixedSize(100f, 100f);
        var content = FlexWidget.create(FlexDirection.BLOCK).children(
                BoxWidget.create().fixedSize(100f, 400f),
                target,
                BoxWidget.create().fixedSize(100f, 400f));
        var scroll = new ScrollViewWidget(content);
        List<EffectiveViewport> events = new ArrayList<>();
        target.onEffectiveViewportChanged(events::add);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 200f), 1f, Color.WHITE);
            ui.mount(scroll);
            ui.commitFrame(0L);

            assertEquals(1, events.size());
            var offscreen = events.getLast();
            assertTrue(offscreen.visibleRect().isEmpty());
            assertEquals(0f, offscreen.visibilityRatio(), 1e-3f);
            assertEquals(200f, offscreen.bringIntoViewDistanceY(), 1e-2f);

            // Scroll slightly without revealing target? No, distance changes. Test no-op repaint instead:
            scroll.markDirty(org.glavo.oruto.core.DirtyDomain.PAINT);
            ui.commitFrame(16_000_000L);
            assertEquals(1, events.size(), "unchanged effective viewport must not fire duplicate notification");

            // Half into view (viewport [250, 450], target [400, 500]).
            scroll.scrollTo(0d, 250d);
            ui.commitFrame(32_000_000L);
            assertEquals(2, events.size());
            var half = events.getLast();
            assertEquals(0.5f, half.visibilityRatio(), 1e-2f);
            assertEquals(0f, half.bringIntoViewDistanceY(), 1e-2f);

            // Fully into view (viewport [350, 550], target [400, 500]).
            scroll.scrollTo(0d, 350d);
            ui.commitFrame(48_000_000L);
            assertEquals(3, events.size());
            var full = events.getLast();
            assertEquals(1f, full.visibilityRatio(), 1e-2f);
            assertEquals(new Rect(0f, 0f, 100f, 100f), full.visibleRect());

            // Scroll while remaining fully visible -> no duplicate notification.
            scroll.scrollTo(0d, 380d);
            ui.commitFrame(64_000_000L);
            assertEquals(3, events.size());
        }
    }

    /// Respects intersection of outer clip containers and inner scroll viewports.
    @Test void nestedClipIntersection() {
        var target = BoxWidget.create().fixedSize(100f, 100f);
        var innerScroll = new ScrollViewWidget(target).fixedSize(200f, 200f);
        var clip = BoxWidget.create().clipContent(true).child(innerScroll);
        clip.fixedSize(200f, 50f);
        var holder = new ArrayList<EffectiveViewport>();
        target.onEffectiveViewportChanged(holder::add);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 300f), 1f, Color.WHITE);
            ui.mount(FlexWidget.create(FlexDirection.BLOCK).children(clip));
            ui.commitFrame(0L);

            assertFalse(holder.isEmpty());
            assertEquals(0.5f, holder.getLast().visibilityRatio(), 1e-2f);
        }
    }

    /// Zero observers remain registered when unsubscribed, and unmount cleans up subscribed widgets.
    @Test void zeroSubscriberFastPathAndUnmountCleanup() {
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 200f), 1f, Color.WHITE);
            var plain = BoxWidget.create().fixedSize(50f, 50f);
            ui.mount(plain);
            ui.commitFrame(0L);
            assertEquals(0, ui.effectiveViewportObserverCount());

            var observed = BoxWidget.create().fixedSize(50f, 50f);
            observed.onEffectiveViewportChanged(ignored -> {});
            ui.mount(observed);
            ui.commitFrame(16_000_000L);
            assertEquals(1, ui.effectiveViewportObserverCount());

            ui.unmount();
            ui.commitFrame(32_000_000L);
            assertEquals(0, ui.effectiveViewportObserverCount());
        }
    }
}
