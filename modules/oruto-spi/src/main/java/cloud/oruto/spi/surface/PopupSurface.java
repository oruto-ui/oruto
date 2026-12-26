package cloud.oruto.spi.surface;

import cloud.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;

/// Secondary surface positioned relative to its owner.
@SuppressWarnings("exports")
@NotNullByDefault
public interface PopupSurface extends Surface {
    /// Current requested placement.
    PopupAnchor anchor();

    /// Updates the placement and extent together.
    void reposition(PopupAnchor anchor, Size logicalSize);
}
