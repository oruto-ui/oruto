package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.SliverViewportWidget;
import org.glavo.oruto.example.gallery.OrutoShowcase;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises the actual Data & Editing Slivers tab, its pinned controls and both virtualized groups.
@NotNullByDefault
final class GallerySliverFeedTest {
    /// Opens the second tab (Slivers) through its visible semantic target in any display language.
    static SliverViewportWidget open(HeadlessTestPlatform platform) {
        platform.commit();
        var bar = platform.requireByTestTag("collection-tabs");
        var tabs = platform.findAll(node -> node.role() == SemanticRole.TAB && node.widgetNodeId() == bar.widgetNodeId());
        assertEquals(6, tabs.size());
        platform.click(tabs.get(1));
        platform.advanceTime(Duration.ofMillis(250));
        var snapshot = Objects.requireNonNull(platform.runtime().lastHitTestSnapshot());
        return snapshot.entries().stream().map(entry -> entry.widget())
                .filter(widget -> widget instanceof SliverViewportWidget && "sliver-view".equals(widget.testTag()))
                .map(widget -> (SliverViewportWidget) widget).findFirst().orElseThrow();
    }

    /// Exercises real hit routing, animation, anchor restoration and raster projection.
    @Test void feed() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 3, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    var view = open(platform);
                    assertEquals(5, view.slivers().size());
                    assertEquals(48, view.pinnedHeaderExtent());
                    assertSame(ScrollPhysics.clamping(), view.physics());
                    platform.renderFrame();
                    platform.click(platform.requireByTestTag("sliver-physics"));
                    assertSame(ScrollPhysics.bouncing(), view.physics());
                    platform.click(platform.requireByTestTag("sliver-jump-feed"));
                    platform.advanceTime(Duration.ofMillis(100));
                    assertEquals(128, view.scrollOffset());
                    var row = platform.requireByTestTag("sliver-star-1");
                    platform.click(row);
                    assertNotEquals(row.name(), platform.requireByTestTag("sliver-star-1").name());
                    var bounds = platform.requireByTestTag("sliver-view").bounds();
                    float x = bounds.x() + bounds.width() / 2;
                    platform.drag(x, bounds.y() + 400, x, bounds.y() + 110, 12, PointerKind.TOUCH);
                    platform.advanceTime(Duration.ofMillis(800));
                    assertTrue(view.scrollOffset() > 300);
                    double before = view.scrollOffset();
                    var anchor = Objects.requireNonNull(view.anchor());
                    platform.click(platform.requireByTestTag("sliver-resize"));
                    platform.advanceTime(Duration.ofMillis(100));
                    assertEquals(180, platform.requireByTestTag("sliver-banner").bounds().height());
                    assertEquals(before + 108, view.scrollOffset(), 0.01);
                    assertEquals(anchor, view.anchor());
                    platform.click(platform.requireByTestTag("sliver-jump-media"));
                    platform.advanceTime(Duration.ofMillis(150));
                    assertTrue(view.scrollOffset() > 30_000);
                    assertTrue(view.children().size() < 100);
                    platform.renderFrame();
                    view.scrollTo(view.contentExtent());
                    platform.advanceTime(Duration.ofMillis(150));
                    platform.click(platform.requireByTestTag("sliver-top"));
                    platform.advanceTime(Duration.ofMillis(500));
                    assertEquals(0, view.scrollOffset());
                    assertNull(runtime.lastFailure());
                }
            });
        }
    }
}
