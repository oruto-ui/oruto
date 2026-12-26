package org.glavo.oruto.image.spi;

import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adapts a complete-input decoder without repeatedly copying growing prefixes.
@NotNullByDefault
final class BufferedDecodeSession implements IncrementalDecodeSession {
    /// Complete-input decoder.
    private final ImageDecoder decoder;
    /// Per-session options.
    private final DecodeOptions options;
    /// Final prefix, once sealed.
    private @Nullable MemorySegment source;
    /// Open cursor after the first complete step.
    private @Nullable ImageDecodeSession session;
    /// Last supplied byte count.
    private long length;
    /// Whether the cursor has reached its end.
    private boolean ended;
    /// Whether further operations are forbidden.
    private boolean closed;

    /// Starts awaiting a complete prefix.
    BufferedDecodeSession(ImageDecoder decoder, DecodeOptions options) {
        this.decoder = decoder;
        this.options = options;
    }

    /// Rejects use after release and cancelled requests.
    private void checkActive() {
        if (closed) {
            throw new IllegalStateException("Session closed");
        }
        if (options.cancellationToken().isCancelled()) {
            close();
            throw new ImageDecodeCancelledException("Decode cancelled");
        }
    }

    /// Accepts growing prefixes up to the final update.
    @Override
    public void updateData(MemorySegment prefix, boolean endOfStream) {
        checkActive();
        if (source != null || prefix.byteSize() < length) {
            throw new IllegalStateException("Input sealed or prefix shortened");
        }
        length = prefix.byteSize();
        if (endOfStream) {
            source = prefix.asReadOnly();
        }
    }

    /// Emits metadata once, then one frame per step.
    @Override
    public DecodeStepResult stepDecode() {
        checkActive();
        if (source == null) {
            return new DecodeStepResult(DecodeStepKind.NEED_MORE_DATA, 0, 0, false, null, null);
        }
        try {
            if (session == null) {
                session = decoder.open(source, options);
                return new DecodeStepResult(DecodeStepKind.HEADER_READY, 0, 0, false, session.header(), null);
            }
            if (!ended) {
                @Nullable ImageFrame frame = session.decodeNextFrame();
                if (frame != null) {
                    return new DecodeStepResult(DecodeStepKind.FRAME_COMPLETE, frame.pixels().height(),
                            0, false, session.header(), frame);
                }
                ended = true;
            }
            return new DecodeStepResult(DecodeStepKind.END_OF_IMAGE, 0, 0, false, session.header(), null);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Metadata becomes available after the header event.
    @Override
    public @Nullable ImageHeader header() {
        return session == null ? null : session.header();
    }

    /// Closes the underlying cursor once.
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            source = null;
            if (session != null) {
                session.close();
                session = null;
            }
        }
    }
}
