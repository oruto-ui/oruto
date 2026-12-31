package org.glavo.oruto.platform.wasm.internal;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.PlatformBehaviorCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java [PlatformBehaviorCapability] backed by a replaceable [Driver].
@NotNullByDefault
public final class WasmPlatformBehaviorBinding implements PlatformBehaviorCapability, AutoCloseable {
    /// Underlying platform source of the browser OS behavior snapshot.
    @NotNullByDefault
    public interface Driver {
        /// Reads the current platform behavior, or returns `null` when unavailable.
        @Nullable PlatformBehavior readBehavior();
    }

    /// Enforces owning-thread access on every entry point.
    private final Runnable checkThread;
    /// Resolved immutable platform behavior snapshot.
    private final PlatformBehavior current;
    /// Optional change listener (browser host OS does not change in place).
    private @Nullable Consumer<PlatformBehavior> listener;
    /// Prevents storing listeners after teardown.
    private boolean closed;

    /// Creates a binding backed by browser `navigator` platform detection.
    public static WasmPlatformBehaviorBinding browser(Runnable checkThread) {
        return new WasmPlatformBehaviorBinding(new WasmPlatformBehaviorBrowserDriver(), checkThread);
    }

    /// Creates a binding without additional thread verification for unit tests.
    public WasmPlatformBehaviorBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Captures the initial browser OS behavior snapshot.
    public WasmPlatformBehaviorBinding(Driver driver, Runnable checkThread) {
        Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
        this.current = Objects.requireNonNullElse(driver.readBehavior(), PlatformBehavior.WEB);
    }

    /// Returns the resolved browser platform behavior snapshot.
    @Override public PlatformBehavior currentBehavior() {
        checkThread.run();
        return current;
    }

    /// Stores or clears the platform-thread change observer unless closed.
    @Override public void setListener(@Nullable Consumer<PlatformBehavior> listener) {
        checkThread.run();
        if (!closed) this.listener = listener;
    }

    /// Clears the listener idempotently.
    @Override public void close() {
        checkThread.run();
        closed = true;
        listener = null;
    }
}
