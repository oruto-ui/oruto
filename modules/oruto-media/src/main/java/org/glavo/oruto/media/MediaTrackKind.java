package org.glavo.oruto.media;

import org.jetbrains.annotations.NotNullByDefault;

/// Selectable stream category.
@SuppressWarnings("exports")
@NotNullByDefault
public enum MediaTrackKind {
    /// Moving images.
    VIDEO,
    /// Sound.
    AUDIO,
    /// Timed text or graphics.
    SUBTITLE
}
