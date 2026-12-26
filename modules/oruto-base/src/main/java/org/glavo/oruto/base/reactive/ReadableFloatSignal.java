package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Read access to a thread-confined float value.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ReadableFloatSignal {
    /// Subscribes the current computation and returns the latest value.
    float get();

    /// Returns the latest value without subscribing.
    float peek();
}
