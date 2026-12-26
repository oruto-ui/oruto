package org.glavo.oruto.spi.a11y;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Optional platform accessibility adapter.
@SuppressWarnings("exports")
@NotNullByDefault
public interface AccessibilityCapability {
    /// Replaces or detaches the semantic source.
    void setHandler(@Nullable AccessibilityBridgeHandler handler);

    /// Publishes changes after a successful commit.
    void notifyTreeUpdated(long commitVersion, @Unmodifiable List<Long> changedIds, @Nullable Long focusedNodeId);
}
