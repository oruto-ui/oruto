package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.NotNullByDefault;

/// Threading policy for independent browser tabs.
@NotNullByDefault
@SuppressWarnings("exports")
public enum WebSessionThreading {
    /// Processes all tabs on the server's platform thread.
    SHARED_LOOP,
    /// Gives each connection a dedicated UI event loop and thread.
    PER_SESSION_THREAD
}
