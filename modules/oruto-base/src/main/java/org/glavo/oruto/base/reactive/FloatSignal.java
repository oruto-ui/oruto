package org.glavo.oruto.base.reactive;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A writable float value owned by its creating thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FloatSignal extends Node implements ReadableFloatSignal {
    /// Latest value, immediately visible within a batch.
    private float value;

    /// Creates a source without publishing a change.
    FloatSignal(float initial) {
        value = initial;
    }

    /// Returns the current value and records this dependency.
    @Override
    public float get() {
        read(true);
        return value;
    }

    /// Reads without registering this dependency.
    @Override
    public float peek() {
        read(false);
        return value;
    }

    /// Publishes a change only for a distinct value.
    public void set(float next) {
        beforeWrite();
        if (Float.compare(value, next) == 0) return;
        value = next;
        changed();
    }

    /// Adds one and returns the sum.
    public float inc() {
        return add(1);
    }

    /// Subtracts one and returns the difference.
    public float dec() {
        return add(-1);
    }

    /// Adds a delta and returns the sum without subscribing.
    public float add(float delta) {
        float next = peek() + delta;
        set(next);
        return next;
    }

    /// Independently typed cache with no writable handle.
    @NotNullByDefault
    static final class Derived extends Computation implements ReadableFloatSignal {
        /// Tracked computation.
        private final FloatSupplier supplier;
        /// Valid after the first successful pull.
        private float value;

        /// Captures the supplier without evaluating it.
        Derived(FloatSupplier supplier) {
            this.supplier = Objects.requireNonNull(supplier);
        }

        /// Updates the cache and reports a distinct result.
        @Override
        boolean evaluate() {
            float next = supplier.getAsFloat();
            if (Float.compare(value, next) == 0) return false;
            value = next;
            return true;
        }

        /// Pulls and subscribes.
        @Override
        public float get() {
            read(true);
            return value;
        }

        /// Pulls without subscribing the caller.
        @Override
        public float peek() {
            read(false);
            return value;
        }
    }
}
