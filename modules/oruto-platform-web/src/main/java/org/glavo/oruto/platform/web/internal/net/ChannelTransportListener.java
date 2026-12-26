package org.glavo.oruto.platform.web.internal.net;

import org.glavo.oruto.platform.web.WebListenAddress;
import java.io.IOException;
import java.net.*;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// TCP or filesystem endpoint. Never unlinks an arbitrary pre-existing file.
@NotNullByDefault
final class ChannelTransportListener implements TransportListener {
    /// Bound socket.
    private final ServerSocketChannel server;
    /// Filesystem entry owned by this instance.
    private final @Nullable Path cleanup;
    /// Identity used to avoid unlinking a replacement.
    private final @Nullable BasicFileAttributes owned;

    /// Opens one listener and remembers the file identity for cleanup.
    ChannelTransportListener(WebListenAddress address) throws IOException {
        if (address instanceof WebListenAddress.Tcp tcp) {
            server = ServerSocketChannel.open(tcp.bindAddress() instanceof Inet4Address
                    ? StandardProtocolFamily.INET : StandardProtocolFamily.INET6);
            cleanup = null;
            owned = null;
            try {
                server.setOption(StandardSocketOptions.SO_REUSEADDR, true);
                server.bind(new InetSocketAddress(tcp.bindAddress(), tcp.port()));
            } catch (Throwable ex) {
                server.close();
                throw ex;
            }
        } else {
            var unix = (WebListenAddress.UnixDomain) address;
            var path = unix.socketPath().toAbsolutePath();
            Files.createDirectories(Objects.requireNonNull(path.getParent()));
            cleanup = unix.deleteOnClose() ? path : null;
            var socket = UnixDomainSocketAddress.of(path);
            removeStale(socket);
            server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
            try {
                server.bind(socket);
                owned = attributes(path);
            } catch (Throwable ex) {
                server.close();
                throw ex;
            }
        }
    }

    /// Inspects the socket itself without following links.
    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    /// Windows socket reparse points have no file key. Check creation time there.
    private static boolean sameSocket(Path path, BasicFileAttributes prior) throws IOException {
        var current = attributes(path);
        return current.isOther() && !current.isSymbolicLink()
                && Objects.equals(prior.fileKey(), current.fileKey())
                && prior.creationTime().equals(current.creationTime());
    }

    /// Only an identified socket that refused connection can be replaced.
    private static void removeStale(UnixDomainSocketAddress address) throws IOException {
        var path = address.getPath();
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        var prior = attributes(path);
        if (!prior.isOther() || prior.isSymbolicLink()) throw new BindException("Socket path already occupied");
        if (path.getFileSystem().supportedFileAttributeViews().contains("unix")) {
            int mode = (int) Files.getAttribute(path, "unix:mode", LinkOption.NOFOLLOW_LINKS);
            if ((mode & 0170000) != 0140000) throw new BindException("Not a socket");
        }
        try (var probe = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            probe.configureBlocking(false);
            probe.connect(address);
        } catch (ConnectException refused) {
            if (sameSocket(path, prior)) {
                Files.delete(path);
                return;
            }
        }
        throw new BindException("Socket already in use");
    }

    /// Reports the actual bound address, including the assigned port.
    SocketAddress address() throws IOException { return server.getLocalAddress(); }

    /// Wraps a newly accepted blocking channel.
    @Override public ByteTransport accept() throws IOException { return new ChannelByteTransport(server.accept()); }

    /// Closes the listener before removing its socket name.
    @Override public void close() throws IOException {
        server.close();
        if (cleanup != null && owned != null && Files.exists(cleanup, LinkOption.NOFOLLOW_LINKS)
                && sameSocket(cleanup, owned)) {
            Files.delete(cleanup);
        }
    }
}
