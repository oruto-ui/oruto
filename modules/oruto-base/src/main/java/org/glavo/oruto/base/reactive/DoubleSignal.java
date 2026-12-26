package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.DoubleSupplier;
import org.jetbrains.annotations.NotNullByDefault;

/// A writable double value owned by its creating thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DoubleSignal extends Node implements ReadableDoubleSignal {
    /// Latest value, immediately visible within a batch.
    private double value;

    /// Creates a source without publishing a change.
    DoubleSignal(double initial) {
        value = initial;
    }

    /// Returns the current value and records this dependency.
    @Override
    public double get() {
        read(true);
        return value;
    }

    /// Reads without registering this dependency.
    @Override
    public double peek() {
        read(false);
        return value;
    }

    /// Publishes a change only for a distinct value.
    public void set(double next) {
        beforeWrite();
        if (Double.compare(value, next) == 0) return;
        value = next;
        changed();
    }

    /// Adds one and returns the sum.
    public double inc() {
        return add(1);
    }

    /// Subtracts one and returns the difference.
    public double dec() {
        return add(-1);
    }

    /// Adds a delta and returns the sum without subscribing.
    public double add(double delta) {
        double next = peek() + delta;
        set(next);
        return next;
    }

    /// Independently typed cache with no writable handle.
    @NotNullByDefault
    static final class Derived extends Computation implements ReadableDoubleSignal {
        /// Tracked computation.
        private final DoubleSupplier supplier;
        /// Valid after the first successful pull.
        private double value;

        /// Captures the supplier without evaluating it.
        Derived(DoubleSupplier supplier) {
            this.supplier = Objects.requireNonNull(supplier);
        }

        /// Updates the cache and reports a distinct result.
        @Override
        boolean evaluate() {
            double next = supplier.getAsDouble();
            if (Double.compare(value, next) == 0) return false;
            value = next;
            return true;
        }

        /// Pulls and subscribes.
        @Override
        public double get() {
            read(true);
            return value;
        }

        /// Pulls without subscribing the caller.
        @Override
        public double peek() {
            read(false);
            return value;
        }
    }
}
