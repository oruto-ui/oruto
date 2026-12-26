package org.glavo.oruto.core.focus;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Focus belongs to one widget or to an independently navigable part.
@SuppressWarnings("exports")
@NotNullByDefault
public record FocusTarget(Widget widget, @Nullable PartId partId) {
    /// A whole-widget target has no part.
    public FocusTarget(Widget widget) {
        this(widget, null);
    }

    /// The widget owns the lifetime of the part.
    public FocusTarget {
        Objects.requireNonNull(widget);
    }

    /// Distinct mounts can have equal application-level values.
    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof FocusTarget t && widget == t.widget && partId == t.partId;
    }

    /// Hashes both reference identities.
    @Override
    public int hashCode() {
        return 31 * System.identityHashCode(widget) + System.identityHashCode(partId);
    }
}
