package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/// Optional external actions. Implementations validate before invoking the shell.
@NotNullByDefault
@SuppressWarnings("exports")
public interface DesktopLaunchCapability {
    /// Requests the default handler for HTTP, HTTPS or mail.
    CompletableFuture<Boolean> openUri(URI uri);

    /// Opens an existing local file or directory.
    CompletableFuture<Boolean> openPath(Path path);

    /// Selects an existing item in the file manager.
    CompletableFuture<Boolean> revealInFileManager(Path path);

    /// Rejects unsafe schemes, missing hosts and literal or percent-encoded controls.
    static URI validateExternalUri(URI uri) {
        if (uri == null || !uri.isAbsolute()) throw new IllegalArgumentException("Absolute URI required");
        String scheme = uri.getScheme();
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            if (uri.getHost() == null || uri.getHost().isBlank()) throw new IllegalArgumentException("Missing host");
        } else if (!"mailto".equalsIgnoreCase(scheme)) {
            throw new IllegalArgumentException("Unsupported URI scheme");
        }
        String text = uri.toASCIIString();
        for (int i = 0; i < text.length(); i++) {
            int c = text.charAt(i);
            if (c == '%') {
                c = Integer.parseInt(text, i + 1, i + 3, 16);
                i += 2;
            }
            if (c < 32 || c == 127) throw new IllegalArgumentException("Control character in URI");
        }
        return uri;
    }

    /// Returns the normalized absolute path without resolving links.
    static Path validateLocalPath(Path path) {
        if (path == null || path.toString().indexOf(0) >= 0) throw new IllegalArgumentException("Invalid path");
        return path.toAbsolutePath().normalize();
    }
}
