package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.jetbrains.annotations.NotNullByDefault;

/// Top-level surface with owned popup support.
@SuppressWarnings("exports")
@NotNullByDefault
public interface WindowSurface extends Surface {
    /// Changes the host title.
    void setTitle(String title);

    /// Sets the taskbar or application icon where supported. Some hosts share it across all windows.
    default void setWindowIcon(TrayIconImage image) {}

    /// Requests visibility or hiding.
    void setVisible(boolean visible);

    /// Opens an anchored child in the window's logical coordinates.
    PopupSurface createPopup(PopupAnchor anchor, Size logicalSize);
}
