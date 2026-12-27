package org.glavo.oruto.platform.wasm.internal;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java state machine implementing [SystemAppearanceCapability] over a replaceable [Driver].
@NotNullByDefault
public final class WasmAppearanceBinding implements SystemAppearanceCapability, AutoCloseable {
    /// Underlying platform source of appearance snapshots and change notifications.
    @NotNullByDefault
    public interface Driver {
        /// Reads the current appearance, or returns `null` when unavailable.
        @Nullable SystemAppearance readAppearance();

        /// Subscribes to subsequent appearance changes and returns an unsubscribe action.
        Runnable subscribe(Consumer<SystemAppearance> onChange);
    }

    /// Enforces owning-thread access on every entry point.
    private final Runnable checkThread;
    /// Latest deduplicated appearance snapshot.
    private SystemAppearance current;
    /// Detaches DOM media-query listeners on close.
    private Runnable unsubscribe;
    /// Optional application listener.
    private @Nullable Consumer<SystemAppearance> listener;
    /// Prevents notifications after teardown.
    private boolean closed;

    /// Creates a binding backed by browser `matchMedia` queries.
    public static WasmAppearanceBinding browser(Runnable checkThread) {
        return new WasmAppearanceBinding(new WasmAppearanceBrowserDriver(), checkThread);
    }

    /// Creates a binding without additional thread verification for unit tests.
    public WasmAppearanceBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Captures the initial snapshot and subscribes to driver updates.
    public WasmAppearanceBinding(Driver driver, Runnable checkThread) {
        Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
        this.current = Objects.requireNonNullElse(driver.readAppearance(), SystemAppearance.DEFAULT);
        this.unsubscribe = () -> {};
        this.unsubscribe = Objects.requireNonNullElse(driver.subscribe(this::onChanged), () -> {});
    }

    /// Deduplicates identical snapshots before notifying the listener.
    private void onChanged(@Nullable SystemAppearance next) {
        checkThread.run();
        if (closed || next == null || next.equals(current)) return;
        current = next;
        @Nullable var callback = listener;
        if (callback != null) callback.accept(next);
    }

    /// Returns the most recent appearance snapshot.
    @Override public SystemAppearance currentAppearance() {
        checkThread.run();
        return current;
    }

    /// Replaces the change listener unless already closed.
    @Override public void setListener(@Nullable Consumer<SystemAppearance> listener) {
        checkThread.run();
        if (!closed) this.listener = listener;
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
