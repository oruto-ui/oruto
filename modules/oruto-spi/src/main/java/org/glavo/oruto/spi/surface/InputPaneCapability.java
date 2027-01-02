package org.glavo.oruto.spi.surface;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional capability reporting dynamic software keyboard / input-pane occlusion independent of static safe areas.
@NotNullByDefault
public interface InputPaneCapability {
    /// Returns the latest known input-pane geometry in logical surface coordinates.
    InputPaneGeometry geometry();

    /// Installs or clears the observer notified when input-pane geometry or state changes.
    void setListener(@Nullable Consumer<InputPaneGeometry> listener);

    /// Requests displaying the platform input pane, returning {@code true} if the request was accepted.
    default boolean requestShow() {
        return false;
    }

    /// Requests hiding the platform input pane, returning {@code true} if the request was accepted.
    default boolean requestHide() {
        return false;
    }
}
