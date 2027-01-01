package org.glavo.oruto.audio;

import org.jetbrains.annotations.NotNullByDefault;

/// Hardware endpoint sharing policy negotiated with the operating system audio stack.
@NotNullByDefault
public enum AudioShareMode {
    /// Shares the output device through the OS mixer (default).
    SHARED,
    /// Requests exclusive direct hardware access for minimum latency or bit-perfect playback when supported.
    EXCLUSIVE
}
