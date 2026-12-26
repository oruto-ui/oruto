package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Read access to a thread-confined double value.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ReadableDoubleSignal {
    /// Subscribes the current computation and returns the latest value.
    double get();

    /// Returns the latest value without subscribing.
    double peek();
}
