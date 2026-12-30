package org.glavo.oruto.image.png.internal;

import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.IncrementalDecodeSession;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.image.DecodeStepKind.*;
import static org.glavo.oruto.image.png.internal.PNG.*;

/// Decodes growing prefixes with a single zlib cursor and independent preview frames.
@NotNullByDefault
public final class PNGIncrementalDecodeSession implements IncrementalDecodeSession {
    /// Decode policy.
    private final DecodeOptions options;
    /// Verified metadata and current chunk offset.
    private final PNGChunks chunks;
    /// Current borrowed prefix.
    private MemorySegment source = MemorySegment.NULL;
    /// Metadata available after the first IDAT header.
    private @Nullable ImageHeader header;
    /// Destination validated before reporting the header.
    private @Nullable PNGOutput output;
    /// Persistent row state until completion, failure or close.
    private @Nullable PNGRows rows;
    /// Whether the caller supplied the last prefix.
    private boolean sealed;
    /// Whether the final frame has been returned.
    private boolean complete;
    /// Whether the session was closed.
    private boolean closed;

    /// Waits for a signature before acquiring any zlib resources.
    public PNGIncrementalDecodeSession(DecodeOptions options) {
        this.options = options;
        chunks = new PNGChunks(options.cancellationToken());
    }

    /// Checks lifetime and releases state immediately on cancellation.
    private void checkActive() {
        if (closed) {
            throw new IllegalStateException("PNG session closed");
        }
        if (options.cancellationToken().isCancelled()) {
            close();
            throw new ImageDecodeCancelledException("PNG decode cancelled");
        }
    }

    /// Replaces the cumulative input without retaining previous segments.
    @Override
    public void updateData(MemorySegment prefix, boolean endOfStream) {
        checkActive();
        if (sealed || complete || prefix.byteSize() < source.byteSize()) {
            throw new IllegalStateException("Input sealed or prefix shortened");
        }
        source = prefix.asReadOnly();
        sealed = endOfStream;
    }

    /// Returns the latest metadata snapshot.
    @Override
    public @Nullable ImageHeader header() {
        return header;
    }

    /// Advances until the next observable event or a need for more bytes.
    @Override
    public DecodeStepResult stepDecode() {
        checkActive();
        if (complete) {
            return new DecodeStepResult(END_OF_IMAGE, 0, 0, false, header, null);
        }
        try {
            if (output != null && rows == null) {
                rows = new PNGRows(chunks.info, output, true);
            }
            int before = rows == null ? 0 : rows.decodedRows();
            var kind = chunks.advance(source, rows);
            if (kind == HEADER_READY) {
                header = chunks.info.header();
                output = PNGOutput.plan(chunks.info, header, options);
                return new DecodeStepResult(HEADER_READY, 0, 0, false, header, null);
            }
            if (kind == NEED_MORE_DATA && sealed) {
                throw new CorruptImageException("Truncated PNG");
            }
            if (kind == FRAME_COMPLETE) {
                var state = Objects.requireNonNull(rows);
                header = chunks.info.header();
                int height = state.decodedRows();
                var frame = state.takeFrame();
                state.close();
                rows = null;
                complete = true;
                source = MemorySegment.NULL;
                return new DecodeStepResult(FRAME_COMPLETE, height, chunks.info.interlaced ? 6 : 0,
                        false, header, frame);
            }
            if (rows != null) {
                int count = rows.decodedRows();
                if (kind == PARTIAL_FRAME_READY || (!chunks.info.interlaced && count > before
                        && count < Objects.requireNonNull(output).crop().height())) {
                    return new DecodeStepResult(PARTIAL_FRAME_READY, count, rows.previewIndex(),
                            chunks.info.interlaced, header, rows.snapshot());
                }
            }
            return new DecodeStepResult(NEED_MORE_DATA, 0, 0, false, header, null);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Drops working storage while leaving all returned frames valid.
    @Override
    public void close() {
        closed = true;
        source = MemorySegment.NULL;
        if (rows != null) {
            rows.close();
            rows = null;
        }
    }
}
