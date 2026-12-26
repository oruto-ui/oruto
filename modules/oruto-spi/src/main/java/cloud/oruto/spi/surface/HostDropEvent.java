package cloud.oruto.spi.surface;

import cloud.oruto.spi.clipboard.DataTransfer;
import org.jetbrains.annotations.NotNullByDefault;

/// Surface-local drag data in logical coordinates.
@NotNullByDefault
public record HostDropEvent(DropAction action, float logicalX, float logicalY,
                            DataTransfer data, int modifiersMask) {}
