package org.glavo.oruto.core.animation;

import org.glavo.oruto.core.style.TransitionSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Configures a shared element, optionally elevating it above enclosing clips during flight.
/// A null transition inherits transaction timing or falls back to a smooth spring.
@SuppressWarnings("exports")
@NotNullByDefault
public record SharedElementSpec(SharedElementKey key, @Nullable TransitionSpec transition,
                                SharedElementMode mode, boolean elevateDuringFlight) {
    /// Requires a matching key and transfer mode.
    public SharedElementSpec {
        Objects.requireNonNull(key);
        Objects.requireNonNull(mode);
    }
}
