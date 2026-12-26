package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read access to a thread-confined reference value.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ReadableSignal<T extends @Nullable Object> {
    /// Subscribes the current computation and returns the latest value.
    T get();

    /// Returns the latest value without subscribing.
    T peek();
}
