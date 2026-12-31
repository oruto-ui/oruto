package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable subscription shared by one source and one computation.
@NotNullByDefault
final class Dependency {
    /// Signal being read.
    final Node source;
    /// Consumer of this value.
    final Computation observer;
    /// Source version observed during evaluation.
    long version;
    /// Intrusive links in the source's subscriber list.
    @Nullable Dependency previous, next;
    /// Intrusive links in the observer's read-order dependency list.
    @Nullable Dependency prevDep, nextDep;
    /// Prior {@link Node#activeLink} restored when the owning evaluation exits.
    @Nullable Dependency prevActiveLink;

    /// Starts detached until the consuming node has a live observer.
    Dependency(Node source, Computation observer) {
        this.source = source;
        this.observer = observer;
    }

    /// The first subscriber activates the entire upstream path.
    void connect() {
        next = source.first;
        if (next != null) next.previous = this;
        source.first = this;
        if (next == null && source instanceof Computation computed) computed.watch(true);
    }

    /// Unlinks in constant time and drops upstream subscriptions at the last observer.
    void disconnect() {
        if (previous == null) source.first = next;
        else previous.next = next;
        if (next != null) next.previous = previous;
        next = previous = null;
        if (source.first == null && source instanceof Computation computed) computed.watch(false);
    }
}
