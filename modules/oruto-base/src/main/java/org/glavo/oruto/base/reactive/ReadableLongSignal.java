package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Read access to a thread-confined long value.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ReadableLongSignal {
    /// Subscribes the current computation and returns the latest value.
    long get();

    /// Returns the latest value without subscribing.
    long peek();
}
