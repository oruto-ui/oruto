package org.glavo.oruto.core.control;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// An identity token. Names are diagnostic and do not participate in equality.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PartId {
    /// Diagnostic name.
    private final String name;

    /// Allocates a unique part identity.
    private PartId(String name) {
        this.name = Objects.requireNonNull(name);
    }

    /// Creates an independent part identity, even when a name is reused.
    public static PartId of(String name) {
        return new PartId(name);
    }

    /// Diagnostic name for tooling.
    public String name() {
        return name;
    }

    /// Returns the diagnostic name.
    @Override
    public String toString() {
        return name;
    }
}
