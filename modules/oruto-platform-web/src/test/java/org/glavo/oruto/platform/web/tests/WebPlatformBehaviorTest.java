package org.glavo.oruto.platform.web.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebMirrorEndpoint;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.PlatformBehaviorCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies live cross-OS {@link PlatformBehavior} switching in standalone {@link WebPlatformHost}
/// and strict isolation in {@link WebMirrorEndpoint}.
@NotNullByDefault
final class WebPlatformBehaviorTest {
    /// Logical viewport for test windows.
    private static final Size SIZE = new Size(320, 200);

    /// Verifies Windows -> disconnect -> macOS live switching and retained state across disconnects.
    @Test
    void standaloneWebHostSwitchesBehaviorOnControlClientReconnect() {
        var events = new ArrayList<PlatformBehavior>();
        try (var host = new WebPlatformHost();
             var _ = host.createWindow(new WindowDescriptor("Web", SIZE, true, true))) {
            var cap = Objects.requireNonNull(host.queryCapability(PlatformBehaviorCapability.class));
            assertEquals(PlatformBehavior.WEB, cap.currentBehavior());
            cap.setListener(events::add);

            run(host, () -> {
                try (var winPeer = new WebProbe(host)) {
                    winPeer.await("hello");
                    winPeer.send("{\"type\":\"client_caps\",\"webgpu\":false,\"webgl2\":false,\"clientPlatform\":\"windows\"}");
                    until(host, () -> cap.currentBehavior().equals(PlatformBehavior.WINDOWS));
                }
                until(host, () -> host.connectedClientCount() == 0);
                // Last client OS is retained across disconnect (zero churn).
                assertEquals(PlatformBehavior.WINDOWS, call(host, cap::currentBehavior));

                try (var macPeer = new WebProbe(host)) {
                    macPeer.await("hello");
                    macPeer.send("{\"type\":\"client_caps\",\"webgpu\":false,\"webgl2\":false,\"clientPlatform\":\"macos\"}");
                    until(host, () -> cap.currentBehavior().equals(PlatformBehavior.MACOS));
                }
                until(host, () -> host.connectedClientCount() == 0);
                assertEquals(PlatformBehavior.MACOS, call(host, cap::currentBehavior));
            });
            assertEquals(List.of(PlatformBehavior.WINDOWS, PlatformBehavior.MACOS), events);
        }
    }

    /// Verifies two simultaneous interactive tabs switch behavior when active interaction moves between them.
    @Test
    void standaloneWebHostFollowsActiveInteractivePeer() {
        try (var host = new WebPlatformHost();
             var _ = host.createWindow(new WindowDescriptor("Web", SIZE, true, true))) {
            var cap = Objects.requireNonNull(host.queryCapability(PlatformBehaviorCapability.class));
            run(host, () -> {
                try (var winPeer = new WebProbe(host);
                     var macPeer = new WebProbe(host)) {
                    winPeer.await("hello");
                    macPeer.await("hello");
                    winPeer.send("{\"type\":\"client_caps\",\"webgpu\":false,\"webgl2\":false,\"clientPlatform\":\"windows\"}");
                    macPeer.send("{\"type\":\"client_caps\",\"webgpu\":false,\"webgl2\":false,\"clientPlatform\":\"macos\"}");
                    // macPeer connected last, so macPeer starts as active.
                    until(host, () -> cap.currentBehavior().equals(PlatformBehavior.MACOS));

                    // Pointer activity from winPeer switches active behavior to WINDOWS.
                    winPeer.send("{\"type\":\"pointer\",\"action\":\"MOVE\",\"pointerId\":1,\"x\":10,\"y\":10}");
                    until(host, () -> cap.currentBehavior().equals(PlatformBehavior.WINDOWS));

                    // Key/focus activity from macPeer switches active behavior back to MACOS.
                    macPeer.send("{\"type\":\"focus\",\"focused\":true}");
                    until(host, () -> cap.currentBehavior().equals(PlatformBehavior.MACOS));
                }
            });
        }
    }

    /// Verifies OBSERVE_ONLY and CONTROL mirror peers never perturb the native host's PlatformBehavior.
    @Test
    void mirrorEndpointNeverPropagatesClientBehaviorToHost() {
        var events = new ArrayList<PlatformBehavior>();
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Owner", SIZE, true, true));
             var endpoint = new WebMirrorEndpoint(WebMirrorConfig.defaults(), host.eventLoop(),
                     window.metrics(), "Mirror", new SurfaceEventListener() {})) {
            var cap = Objects.requireNonNull(host.queryCapability(PlatformBehaviorCapability.class));
            cap.setListener(events::add);
            assertEquals(PlatformBehavior.WEB, cap.currentBehavior());

            run(host, () -> {
                try (var observe = new WebProbe(endpoint.observeURI(), null);
                     var control = new WebProbe(Objects.requireNonNull(endpoint.controlURI()), null)) {
                    observe.await("hello");
                    control.await("hello");
                    observe.send("{\"type\":\"client_caps\",\"webgpu\":false,\"webgl2\":false,\"clientPlatform\":\"macos\"}");
                    control.send("{\"type\":\"client_caps\",\"webgpu\":false,\"webgl2\":false,\"clientPlatform\":\"macos\"}");
                    until(host, () -> endpoint.observerCount() == 1 && endpoint.controllerCount() == 1);
                    // Wait for reader + loop processing by sending a control ping via viewer state sync.
                    control.send("{\"type\":\"focus\",\"focused\":true}");
                    until(host, () -> endpoint.viewerCount() == 2);
                }
                until(host, () -> !endpoint.hasViewers());
            });
            assertEquals(PlatformBehavior.WEB, cap.currentBehavior());
            assertTrue(events.isEmpty());
        }
    }
}
