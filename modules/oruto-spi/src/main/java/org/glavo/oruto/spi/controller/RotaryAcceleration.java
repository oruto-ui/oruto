package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Scaling policy applied by {@link RotaryDetentAccumulator} when emitting integer detents.
@NotNullByDefault
public enum RotaryAcceleration {
    /// Strict 1:1 mechanical detents (ideal for focus traversal and discrete selections).
    NONE,
    /// Progressive multiplier scaling fast spins up to the accumulator's configured cap.
    PROGRESSIVE
}
