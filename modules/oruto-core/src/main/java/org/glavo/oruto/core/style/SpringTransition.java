package org.glavo.oruto.core.style;

import org.glavo.oruto.core.animation.SpringSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// An interruptible physical transition with a rest threshold.
@SuppressWarnings("exports")
@NotNullByDefault
public record SpringTransition(SpringSpec spec) implements TransitionSpec {
    /// Requires physical parameters.
    public SpringTransition {
        Objects.requireNonNull(spec);
    }
}
