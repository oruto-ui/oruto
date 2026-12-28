package org.glavo.oruto.platform.android;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Application entry point discovered via `ServiceLoader` by the Android Native Image bridge.
@SuppressWarnings("exports")
@NotNullByDefault
public interface AndroidAppEntryPoint {
    /// Launches the Oruto application on the dedicated `Oruto-Android-UI` thread using [host] and startup [args].
    void launch(AndroidPlatformHost host, String @Unmodifiable [] args);
}
