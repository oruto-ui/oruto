package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNullByDefault;

/// A writable boolean value owned by its creating thread.
@SuppressWarnings("exports")
@NotNullByDefault
public final class BooleanSignal extends Node implements ReadableBooleanSignal {
    /// Latest value, immediately visible within a batch.
    private boolean value;

    /// Creates a source without publishing a change.
    BooleanSignal(boolean initial) {
        value = initial;
    }

    /// Returns the current value and records this dependency.
    @Override
    public boolean get() {
        read(true);
        return value;
    }

    /// Reads without registering this dependency.
    @Override
    public boolean peek() {
        read(false);
        return value;
    }

    /// Publishes a change only for a distinct value.
    public void set(boolean next) {
        beforeWrite();
        if (value == next) return;
        value = next;
        changed();
    }

    /// Inverts and returns the resulting flag.
    public boolean toggle() {
        boolean next = !peek();
        set(next);
        return next;
    }

    /// Independently typed cache with no writable handle.
    @NotNullByDefault
    static final class Derived extends Computation implements ReadableBooleanSignal {
        /// Tracked computation.
        private final BooleanSupplier supplier;
        /// Valid after the first successful pull.
        private boolean value;

        /// Captures the supplier without evaluating it.
        Derived(BooleanSupplier supplier) {
            this.supplier = Objects.requireNonNull(supplier);
        }

        /// Updates the cache and reports a distinct result.
        @Override
        boolean evaluate() {
            boolean next = supplier.getAsBoolean();
            if (value == next) return false;
            value = next;
            return true;
        }

        /// Pulls and subscribes.
        @Override
        public boolean get() {
            read(true);
            return value;
        }

        /// Pulls without subscribing the caller.
        @Override
        public boolean peek() {
            read(false);
            return value;
        }
    }
}
