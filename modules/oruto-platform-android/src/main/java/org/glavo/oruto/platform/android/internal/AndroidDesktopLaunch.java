package org.glavo.oruto.platform.android.internal;

import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.jetbrains.annotations.NotNullByDefault;

/// Validates external launch requests before delegating URI intents to [AndroidHostBridge].
@NotNullByDefault
public final class AndroidDesktopLaunch implements DesktopLaunchCapability {
    /// Outgoing Activity intent launcher bridge.
    private final AndroidHostBridge bridge;

    /// Creates a desktop launch adapter backed by [bridge].
    public AndroidDesktopLaunch(AndroidHostBridge bridge) {
        this.bridge = bridge;
    }

    /// Validates scheme, host, and control characters before opening the URI.
    @Override
    public CompletableFuture<Boolean> openUri(URI uri) {
        return bridge.openUri(DesktopLaunchCapability.validateExternalUri(uri));
    }

    /// Local filesystem paths cannot be launched directly on Android without a ContentProvider.
    @Override
    public CompletableFuture<Boolean> openPath(Path path) {
        DesktopLaunchCapability.validateLocalPath(path);
        return CompletableFuture.completedFuture(false);
    }

    /// File-manager reveal is unsupported on Android.
    @Override
    public CompletableFuture<Boolean> revealInFileManager(Path path) {
        DesktopLaunchCapability.validateLocalPath(path);
        return CompletableFuture.completedFuture(false);
    }
}
