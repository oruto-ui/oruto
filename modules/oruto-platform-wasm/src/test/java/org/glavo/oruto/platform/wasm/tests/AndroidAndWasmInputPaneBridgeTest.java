package org.glavo.oruto.platform.wasm.tests;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.wasm.internal.WasmActivationBinding;
import org.glavo.oruto.platform.wasm.internal.WasmInputPaneBinding;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.surface.InputPaneGeometry;
import org.glavo.oruto.spi.surface.InputPaneState;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests Wasm `window.visualViewport` input-pane translation and URL/visibility activation binding.
@NotNullByDefault
final class AndroidAndWasmInputPaneBridgeTest {
    /// Verifies visualViewport resize/scroll translates to logical occludedRect and suppresses jitter below threshold.
    @Test
    void translatesVisualViewportGeometry() {
        var holder = new @Nullable Consumer[1];
        var driver = new WasmInputPaneBinding.Driver() {
            @Override public WasmInputPaneBinding.ViewportSnapshot read() {
                return new WasmInputPaneBinding.ViewportSnapshot(390f, 844f, 390f, 844f, 0f, 0f);
            }
            @Override public Runnable subscribe(Consumer<WasmInputPaneBinding.ViewportSnapshot> onChange) {
                holder[0] = onChange;
                return () -> holder[0] = null;
            }
        };
        try (var binding = new WasmInputPaneBinding(driver)) {
            assertEquals(InputPaneGeometry.CLOSED, binding.geometry());
            var updates = new ArrayList<InputPaneGeometry>();
            binding.setListener(updates::add);

            @SuppressWarnings("unchecked")
            var emit = (Consumer<WasmInputPaneBinding.ViewportSnapshot>) holder[0];
            assertNotNull(emit);

            // Small toolbar jitter (< 80px) stays CLOSED.
            emit.accept(new WasmInputPaneBinding.ViewportSnapshot(390f, 844f, 390f, 810f, 0f, 0f));
            assertEquals(InputPaneState.CLOSED, binding.geometry().state());
            assertTrue(updates.isEmpty());

            // Virtual keyboard shrinks visualViewport height by 300px.
            emit.accept(new WasmInputPaneBinding.ViewportSnapshot(390f, 844f, 390f, 544f, 0f, 0f));
            assertEquals(new InputPaneGeometry(InputPaneState.OPEN, new Rect(0f, 544f, 390f, 300f), false),
                    binding.geometry());
            assertEquals(1, updates.size());

            // Dismissing keyboard restores CLOSED.
            emit.accept(new WasmInputPaneBinding.ViewportSnapshot(390f, 844f, 390f, 844f, 0f, 0f));
            assertEquals(InputPaneGeometry.CLOSED, binding.geometry());
            assertEquals(2, updates.size());
        }
    }

    /// Verifies WasmActivationBinding drains initial window.location URI and forwards hashchange/visibilitychange.
    @Test
    void forwardsInitialLocationHashchangeAndVisibility() {
        var uriCb = new @Nullable Consumer[1];
        var visCb = new @Nullable Consumer[1];
        var driver = new WasmActivationBinding.Driver() {
            @Override public String currentLocation() { return "https://example.app/#/home"; }
            @Override public boolean isVisible() { return true; }
            @Override public Runnable subscribe(Consumer<String> onURI, Consumer<Boolean> onVisibility) {
                uriCb[0] = onURI;
                visCb[0] = onVisibility;
                return () -> { uriCb[0] = null; visCb[0] = null; };
            }
        };
        try (var binding = new WasmActivationBinding(driver)) {
            var events = new ArrayList<AppActivationEvent>();
            binding.setListener(events::add);
            assertEquals(2, events.size());
            assertInstanceOf(AppActivationEvent.Foreground.class, events.get(0));
            assertEquals(new AppActivationEvent.OpenURI(URI.create("https://example.app/#/home")), events.get(1));

            @SuppressWarnings("unchecked")
            var onURI = (Consumer<String>) uriCb[0];
            @SuppressWarnings("unchecked")
            var onVis = (Consumer<Boolean>) visCb[0];
            assertNotNull(onURI);
            assertNotNull(onVis);

            onURI.accept("https://example.app/#/settings");
            onVis.accept(false);
            onVis.accept(false); // deduplicated
            onVis.accept(true);

            assertEquals(5, events.size());
            assertEquals(new AppActivationEvent.OpenURI(URI.create("https://example.app/#/settings")), events.get(2));
            assertInstanceOf(AppActivationEvent.Background.class, events.get(3));
            assertInstanceOf(AppActivationEvent.Foreground.class, events.get(4));
        }
    }
}
