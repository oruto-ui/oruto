package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Function accepting a primitive {@code float} argument without boxing.
@FunctionalInterface
@NotNullByDefault
public interface FloatFunction<R extends @Nullable Object> {
    /// Applies this function to {@code value}.
    R apply(float value);
}
