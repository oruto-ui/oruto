package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.NotNullByDefault;

/// A writable long value owned by its creating thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class LongSignal extends Node implements ReadableLongSignal {
    /// Latest value, immediately visible within a batch.
    private long value;

    /// Creates a source without publishing a change.
    LongSignal(long initial) {
        value = initial;
    }

    /// Returns the current value and records this dependency.
    @Override
    public long get() {
        read(true);
        return value;
    }

    /// Reads without registering this dependency.
    @Override
    public long peek() {
        read(false);
        return value;
    }

    /// Publishes a change only for a distinct value.
    public void set(long next) {
        beforeWrite();
        if (value == next) return;
        value = next;
        changed();
    }

    /// Adds one and returns the sum.
    public long inc() {
        return add(1);
    }

    /// Subtracts one and returns the difference.
    public long dec() {
        return add(-1);
    }

    /// Adds a delta and returns the sum without subscribing.
    public long add(long delta) {
        long next = peek() + delta;
        set(next);
        return next;
    }

    /// Independently typed cache with no writable handle.
    @NotNullByDefault
    static final class Derived extends Computation implements ReadableLongSignal {
        /// Tracked computation.
        private final LongSupplier supplier;
        /// Valid after the first successful pull.
        private long value;

        /// Captures the supplier without evaluating it.
        Derived(LongSupplier supplier) {
            this.supplier = Objects.requireNonNull(supplier);
        }

        /// Updates the cache and reports a distinct result.
        @Override
        boolean evaluate() {
            long next = supplier.getAsLong();
            if (value == next) return false;
            value = next;
            return true;
        }

        /// Pulls and subscribes.
        @Override
        public long get() {
            read(true);
            return value;
        }

        /// Pulls without subscribing the caller.
        @Override
        public long peek() {
            read(false);
            return value;
        }
    }
}
