package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Function producing a primitive {@code float} result without boxing.
@FunctionalInterface
@NotNullByDefault
public interface ToFloatFunction<T extends @Nullable Object> {
    /// Applies this function to {@code value}.
    float applyAsFloat(T value);
}
