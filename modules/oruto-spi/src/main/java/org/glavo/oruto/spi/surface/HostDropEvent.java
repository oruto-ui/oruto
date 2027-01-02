package org.glavo.oruto.spi.surface;

import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Surface-local drag data in logical coordinates.
///
/// @param action Drag-and-drop phase.
/// @param logicalX Surface-local X coordinate in logical pixels.
/// @param logicalY Surface-local Y coordinate in logical pixels.
/// @param data Legacy snapshot payload (may be empty during hover when {@code asyncData} is provided).
/// @param modifiersMask Active keyboard modifier bitmask.
/// @param asyncData Optional lazy multi-item transfer allowing hover handlers to inspect MIME types without
///                  materializing payloads and drop handlers to fetch chosen formats asynchronously.
@NotNullByDefault
public record HostDropEvent(DropAction action, float logicalX, float logicalY,
                            DataTransfer data, int modifiersMask,
                            @Nullable AsyncDataTransfer asyncData) {
    /// Creates a drop event without a lazy {@link AsyncDataTransfer} handle.
    public HostDropEvent(DropAction action, float logicalX, float logicalY,
                         DataTransfer data, int modifiersMask) {
        this(action, logicalX, logicalY, data, modifiersMask, null);
    }
}
