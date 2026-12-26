package org.glavo.oruto.platform.xdg.internal.portal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;

/// Portal and file manager actions, falling back to a direct executable without a shell.
@NotNullByDefault
public final class PortalDesktopLaunch implements DesktopLaunchCapability {
    /// Session bus, absent on minimal window managers.
    private final @Nullable DbusConnection bus;
    /// Shared portal response correlator.
    private final PortalRequests requests;

    /// Uses the host session bus.
    public PortalDesktopLaunch(@Nullable DbusConnection bus) {
        this.bus = bus;
        requests = new PortalRequests(bus);
    }

    /// Requests a safe external URI.
    @Override public CompletableFuture<Boolean> openUri(URI uri) {
        return open(DesktopLaunchCapability.validateExternalUri(uri).toASCIIString());
    }

    /// Converts a validated path to an escaped file URI and invokes xdg-open directly because OpenURI rejects file:.
    @Override public CompletableFuture<Boolean> openPath(Path path) {
        var item = DesktopLaunchCapability.validateLocalPath(path);
        return Files.exists(item) ? fallback(item.toUri().toASCIIString()) : CompletableFuture.completedFuture(false);
    }

    /// Requests selection, falling back to opening the containing directory.
    @Override public CompletableFuture<Boolean> revealInFileManager(Path path) {
        var item = DesktopLaunchCapability.validateLocalPath(path);
        if (!Files.exists(item)) return CompletableFuture.completedFuture(false);
        var folder = item.getParent() == null ? item : item.getParent();
        if (bus == null) return openPath(folder);
        return bus.call("org.freedesktop.FileManager1", "/org/freedesktop/FileManager1", "org.freedesktop.FileManager1",
                "ShowItems", array("s", List.of(s(item.toUri().toASCIIString()))), s(""))
                .handle((reply, error) -> error == null && reply.type() == 2)
                .thenCompose(ok -> ok ? CompletableFuture.completedFuture(true) : openPath(folder));
    }

    /// Never override a portal cancellation with a second launch.
    private CompletableFuture<Boolean> open(String uri) {
        if (bus == null || bus.disconnected().isDone()) return fallback(uri);
        return requests.invoke("org.freedesktop.portal.OpenURI", "OpenURI", token -> new DbusValue[]{
                s(""), s(uri), array("{sv}", List.of(entry(s("handle_token"), v(s(token)))))}, true)
                .thenApply(reply -> reply != null && !reply.body().isEmpty() && reply.body().getFirst().number().intValue() == 0)
                .exceptionallyCompose(_ -> fallback(uri));
    }

    /// Waits for xdg-open off the UI thread.
    private static CompletableFuture<Boolean> fallback(String uri) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                var process = new ProcessBuilder("xdg-open", uri).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                process.getOutputStream().close();
                return process.waitFor() == 0;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            } catch (IOException unavailable) {
                return false;
            }
        }, Thread::startVirtualThread);
    }
}
