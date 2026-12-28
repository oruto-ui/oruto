package org.glavo.oruto.example.android;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.platform.android.AndroidAppEntryPoint;
import org.glavo.oruto.platform.android.AndroidPlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// ServiceLoader entry point invoked by `oruto-android-entry` inside an Android APK.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AndroidDemoEntryPoint implements AndroidAppEntryPoint {
    /// Public no-arg constructor required by `ServiceLoader`.
    public AndroidDemoEntryPoint() {}

    /// Runs the portable demo application on the supplied Android host.
    @Override
    public void launch(AndroidPlatformHost host, String @Unmodifiable [] args) {
        try {
            OrutoApp.runWithHost(host, AndroidDemoApp.launchConfig(args), AndroidDemoApp::buildRoot);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to launch Android demo", ex);
        }
    }
}
