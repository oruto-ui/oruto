package org.glavo.oruto.platform.web.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebMirrorEndpoint;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies observer-presence transitions on {@link WebMirrorEndpoint}.
@NotNullByDefault
final class WebMirrorObserverPresenceTest {
    /// Interactive viewers do not trigger privacy redaction; observe-only peers transition true then false.
    @Test void tracksObserveOnlyPresence() {
        var config = WebMirrorConfig.defaults();
        var events = new ArrayList<Boolean>();
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Owner", new Size(320, 200), true, true));
             var endpoint = new WebMirrorEndpoint(config, host.eventLoop(), window.metrics(), "Mirror",
                     new SurfaceEventListener() {})) {
            endpoint.setObserverPresenceListener(events::add);
            assertEquals(List.of(false), events);
            assertFalse(endpoint.hasObservers());

            run(host, () -> {
                // Connecting an interactive controller must not fire true.
                try (var controller = new WebProbe(endpoint.controlURI(), null)) {
                    controller.await("hello");
                    assertEquals(1, endpoint.controllerCount());
                    assertEquals(0, endpoint.observerCount());
                    assertFalse(endpoint.hasObservers());
                    assertEquals(List.of(false), events);

                    // Connecting an observe-only viewer fires true once.
                    try (var observer = new WebProbe(endpoint.observeURI(), null)) {
                        observer.await("hello");
                        until(host, endpoint::hasObservers);
                        assertEquals(List.of(false, true), events);
                    }
                    until(host, () -> !endpoint.hasObservers());
                    assertEquals(List.of(false, true, false), events);
                }
            });
        }
    }
}
