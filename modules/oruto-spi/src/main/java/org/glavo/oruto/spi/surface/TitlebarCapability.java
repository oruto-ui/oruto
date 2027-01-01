package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.Rect;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional custom caption integration.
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

    /// Registers a platform-thread listener notified when {@link #captionControlsInset()} changes
    /// (for example across native fullscreen transitions, DPI changes, or layout direction flips).
    default void setCaptionControlsInsetListener(@Nullable Consumer<Rect> listener) {}

    /// Supplies the client titlebar's logical height so hosts with native caption controls
    /// (such as macOS traffic lights) can vertically center them within custom bar heights.
    default void setTitlebarHeight(float logicalHeight) {}

    /// Returns the logical vertical center offset for caption controls inside a titlebar of
    /// height {@code titlebarHeight}.
    default float captionControlsVerticalCenter(float titlebarHeight) {
        return Float.isFinite(titlebarHeight) && titlebarHeight > 0f ? titlebarHeight * 0.5f : 0f;
    }
}
