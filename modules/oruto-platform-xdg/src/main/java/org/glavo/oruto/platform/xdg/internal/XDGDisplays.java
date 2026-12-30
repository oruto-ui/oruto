package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import java.util.*;

/// Publishes complete monitor descriptions on the platform thread.
@NotNullByDefault
public final class XDGDisplays implements DisplayTopologyCapability {
    /// Most recent complete output set.
    private @Unmodifiable List<DisplayInfo> snapshot = List.of();
    /// Platform-thread observer.
    private @Nullable Runnable listener;

    /// Replaces the complete snapshot, designating the output containing the origin as primary.
    public void update(Collection<DisplayInfo> outputs) {
        @Nullable var main = outputs.stream().filter(d -> d.logicalBounds().contains(0,0)).findFirst()
                .orElseGet(() -> outputs.isEmpty() ? null : outputs.iterator().next());
        @Unmodifiable List<DisplayInfo> next = outputs.stream().map(d -> new DisplayInfo(d.displayId(),d.name(),d == main,
                d.logicalBounds(),d.logicalWorkArea(),d.physicalBounds(),d.scaleFactor(),d.capabilities())).toList();
        if (snapshot.equals(next)) return;
        snapshot = next;
        if (listener != null) listener.run();
    }

    /// Attached monitors.
    @Override public @Unmodifiable List<DisplayInfo> displays() { return snapshot; }

    /// Replaces the observer.
    @Override public void setListener(@Nullable Runnable listener) { this.listener = listener; }
}
