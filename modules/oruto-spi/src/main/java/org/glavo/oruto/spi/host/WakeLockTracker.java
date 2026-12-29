package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.Nullable;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Serializes effective inhibition changes across independent leases.
/// Display inhibition also prevents idle system sleep.
@NotNullByDefault
public final class WakeLockTracker implements WakeLockCapability {
    /// Effective display and system state receiver.
    private final BiConsumer<Boolean, Boolean> apply;
    /// Optional native thread dispatcher.
    private final @Nullable HostEventLoop loop;
    /// Last native policy, including queued transitions.
    private int applied;
    /// Number of active display requests.
    private int displays;
    /// Number of system-only requests.
    private int systems;
    /// Revokes outstanding handles in constant time.
    private boolean shutdown;

    /// Receives only effective transitions.
    public WakeLockTracker(BiConsumer<Boolean, Boolean> apply) { this(null, apply); }

    /// Marshals effective changes to the platform thread. Release all on that thread before teardown.
    public WakeLockTracker(@Nullable HostEventLoop loop, BiConsumer<Boolean, Boolean> apply) {
        this.loop = loop;
        this.apply = Objects.requireNonNull(apply);
    }

    /// Reads the latest counts so stale posted requests cannot reactivate a closed host.
    private synchronized void sync() {
        int next = displays > 0 ? 2 : systems > 0 ? 1 : 0;
        if (next == applied) return;
        apply.accept(next == 2, next != 0);
        applied = next;
    }

    /// Creates a lease unless the host has shut down.
    @Override public synchronized WakeLockHandle acquire(WakeLockKind kind, String reason) {
        Objects.requireNonNull(kind);
        if (reason.isBlank()) throw new IllegalArgumentException("Blank wake lock reason");
        if (shutdown) throw new IllegalStateException("Wake lock tracker closed");
        change(kind, 1);
        return new Lease(kind, reason);
    }

    /// Whether display blanking is inhibited.
    public synchronized boolean isDisplayAwakeInhibited() { return displays > 0; }

    /// Whether idle sleep is inhibited.
    public synchronized boolean isSystemSleepInhibited() { return displays > 0 || systems > 0; }

    /// Adjusts a count and reports upgrades and downgrades in order.
    private void change(WakeLockKind kind, int delta) {
        boolean display = displays > 0, system = displays > 0 || systems > 0;
        if (kind == WakeLockKind.DISPLAY) displays += delta;
        else systems += delta;
        if (display != (displays > 0) || system != (displays > 0 || systems > 0)) {
            try {
                if (loop == null || loop.isPlatformThread()) sync();
                else loop.post(this::sync);
            } catch (RuntimeException | Error failure) {
                if (kind == WakeLockKind.DISPLAY) displays -= delta;
                else systems -= delta;
                throw failure;
            }
        }
    }

    /// Permanently closes the tracker and revokes all outstanding leases.
    public synchronized void releaseAll() {
        if (shutdown) return;
        shutdown = true;
        displays = systems = 0;
        sync();
    }

    /// One independently releasable request.
    @NotNullByDefault
    private final class Lease implements WakeLockHandle {
        /// Requested scope.
        private final WakeLockKind kind;
        /// Caller-supplied reason.
        private final String reason;
        /// Protected by the enclosing tracker.
        private boolean released;

        /// Captures immutable request details.
        Lease(WakeLockKind kind, String reason) { this.kind = kind; this.reason = reason; }
        /// Requested scope.
        @Override public WakeLockKind kind() { return kind; }
        /// Original reason.
        @Override public String reason() { return reason; }
        /// Includes host shutdown.
        @Override public boolean isActive() {
            synchronized (WakeLockTracker.this) { return !released && !shutdown; }
        }
        /// Decrements at most once.
        @Override public void close() {
            synchronized (WakeLockTracker.this) {
                if (released || shutdown) return;
                change(kind, -1);
                released = true;
            }
        }
    }
}
