package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@code EffectScope.effect(Consumer)} integration with {@link UIRuntime} deadlines and tickers.
@NotNullByDefault
final class EffectCleanupRuntimeIntegrationTest {
    /// Cancels previous deadlines and removes previous tickers on every re-run and on unmount.
    @Test
    void cancelsDeadlinesAndReplacesTickersAcrossRerunsAndUnmount() {
        var key = Signal.of("first");
        var handles = new ArrayList<DeadlineHandle>();
        var tickerTicks = new ArrayList<String>();
        var fired = new AtomicInteger();

        var widget = new ContainerWidget() {
            @Override
            protected void onMount() {
                mountScope().effect(runScope -> {
                    String current = key.get();
                    handles.add(runtime().deadlines().scheduleAfter(runScope, Duration.ofSeconds(1), fired::incrementAndGet));
                    runtime().addTicker(runScope, new FrameTicker() {
                        @Override public boolean isActive() { return true; }
                        @Override public void tick(long nowNanos) { tickerTicks.add(current); }
                    });
                });
            }
        };

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.setMonotonicClock(() -> 0L);
            ui.mount(widget);
            ui.commitFrame(1_000_000L);

            assertEquals(1, handles.size());
            assertFalse(handles.getFirst().isCancelled());
            assertEquals(1, ui.activeTickers());

            ui.commitFrame(2_000_000L);
            assertEquals(List.of("first"), tickerTicks);

            key.set("second");
            ui.commitFrame(3_000_000L);

            assertEquals(2, handles.size());
            assertTrue(handles.getFirst().isCancelled(), "Previous run's deadline must be cancelled on re-run");
            assertFalse(handles.getLast().isCancelled());
            assertEquals(1, ui.activeTickers(), "Previous run's ticker must be removed on re-run");

            // Frame 3 advances the active ticker before propagate() replaces runScope; frame 4 ticks only "second".
            ui.commitFrame(4_000_000L);
            assertEquals(List.of("first", "first", "second"), tickerTicks);

            ui.unmount();
            ui.commitFrame(5_000_000L);
            assertEquals(0, ui.activeTickers(), "Ticker must be removed on unmount");
            assertTrue(handles.getLast().isCancelled(), "Final run's deadline must be cancelled on unmount");
            assertFalse(ui.dispatchDueDeadlines(5_000_000_000L));
            assertEquals(0, fired.get());
        }
    }
}
