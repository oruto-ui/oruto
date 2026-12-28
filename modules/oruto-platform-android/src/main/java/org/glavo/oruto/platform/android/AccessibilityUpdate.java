package org.glavo.oruto.platform.android;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Batched semantic tree update forwarded to the Android accessibility bridge.
@SuppressWarnings("exports")
@NotNullByDefault
public record AccessibilityUpdate(long commitVersion, @Unmodifiable List<Long> changedIds,
                                  @Nullable Long focusedNodeId) {
    /// Snapshots changed node identifiers defensively.
    public AccessibilityUpdate {
        changedIds = List.copyOf(changedIds);
    }
}
