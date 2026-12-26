package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Receives source publications on the writer thread. Implementations must not mutate the graph.
@SuppressWarnings("exports")
@FunctionalInterface
@NotNullByDefault
public interface ReactiveObserver {
    /// Reports the writer-local identity, source revision and newly invalidated direct subscribers.
    void onSignalPublished(long sourceId, @Nullable String label, long revision, int affectedObservers);
}
