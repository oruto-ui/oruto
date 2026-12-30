package org.glavo.oruto.platform.sdl3.internal;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.lang.foreign.Arena;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Validated external actions through SDL's default URL handler.
@NotNullByDefault
record SDL3DesktopLaunch(SDL3PlatformHost host) implements DesktopLaunchCapability {
    /// Opens a permitted scheme.
    @Override public CompletableFuture<Boolean> openURI(URI uri) {
        return launch(DesktopLaunchCapability.validateExternalURI(uri));
    }

    /// Opens an existing local file or directory.
    @Override public CompletableFuture<Boolean> openPath(Path path) {
        var local = DesktopLaunchCapability.validateLocalPath(path);
        return Files.exists(local) ? launch(local.toUri()) : CompletableFuture.completedFuture(false);
    }

    /// SDL can reveal the containing directory.
    @Override public CompletableFuture<Boolean> revealInFileManager(Path path) {
        var local = DesktopLaunchCapability.validateLocalPath(path);
        @Nullable Path parent = local.getParent();
        return Files.exists(local) ? openPath(parent == null ? local : parent) : CompletableFuture.completedFuture(false);
    }

    /// Passes ASCII URLs to SDL on the video thread.
    private CompletableFuture<Boolean> launch(URI uri) {
        return host.submit(() -> {
            try (var arena = Arena.ofConfined()) {
                return host.sdl.openURL(arena.allocateFrom(uri.toASCIIString()));
            }
        });
    }
}
