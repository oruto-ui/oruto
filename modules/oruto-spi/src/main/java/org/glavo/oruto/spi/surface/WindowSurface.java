package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;

/// Top-level surface with owned popup support.
@SuppressWarnings("exports")
@NotNullByDefault
public interface WindowSurface extends Surface {
    /// Changes the host title.
    void setTitle(String title);

    /// Requests visibility or hiding.
    void setVisible(boolean visible);

    /// Opens an anchored child in the window's logical coordinates.
    PopupSurface createPopup(PopupAnchor anchor, Size logicalSize);
}
