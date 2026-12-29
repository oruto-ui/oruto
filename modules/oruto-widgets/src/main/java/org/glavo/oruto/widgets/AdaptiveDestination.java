package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One keyed navigation item with optional icon and status text.
@NotNullByDefault
public record AdaptiveDestination(String id, String label, @Nullable StandardIcon icon,
                                  @Nullable String badgeText, boolean enabled) {
    /// Requires a stable identifier and an accessible name.
    public AdaptiveDestination {
        Objects.requireNonNull(id);
        Objects.requireNonNull(label);
    }

    /// Creates an enabled item without a badge.
    public static AdaptiveDestination of(String id, String label, @Nullable StandardIcon icon) {
        return new AdaptiveDestination(id, label, icon, null, true);
    }
}
