package org.glavo.oruto.base;

import org.jetbrains.annotations.NotNullByDefault;

/// Signals cooperative cancellation.
@SuppressWarnings("exports")
@NotNullByDefault
public final class OperationCancelledException extends RuntimeException {
    /// Creates a cancellation signal.
    public OperationCancelledException() {
        super("Operation cancelled");
    }
}
