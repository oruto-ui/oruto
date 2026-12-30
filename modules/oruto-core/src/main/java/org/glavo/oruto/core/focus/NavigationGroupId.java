package org.glavo.oruto.core.focus;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable identifier for a declarative navigation group that can be independently driven by an
/// input device or gamepad channel.
@NotNullByDefault
public record NavigationGroupId(String id) {
    /// Rejects null or blank identifiers.
    public NavigationGroupId {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) throw new IllegalArgumentException("Navigation group id must not be blank");
    }

    /// Creates a navigation group identifier.
    public static NavigationGroupId of(String id) {
        return new NavigationGroupId(id);
    }
}
