package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Computes a primitive float.
@FunctionalInterface
@NotNullByDefault
public interface FloatSupplier {
    /// Supplies the current value.
    float getAsFloat();
}
