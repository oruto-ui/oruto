package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;

/// Runs supported desktop actions outside the EDT.
@NotNullByDefault
public final class SwingDesktopLaunch implements DesktopLaunchCapability {
    /// Validated user action.
    @NotNullByDefault
    @FunctionalInterface
    private interface Launch {
        /// Invokes the desktop handler.
        void run(Desktop desktop) throws IOException;
    }

    /// Does not initialize the toolkit until a launch request.
    public SwingDesktopLaunch() {}

    /// Returns false on unsupported hosts or denied operations.
    private static CompletableFuture<Boolean> launch(Desktop.Action action, Launch operation) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (!Desktop.isDesktopSupported()) return false;
                var desktop = Desktop.getDesktop();
                if (!desktop.isSupported(action)) return false;
                operation.run(desktop);
                return true;
            } catch (IOException | RuntimeException failure) {
                return false;
            }
        }, Thread::startVirtualThread);
    }

    /// Opens a validated external address.
    @Override public CompletableFuture<Boolean> openURI(URI uri) {
        var target = DesktopLaunchCapability.validateExternalURI(uri);
        return launch(Desktop.Action.BROWSE, desktop -> desktop.browse(target));
    }

    /// Opens a local file using its default handler.
    @Override public CompletableFuture<Boolean> openPath(Path path) {
        var target = DesktopLaunchCapability.validateLocalPath(path);
        return launch(Desktop.Action.OPEN, desktop -> desktop.open(target.toFile()));
    }

    /// Requests native file selection when available.
    @Override public CompletableFuture<Boolean> revealInFileManager(Path path) {
        var target = DesktopLaunchCapability.validateLocalPath(path);
        return launch(Desktop.Action.BROWSE_FILE_DIR, desktop -> desktop.browseFileDirectory(target.toFile()));
    }
}
