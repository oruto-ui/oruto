package org.glavo.oruto.spi.a11y;

import org.glavo.oruto.base.geometry.Rect;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, redacted view of one accessible element.
@SuppressWarnings("exports")
@NotNullByDefault
public record A11yNodeSnapshot(long id, A11yRole role, String name, @Nullable String value,
                               Rect logicalBounds, int flags, @Unmodifiable List<Long> childIds,
                               @Nullable Double valueMin, @Nullable Double valueMax, @Nullable Double valueNow) {
    /// Prevents disclosure even when a producer supplied sensitive text.
    public A11yNodeSnapshot {
        Objects.requireNonNull(role);
        Objects.requireNonNull(name);
        Objects.requireNonNull(logicalBounds);
        childIds = List.copyOf(childIds);
        if ((flags & (A11yFlag.PASSWORD.mask() | A11yFlag.SENSITIVE.mask())) != 0) value = null;
    }
}
