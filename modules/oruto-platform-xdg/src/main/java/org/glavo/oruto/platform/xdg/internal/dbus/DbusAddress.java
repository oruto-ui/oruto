package org.glavo.oruto.platform.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/// Selects the first filesystem Unix socket in a bus address list.
@NotNullByDefault
public final class DbusAddress {
    /// Static parser.
    private DbusAddress() {}

    /// Skips abstract sockets and unsupported transports.
    public static @Nullable Path parse(String raw) {
        for (String address : raw.split(";")) {
            if (!address.startsWith("unix:")) continue;
            for (String part : address.substring(5).split(",")) {
                if (!part.startsWith("path=")) continue;
                try {
                    var path = Path.of(URLDecoder.decode(part.substring(5).replace("+", "%2B"), StandardCharsets.UTF_8));
                    if (!path.toString().isBlank()) return path;
                } catch (IllegalArgumentException ignored) {
                    // Continue to alternative addresses.
                }
            }
        }
        return null;
    }
}
