package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.Rect;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Optional overlay window policy.
@SuppressWarnings("exports")
@NotNullByDefault
public interface OverlayCapability {
    /// Changes the window stacking band without activation.
    void setAlwaysOnTop(boolean alwaysOnTop);

    /// Sets the default pointer transparency.
    void setClickThrough(boolean clickThrough);

    /// Restricts input to these logical rectangles. Null restores the default policy.
    void setInputRegions(@Nullable @Unmodifiable List<Rect> interactiveLogicalRects);
}
