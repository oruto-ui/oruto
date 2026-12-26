package org.glavo.oruto.platform.web.internal.net;

import java.io.Closeable;
import java.io.IOException;
import org.jetbrains.annotations.NotNullByDefault;

/// Blocking byte stream with independent reader and writer.
@NotNullByDefault
interface ByteTransport extends Closeable {
    /// Returns the next block, or minus one at EOF.
    int read(byte[] dst, int off, int len) throws IOException;

    /// Writes the complete range.
    void write(byte[] src, int off, int len) throws IOException;
}
