package org.glavo.oruto.platform.wasm.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.platform.wasm.WasmPlatformHost;
import org.glavo.oruto.platform.wasm.WasmPWACapability;
import org.glavo.oruto.platform.wasm.WasmPWADisplayMode;
import org.glavo.oruto.platform.wasm.WasmPWAState;
import org.glavo.oruto.platform.wasm.internal.WasmPWABinding;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for the pure-Java [WasmPWABinding] state machine and host integration.
@NotNullByDefault
final class WasmPWACapabilityTest {
    /// Scriptable test driver standing in for `window.__orutoPwa`.
    @NotNullByDefault
    private static final class FakeDriver implements WasmPWABinding.Driver {
        /// Initial snapshot returned to the binding.
        @Nullable WasmPWAState initial;
        /// Registered change callback.
        @Nullable Consumer<WasmPWAState> subscriber;
        /// Pending install prompt callback.
        @Nullable Consumer<Boolean> pendingOutcome;
        /// Number of driver install invocations.
        int promptCalls;
        /// Number of driver update invocations.
        int updateCalls;
        /// Number of unsubscribe calls.
        int unsubscribeCalls;

        /// Returns the configured initial snapshot, possibly null.
        @Override public @Nullable WasmPWAState readState() { return initial; }

        /// Captures the listener and returns a counting detach callback.
        @Override public Runnable subscribe(Consumer<WasmPWAState> onChange) {
            subscriber = onChange;
            return () -> unsubscribeCalls++;
        }

        /// Records an install request for manual completion.
        @Override public void promptInstall(Consumer<Boolean> outcome) {
            promptCalls++;
            pendingOutcome = outcome;
        }

        /// Counts Service Worker activation requests.
        @Override public void applyUpdate() {
            updateCalls++;
        }

        /// Delivers a state snapshot as if fired by the browser.
        void emit(WasmPWAState state) {
            if (subscriber != null) subscriber.accept(state);
        }
    }

    /// Null initial snapshots fall back cleanly to [WasmPWAState#DEFAULT].
    @Test void defaultsWhenDriverReturnsNull() {
        var driver = new FakeDriver();
        try (var binding = new WasmPWABinding(driver)) {
            assertEquals(WasmPWAState.DEFAULT, binding.state());
            assertEquals(WasmPWADisplayMode.BROWSER, binding.state().displayMode());
            assertFalse(binding.state().installAvailable());
            assertFalse(binding.state().updateAvailable());
            assertFalse(binding.state().offline());
        }
        assertEquals(1, driver.unsubscribeCalls);
    }

    /// Identical snapshots are deduplicated while distinct transitions notify listeners in order.
    @Test void updatesDeduplicateIdenticalSnapshots() {
        var driver = new FakeDriver();
        driver.initial = new WasmPWAState(WasmPWADisplayMode.BROWSER, false, false, false);
        var events = new ArrayList<WasmPWAState>();
        try (var binding = new WasmPWABinding(driver)) {
            binding.setListener(events::add);
            driver.emit(new WasmPWAState(WasmPWADisplayMode.BROWSER, false, false, false));
            var installable = new WasmPWAState(WasmPWADisplayMode.STANDALONE, true, false, false);
            var updating = new WasmPWAState(WasmPWADisplayMode.STANDALONE, true, true, true);
            driver.emit(installable);
            driver.emit(installable);
            driver.emit(updating);
            assertEquals(List.of(installable, updating), events);
            assertEquals(updating, binding.state());
        }
    }

    /// Install prompting handles unavailable, accepted, dismissed, duplicate, and closed states safely.
    @Test void promptInstallLifecycle() {
        var driver = new FakeDriver();
        var outcomes = new ArrayList<Boolean>();
        var binding = new WasmPWABinding(driver);
        binding.promptInstall(outcomes::add);
        assertEquals(List.of(false), outcomes);
        assertEquals(0, driver.promptCalls);

        driver.emit(new WasmPWAState(WasmPWADisplayMode.BROWSER, true, false, false));
        binding.promptInstall(outcomes::add);
        assertEquals(1, driver.promptCalls);
        assertNotNull(driver.pendingOutcome);
        driver.pendingOutcome.accept(true);
        driver.pendingOutcome.accept(false);
        assertEquals(List.of(false, true), outcomes);

        binding.promptInstall(outcomes::add);
        assertEquals(2, driver.promptCalls);
        assertNotNull(driver.pendingOutcome);
        driver.pendingOutcome.accept(false);
        assertEquals(List.of(false, true, false), outcomes);

        binding.promptInstall(outcomes::add);
        var lateCallback = driver.pendingOutcome;
        binding.close();
        lateCallback.accept(true);
        binding.promptInstall(outcomes::add);
        assertEquals(List.of(false, true, false, false), outcomes);
    }

    /// `applyUpdate` runs only when an update is waiting and the binding is still open.
    @Test void applyUpdateRequiresAvailableUpdateAndOpenBinding() {
        var driver = new FakeDriver();
        var binding = new WasmPWABinding(driver);
        binding.applyUpdate();
        assertEquals(0, driver.updateCalls);

        driver.emit(new WasmPWAState(WasmPWADisplayMode.WINDOW_CONTROLS_OVERLAY, false, true, false));
        binding.applyUpdate();
        assertEquals(1, driver.updateCalls);

        binding.close();
        binding.close();
        binding.applyUpdate();
        assertEquals(1, driver.updateCalls);
        assertEquals(1, driver.unsubscribeCalls);
    }

    /// `WasmPlatformHost` exposes a bound capability and closes `WasmPWABinding` during teardown.
    @Test void hostQueryAndCloseDetachesBinding() {
        var driver = new FakeDriver();
        var binding = new WasmPWABinding(driver);
        var host = new WasmPlatformHost(System::nanoTime, _ -> {},
                (id, width, height, stride, bgra, pixels, damage) -> {});
        assertNull(host.queryCapability(WasmPWACapability.class));
        host.bindPWA(binding);
        assertSame(binding, host.queryCapability(WasmPWACapability.class));

        var seen = new ArrayList<WasmPWAState>();
        binding.setListener(seen::add);
        host.close();

        assertNull(host.queryCapability(WasmPWACapability.class));
        assertEquals(1, driver.unsubscribeCalls);
        driver.emit(new WasmPWAState(WasmPWADisplayMode.FULLSCREEN, true, true, true));
        assertTrue(seen.isEmpty());
        assertThrows(IllegalStateException.class, () -> host.bindPWA(binding));
    }
}
