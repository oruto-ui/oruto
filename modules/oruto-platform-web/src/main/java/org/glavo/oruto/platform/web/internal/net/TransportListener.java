package org.glavo.oruto.platform.web.internal.net;

import java.io.Closeable;
import java.io.IOException;
import org.jetbrains.annotations.NotNullByDefault;

/// A bound listener accepting independent full-duplex streams.
@NotNullByDefault
interface TransportListener extends Closeable {
    /// Blocks until a peer arrives or the listener closes.
    ByteTransport accept() throws IOException;
}
