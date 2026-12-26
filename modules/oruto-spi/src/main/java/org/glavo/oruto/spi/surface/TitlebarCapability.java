package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.Rect;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional custom caption integration.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TitlebarCapability {
    /// Selects the caption layout.
    void setTitlebarMode(TitlebarMode mode);

    /// Returns the active layout.
    TitlebarMode titlebarMode();

    /// Maps logical client coordinates to native caption behavior.
    void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler);

    /// Requests the native action for a client-drawn caption button.
    /// Hosts without command support and non-button regions have no effect.
    default void activateCaptionButton(NonClientHitRegion button) {}

    /// Returns the logical space reserved for caption buttons.
    Rect captionControlsInset();
}
