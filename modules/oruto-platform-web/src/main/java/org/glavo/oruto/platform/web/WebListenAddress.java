package org.glavo.oruto.platform.web;

import java.net.InetAddress;
import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A TCP listener or a local Unix-domain socket.
@NotNullByDefault
@SuppressWarnings("exports")
public sealed interface WebListenAddress {
    /// An explicit interface and port. Port zero selects an ephemeral port.
    @NotNullByDefault
    record Tcp(InetAddress bindAddress, int port) implements WebListenAddress {
        /// Requires a valid TCP port.
        public Tcp {
            Objects.requireNonNull(bindAddress);
            if (port < 0 || port > 65535) throw new IllegalArgumentException("Invalid TCP port");
        }

        /// Binds IPv4 loopback, even with IPv6 preference enabled.
        public Tcp() {
            this(InetAddress.ofLiteral("127.0.0.1"), 0);
        }
    }

    /// A filesystem socket in a trusted directory.
    @NotNullByDefault
    record UnixDomain(Path socketPath, boolean deleteOnClose) implements WebListenAddress {
        /// Rejects empty socket names.
        public UnixDomain {
            if (socketPath.toString().isBlank()) throw new IllegalArgumentException("Blank socket path");
        }
    }
}
