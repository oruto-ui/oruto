package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.example.gallery.OrutoShowcase;
import org.glavo.oruto.test.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises the real gallery shell and page navigation without a native window.
@NotNullByDefault
final class GalleryMonkeyTest {
    /// Starts on the controls and collections pages so both receive input on every run.
    @Test void pages() throws IOException {
        for (int page : new int[]{1, 3}) {
            var clock = new AtomicLong();
            try (var host = new VirtualOutputHost(clock::get, 1)) {
                OrutoShowcase.runHeadless(host, page, (runtime, resources) -> {
                    try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                        var config = MonkeyConfig.of(4600 + page, 125).withInvariant(p -> {
                            clock.set(p.nowNanos());
                            host.drainPending();
                            assertNull(runtime.lastFailure());
                        });
                        var report = UiMonkey.run(platform, config);
                        assertEquals(5, report.framesRendered());
                        assertTrue(report.navigations() > 0 && report.scrolls() > 0);
                    }
                });
            }
        }
    }
}
