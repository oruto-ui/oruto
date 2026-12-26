package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.IntSupplier;
import org.jetbrains.annotations.NotNullByDefault;

/// A writable int value owned by its creating thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class IntSignal extends Node implements ReadableIntSignal {
    /// Latest value, immediately visible within a batch.
    private int value;

    /// Creates a source without publishing a change.
    IntSignal(int initial) {
        value = initial;
    }

    /// Returns the current value and records this dependency.
    @Override
    public int get() {
        read(true);
        return value;
    }

    /// Reads without registering this dependency.
    @Override
    public int peek() {
        read(false);
        return value;
    }

    /// Publishes a change only for a distinct value.
    public void set(int next) {
        beforeWrite();
        if (value == next) return;
        value = next;
        changed();
    }

    /// Adds one and returns the sum.
    public int inc() {
        return add(1);
    }

    /// Subtracts one and returns the difference.
    public int dec() {
        return add(-1);
    }

    /// Adds a delta and returns the sum without subscribing.
    public int add(int delta) {
        int next = peek() + delta;
        set(next);
        return next;
    }

    /// Independently typed cache with no writable handle.
    @NotNullByDefault
    static final class Derived extends Computation implements ReadableIntSignal {
        /// Tracked computation.
        private final IntSupplier supplier;
        /// Valid after the first successful pull.
        private int value;

        /// Captures the supplier without evaluating it.
        Derived(IntSupplier supplier) {
            this.supplier = Objects.requireNonNull(supplier);
        }

        /// Updates the cache and reports a distinct result.
        @Override
        boolean evaluate() {
            int next = supplier.getAsInt();
            if (value == next) return false;
            value = next;
            return true;
        }

        /// Pulls and subscribes.
        @Override
        public int get() {
            read(true);
            return value;
        }

        /// Pulls without subscribing the caller.
        @Override
        public int peek() {
            read(false);
            return value;
        }
    }
}
