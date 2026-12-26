package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Read access to a thread-confined int value.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ReadableIntSignal {
    /// Subscribes the current computation and returns the latest value.
    int get();

    /// Returns the latest value without subscribing.
    int peek();
}
