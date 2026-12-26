package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Read access to a thread-confined boolean value.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ReadableBooleanSignal {
    /// Subscribes the current computation and returns the latest value.
    boolean get();

    /// Returns the latest value without subscribing.
    boolean peek();
}
