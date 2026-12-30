package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Identity-based key for a typed contextual value attached along the active focus chain.
@NotNullByDefault
public final class FocusedValueKey<T> {
    /// Optional diagnostic name shown in {@link #toString()}.
    private final @Nullable String name;

    /// Creates an identity-distinct key with an optional label.
    private FocusedValueKey(@Nullable String name) {
        this.name = name;
    }

    /// Creates an unlabeled key distinguished strictly by object identity.
    public static <T> FocusedValueKey<T> of() {
        return new FocusedValueKey<>(null);
    }

    /// Creates a key with a diagnostic label, still distinguished strictly by object identity.
    public static <T> FocusedValueKey<T> of(String name) {
        return new FocusedValueKey<>(name);
    }

    /// Returns the diagnostic name when provided, or {@code null} if unlabeled.
    public @Nullable String name() {
        return name;
    }

    /// Formats this key using its diagnostic name when present.
    @Override
    public String toString() {
        return name == null ? super.toString() : "FocusedValueKey[" + name + "]";
    }
}
