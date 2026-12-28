package org.glavo.oruto.platform.android;

import org.jetbrains.annotations.NotNullByDefault;

/// Lifecycle callbacks delivered by an Android Activity hosting an Oruto surface.
@SuppressWarnings("exports")
@NotNullByDefault
public enum AndroidActivityState {
    /// Activity was created and is not yet visible.
    CREATED,
    /// Activity is visible but does not yet hold foreground focus.
    STARTED,
    /// Activity is visible and active in the foreground.
    RESUMED,
    /// Activity lost foreground focus while remaining partially or wholly visible.
    PAUSED,
    /// Activity is no longer visible to the user.
    STOPPED,
    /// Activity is finishing or being torn down permanently.
    DESTROYED
}
