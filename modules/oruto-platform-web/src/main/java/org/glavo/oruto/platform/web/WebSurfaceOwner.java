package org.glavo.oruto.platform.web;

import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Platform boundary shared by mirrored, independent and isolated browser surfaces.
@NotNullByDefault
abstract class WebSurfaceOwner implements PlatformHost, DesktopLaunchCapability, SystemAppearanceCapability {
    /// Transport and upload limits.
    public abstract WebServerConfig config();

    /// Optional native mirror policy.
    public @Nullable WebMirrorConfig mirror() { return null; }

    /// Services confined to this UI loop.
    abstract WebHostServices services();

    /// Allocates surface and request identifiers on the owning loop.
    public abstract long nextId();

    /// Resolves a viewer within this platform host.
    abstract @Nullable Connection viewer(@Nullable WindowSurface owner);

    /// Tracks unfinished gestures for disconnect cancellation.
    abstract void track(Connection peer, WebSurface surface, SurfaceEventListener events, HostPointerEvent event);

    /// Discards captures belonging to a retired surface.
    abstract void releaseCaptures(WebSurface surface);

    /// Decodes a browser pointer identity within this host.
    int pointer(Connection peer, Wire message) { return message.integer("pointerId"); }

    /// Rejects mutations from another UI writer.
    final void check() {
        if (!eventLoop().isPlatformThread()) throw new IllegalStateException("Not the platform thread");
    }

    /// Returns the latest browser preferences.
    @Override public SystemAppearance currentAppearance() { return services().appearance; }

    /// Installs a host-local preference listener.
    @Override public void setListener(@Nullable Consumer<SystemAppearance> listener) {
        services().appearanceListener = listener;
    }

    /// Notifies the active interactive tab. Browser popup policy remains authoritative.
    @Override public CompletableFuture<Boolean> openUri(URI uri) {
        String value = DesktopLaunchCapability.validateExternalUri(uri).toASCIIString();
        @Nullable var tab = viewer(null);
        if (tab == null || tab.role() != WebMirrorRole.INTERACTIVE) return CompletableFuture.completedFuture(false);
        tab.text(Wire.message("open_uri", 0, "uri", value));
        return CompletableFuture.completedFuture(true);
    }

    /// Local paths never cross the browser connection.
    @Override public CompletableFuture<Boolean> openPath(Path path) {
        DesktopLaunchCapability.validateLocalPath(path);
        return CompletableFuture.completedFuture(false);
    }

    /// Browsers cannot reveal server-side files.
    @Override public CompletableFuture<Boolean> revealInFileManager(Path path) { return openPath(path); }
}
