package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Behavior of a {@link Portal} when no active {@link PortalTarget} matches its key in the enclosing scope.
@NotNullByDefault
public enum PortalMissingTargetPolicy {
    /// Keeps projected content mounted and hibernated until a matching target appears.
    HIDE,
    /// Displays projected content inline inside the {@code Portal} until a matching target appears.
    INLINE
}
