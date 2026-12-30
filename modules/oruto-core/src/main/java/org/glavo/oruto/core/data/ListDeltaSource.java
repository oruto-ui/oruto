package org.glavo.oruto.core.data;

import java.util.List;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Read-only source of revisioned immutable list snapshots and incremental {@link ListDelta} edits.
@NotNullByDefault
public interface ListDeltaSource<T> {
    /// Emits O(1)-compared revisioned {@link ListDelta} transitions.
    ReadableSignal<ListDelta<T>> deltaSignal();

    /// Compatibility view exposing the latest immutable snapshot for snapshot-only consumers.
    ReadableSignal<@Unmodifiable List<T>> itemsSignal();

    /// Returns the current monotonic revision without subscribing.
    long revision();

    /// Returns the current immutable snapshot without subscribing.
    @Unmodifiable List<T> snapshot();
}
