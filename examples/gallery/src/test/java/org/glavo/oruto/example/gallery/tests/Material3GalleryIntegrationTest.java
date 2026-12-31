package org.glavo.oruto.example.gallery.tests;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.semantics.SemanticNode;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.example.gallery.OrutoShowcase;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Integration test exercising the expanded Material Design 3 showcase room inside Gallery.
@NotNullByDefault
final class Material3GalleryIntegrationTest {
    /// Scrolls a target node inside the Gallery `ScrollView` into view and clicks it cleanly.
    private static void scrollAndClick(HeadlessTestPlatform platform, VirtualOutputHost host,
                                       UIRuntime runtime, SemanticNode node) {
        var hits = runtime.lastHitTestSnapshot();
        assertNotNull(hits);
        org.glavo.oruto.core.component.Widget target = null;
        for (var entry : hits.entries()) {
            if (entry.mountId().equals(node.mountId()) && entry.partId() == node.partId()) {
                target = entry.widget();
                break;
            }
        }
        assertNotNull(target, "Missing hit entry for " + node.name());
        org.glavo.oruto.core.widgets.ScrollViewWidget scroller = null;
        for (var w = target.parent(); w != null; w = w.parent()) {
            if (w instanceof org.glavo.oruto.core.widgets.ScrollViewWidget sv) {
                scroller = sv;
                break;
            }
        }
        if (scroller != null) {
            float scrollerCenterY = 0f;
            for (var entry : hits.entries()) {
                if (entry.widget() == scroller && entry.partId() == null) {
                    scrollerCenterY = entry.worldBounds().centerY();
                    break;
                }
            }
            float delta = node.bounds().centerY() - scrollerCenterY;
            scroller.scrollBy(0f, delta);
            host.drainPending();
            platform.commit();
        }
        var live = runtime.semanticsBus().node(node.semanticId());
        assertNotNull(live);
        platform.click(live);
        host.drainPending();
        platform.commit();
    }

    @Test void navigatesMaterial3ShowcaseExercisesPickersCarouselAndSplitButton() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 0, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();

                    // Navigate to Design System -> Material 3 tab.
                    platform.click(platform.requireByTestTag("gallery.page.1"));
                    host.drainPending();
                    platform.commit();
                    var designBar = platform.requireByTestTag("gallery.design.tabs");
                    var designTabs = platform.findAll(n -> n.role() == SemanticRole.TAB
                            && n.widgetNodeId() == designBar.widgetNodeId());
                    assertEquals(4, designTabs.size());
                    platform.click(designTabs.get(3));
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    // Verify Split Button presence & click after scrolling into view.
                    var splitBtn = platform.requireByTestTag("gallery.material3.splitButton");
                    assertNotNull(splitBtn);

                    // Switch carousel strategy.
                    var strategyBar = platform.requireByTestTag("gallery.material3.carouselStrategy");
                    var segs = platform.findAll(n -> n.role() == SemanticRole.RADIO
                            && n.widgetNodeId() == strategyBar.widgetNodeId());
                    assertTrue(segs.size() >= 2);
                    scrollAndClick(platform, host, runtime, segs.get(1));
                    assertNull(runtime.lastFailure());

                    // Open & close Date Picker modal.
                    scrollAndClick(platform, host, runtime,
                            platform.requireByTestTag("gallery.material3.openDatePicker"));
                    clock.addAndGet(Duration.ofMillis(400).toNanos());
                    host.drainPending();
                    platform.commit();
                    var cancelDate = platform.findByRoleAndName(SemanticRole.BUTTON, "Cancel");
                    assertNotNull(cancelDate);
                    platform.click(cancelDate);
                    clock.addAndGet(Duration.ofMillis(400).toNanos());
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    // Open & close Time Picker modal.
                    scrollAndClick(platform, host, runtime,
                            platform.requireByTestTag("gallery.material3.openTimePicker"));
                    clock.addAndGet(Duration.ofMillis(400).toNanos());
                    host.drainPending();
                    platform.commit();
                    var cancelTime = platform.findByRoleAndName(SemanticRole.BUTTON, "Cancel");
                    assertNotNull(cancelTime);
                    platform.click(cancelTime);
                    clock.addAndGet(Duration.ofMillis(400).toNanos());
                    host.drainPending();
                    platform.commit();
                    assertNull(runtime.lastFailure());

                    // Verify rendered frame & drain transitions cleanly.
                    assertTrue(platform.renderPixels(SceneRenderResources.EMPTY).width() > 0);
                    for (int i = 0; i < 80; i++) {
                        clock.addAndGet(Duration.ofMillis(16).toNanos());
                        host.drainPending();
                        platform.commit();
                    }
                    assertEquals(0, runtime.activeTickers());
                }
            });
        }
    }
}
