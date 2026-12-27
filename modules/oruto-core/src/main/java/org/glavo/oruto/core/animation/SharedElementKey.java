package org.glavo.oruto.core.animation;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Matches a departing element with an arriving element in the same namespace.
/// Both components must retain stable equality and hash codes throughout a flight.
@SuppressWarnings("exports")
@NotNullByDefault
public record SharedElementKey(Object namespace, Object id) {
    /// Shared by keys created without an explicit namespace.
    private static final Object DEFAULT_NAMESPACE = new Object();

    /// Requires a namespace and an identity within it.
    public SharedElementKey {
        Objects.requireNonNull(namespace);
        Objects.requireNonNull(id);
    }

    /// Creates a key in the default namespace.
    public static SharedElementKey of(String id) {
        return new SharedElementKey(DEFAULT_NAMESPACE, id);
    }

    /// Creates a key scoped to a particular group or route.
    public static SharedElementKey of(Object namespace, Object id) {
        return new SharedElementKey(namespace, id);
    }
}
