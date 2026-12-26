package org.glavo.oruto.platform.web.internal.net;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import org.jetbrains.annotations.NotNullByDefault;

/// Keeps the channel's read and write locks independent.
@NotNullByDefault
record ChannelByteTransport(SocketChannel channel) implements ByteTransport {
    /// Reads directly without holding a shared stream wrapper lock.
    @Override public int read(byte[] dst, int off, int len) throws IOException {
        return channel.read(ByteBuffer.wrap(dst, off, len));
    }

    /// Handles short writes.
    @Override public void write(byte[] src, int off, int len) throws IOException {
        var buffer = ByteBuffer.wrap(src, off, len);
        while (buffer.hasRemaining()) channel.write(buffer);
    }

    /// Unblocks both directions.
    @Override public void close() throws IOException { channel.close(); }
}
