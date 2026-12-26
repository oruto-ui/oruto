package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// A computation attempted to read itself or an effect fed its own invalidation loop.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ReactiveCycleException extends IllegalStateException {
    /// Reports a cycle in the current graph.
    public ReactiveCycleException() {
        super("Reactive dependency cycle");
    }
}
