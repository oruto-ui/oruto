package org.glavo.oruto.widgets;

import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.base.CancellationToken;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Asynchronous field validator producing {@code null} when valid or an error message otherwise.
/// Implementations should observe {@code token} so superseded checks abort promptly.
@FunctionalInterface
@NotNullByDefault
public interface AsyncFieldValidator<T> {
    /// Starts validation of {@code value} under cooperative cancellation {@code token}.
    CompletableFuture<@Nullable String> validate(T value, CancellationToken token);
}
