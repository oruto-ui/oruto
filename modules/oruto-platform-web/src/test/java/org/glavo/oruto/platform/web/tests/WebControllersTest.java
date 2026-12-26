package org.glavo.oruto.platform.web.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.*;
import org.glavo.oruto.platform.web.internal.protocol.JsonCodec;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Real browser protocol tests for controller ownership and feedback.
@NotNullByDefault
class WebControllersTest {
    /// Standard device discovery.
    private static final String CONNECT = "{\"type\":\"controller_connected\",\"id\":2,\"name\":\"DualSense\","
            + "\"mapping\":\"standard\",\"hasRumble\":true}";
    /// Simultaneous button, trigger and stick transitions.
    private static final String SAMPLE = "{\"type\":\"controller_state\",\"id\":2,\"buttons\":[1,0,0,0,0,0,0.7],\"axes\":[0,-1]}";

    /// Exercises normal hosting and both mirror roles.
    @Test void devices() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(200, 150), true, true));
             var endpoint = new WebMirrorEndpoint(WebMirrorConfig.defaults(), host.eventLoop(), window.metrics(),
                     "Mirror", new SurfaceEventListener() {})) {
            var local = Objects.requireNonNull(host.queryCapability(ControllerCapability.class));
            var remote = Objects.requireNonNull(endpoint.mirrorSurface().queryCapability(ControllerCapability.class));
            var changes = new ArrayList<String>();
            var listener = new ControllerListener() {
                /// Records only observed edges.
                @Override public void onButtonChanged(long id, GamepadButton key, boolean pressed, long time) {
                    changes.add(key.name());
                }
                /// Records analog transitions in axis order.
                @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long time) {
                    changes.add(axis.name());
                }
                /// Signals device retirement.
                @Override public void onDisconnected(long id) { changes.add("removed"); }
            };
            local.setListener(listener);
            remote.setListener(listener);
            run(host, () -> {
                try (var normal = new WebProbe(host);
                     var observe = new WebProbe(endpoint.observeUri(), null);
                     var control = new WebProbe(Objects.requireNonNull(endpoint.controlUri()), null)) {
                    normal.await("controller_watch");
                    observe.await("hello");
                    control.await("controller_watch");
                    observe.send(CONNECT);
                    observe.send(SAMPLE);
                    for (var tab : List.of(normal, control)) {
                        var driver = tab == normal ? local : remote;
                        tab.send(CONNECT);
                        tab.send(SAMPLE);
                        tab.send(SAMPLE);
                        until(host, () -> changes.size() >= 3);
                        var pad = call(host, () -> driver.connectedControllers().getFirst());
                        assertEquals(ControllerGlyphStyle.PLAYSTATION, pad.glyphStyle());
                        assertTrue(call(host, () -> driver.setRumble(pad.id(), 2, -1, 20)));
                        var msg = (Map<?, ?>) JsonCodec.parse(tab.await("controller_rumble"));
                        assertEquals(2, ((Number) msg.get("id")).intValue());
                        assertEquals(1, ((Number) msg.get("low")).floatValue());
                        tab.send("{\"type\":\"controller_disconnected\",\"id\":2}");
                        until(host, () -> driver.connectedControllers().isEmpty());
                        assertEquals(List.of("SOUTH", "LEFT_Y", "LEFT_TRIGGER", "removed"), call(host, () -> List.copyOf(changes)));
                        call(host, () -> { changes.clear(); driver.setListener(null); return true; });
                        tab.await("controller_watch");
                    }
                }
            });
        }
    }
}
