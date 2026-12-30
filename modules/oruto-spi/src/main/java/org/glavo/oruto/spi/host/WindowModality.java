package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Input blocking scope for a top-level window opened via {@code WindowManager}.
@NotNullByDefault
public enum WindowModality {
    /// Modeless window that does not block input to other windows.
    NONE,
    /// Blocks input to its owner window (and owner's ancestors/owned modeless windows) while leaving unrelated windows interactive.
    WINDOW_MODAL,
    /// Blocks input to every other open window in the same {@code WindowManager}, except descendants owned by this modal window.
    APPLICATION_MODAL
}
