package org.glavo.oruto.core.dnd;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Typed identity token for entries inside a {@link DragPayload}.
/// Equality is reference-based so unrelated keys sharing a diagnostic name never collide.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DragDataKey<T> {
    /// Human-readable label for debugging and diagnostics.
    private final String name;

    /// Creates a unique identity token with the given diagnostic name.
    private DragDataKey(String name) {
        this.name = Objects.requireNonNull(name, "name");
    }

    /// Allocates a new typed payload key.
    public static <T> DragDataKey<T> of(String name) {
        return new DragDataKey<>(name);
    }

    /// Returns the diagnostic name supplied when this key was created.
    public String name() {
        return name;
    }

    /// Formats this key using its diagnostic name.
    @Override
    public String toString() {
        return "DragDataKey[" + name + "]";
    }
}
