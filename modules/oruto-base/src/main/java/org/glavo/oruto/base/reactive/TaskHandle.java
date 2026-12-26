package org.glavo.oruto.base.reactive;

import org.glavo.oruto.base.CancellationToken;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Request identity, worker-visible cancellation token and writer-confined effect lifetime.
@SuppressWarnings("exports")
@NotNullByDefault
public record TaskHandle(long epoch, CancellationToken cancellationToken, EffectScope taskScope) {
    /// Requires a positive epoch and both lifetime handles.
    public TaskHandle {
        if (epoch <= 0) throw new IllegalArgumentException("Nonpositive request epoch");
        Objects.requireNonNull(cancellationToken);
        Objects.requireNonNull(taskScope);
    }
}
