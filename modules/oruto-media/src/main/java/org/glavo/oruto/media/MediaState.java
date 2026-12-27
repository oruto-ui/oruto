package org.glavo.oruto.media;

import org.jetbrains.annotations.NotNullByDefault;

/// Playback state of the current source.
@SuppressWarnings("exports")
@NotNullByDefault
public enum MediaState {
    /// No source has been opened.
    IDLE,
    /// Waiting for source metadata.
    OPENING,
    /// Prepared for playback.
    READY,
    /// The playback clock is running.
    PLAYING,
    /// Playback is suspended.
    PAUSED,
    /// Playback is waiting for data.
    BUFFERING,
    /// The end of the source was reached.
    ENDED,
    /// Playback failed. Opening another source can recover.
    ERROR,
    /// The player has released its resources.
    CLOSED;

    /// Whether playback is running or waiting for more data.
    public boolean isActive() { return this == PLAYING || this == BUFFERING; }

    /// Whether playback cannot continue without reopening or replacing the player.
    public boolean isTerminal() { return this == ERROR || this == CLOSED; }
}
