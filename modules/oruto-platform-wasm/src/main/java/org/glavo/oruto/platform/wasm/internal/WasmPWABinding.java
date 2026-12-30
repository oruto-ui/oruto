package org.glavo.oruto.platform.wasm.internal;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.platform.wasm.WasmPWACapability;
import org.glavo.oruto.platform.wasm.WasmPWAState;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java state machine backing [WasmPWACapability] on top of a replaceable [Driver].
@NotNullByDefault
public final class WasmPWABinding implements WasmPWACapability, AutoCloseable {
    /// Underlying platform bridge supplying PWA state and actions.
    @NotNullByDefault
    public interface Driver {
        /// Reads the current snapshot, or returns `null` when unavailable.
        @Nullable WasmPWAState readState();

        /// Subscribes to state updates and returns a cancellation action.
        Runnable subscribe(Consumer<WasmPWAState> onChange);

        /// Triggers the deferred install prompt and reports the user's choice.
        void promptInstall(Consumer<Boolean> outcome);

        /// Requests activation of a waiting Service Worker update.
        void applyUpdate();
    }

    /// Platform adapter owned by this binding.
    private final Driver driver;
    /// Enforces owning-thread access on every entry point.
    private final Runnable checkThread;
    /// Latest deduplicated snapshot.
    private WasmPWAState current;
    /// Detaches the driver subscription on close.
    private Runnable unsubscribe;
    /// Optional application callback notified on snapshot changes.
    private @Nullable Consumer<WasmPWAState> listener;
    /// Prevents callbacks and actions after teardown.
    private boolean closed;

    /// Creates a binding backed by `window.__orutoPwa` in GraalVM Web Image.
    public static WasmPWABinding browser(Runnable checkThread) {
        return new WasmPWABinding(new WasmPWABrowserDriver(), checkThread);
    }

    /// Creates a binding without additional thread verification for unit tests.
    public WasmPWABinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Reads the initial snapshot and attaches to driver change notifications.
    public WasmPWABinding(Driver driver, Runnable checkThread) {
        this.driver = Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
        this.current = Objects.requireNonNullElse(driver.readState(), WasmPWAState.DEFAULT);
        this.unsubscribe = () -> {};
        this.unsubscribe = Objects.requireNonNullElse(driver.subscribe(this::onStateChanged), () -> {});
    }

    /// Deduplicates unchanged snapshots before updating state and invoking the listener.
    private void onStateChanged(@Nullable WasmPWAState next) {
        checkThread.run();
        if (closed || next == null || next.equals(current)) return;
        current = next;
        @Nullable var callback = listener;
        if (callback != null) callback.accept(next);
    }

    /// Returns the latest known lifecycle state.
    @Override public WasmPWAState state() {
        checkThread.run();
        return current;
    }

    /// Replaces the state-change listener unless already closed.
    @Override public void setListener(@Nullable Consumer<WasmPWAState> listener) {
        checkThread.run();
        if (!closed) this.listener = listener;
    }

    /// Invokes the install prompt when available, guaranteeing at most one outcome callback.
    @Override public void promptInstall(Consumer<Boolean> outcome) {
        checkThread.run();
        Objects.requireNonNull(outcome, "outcome");
        if (closed || !current.installAvailable()) {
            outcome.accept(Boolean.FALSE);
            return;
        }
        boolean[] delivered = {false};
        driver.promptInstall(accepted -> {
            checkThread.run();
            if (closed || delivered[0]) return;
            delivered[0] = true;
            outcome.accept(Boolean.TRUE.equals(accepted));
        });
    }

    /// Requests activation of a waiting Service Worker update if one is ready.
    @Override public void applyUpdate() {
        checkThread.run();
        if (closed || !current.updateAvailable()) return;
        driver.applyUpdate();
    }

    /// Clears the listener and detaches from the driver idempotently.
    @Override public void close() {
        checkThread.run();
        if (closed) return;
        closed = true;
        listener = null;
        var detach = unsubscribe;
        unsubscribe = () -> {};
        detach.run();
    }
}
