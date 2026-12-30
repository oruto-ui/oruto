package org.glavo.oruto.image.png;

import org.glavo.oruto.image.png.internal.*;

import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.*;
import java.lang.foreign.MemorySegment;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.image.png.internal.PNG.*;

/// Static PNG reader with native progressive scanline support.
@NotNullByDefault
public final class PNGImageDecoder implements ImageDecoder {
    /// Creates a stateless PNG/APNG decoder.
    public PNGImageDecoder() {}

    /// Identifies PNG.
    @Override
    public ImageFormat format() {
        return ImageFormat.PNG;
    }

    /// Supports progressive previews, cropping, animation, and raw metadata.
    @Override
    public @Unmodifiable Set<CodecCapability> capabilities() {
        return Set.of(CodecCapability.INCREMENTAL_DECODE, CodecCapability.PROGRESSIVE_PASSES,
                CodecCapability.REGION_DECODE, CodecCapability.ANIMATED, CodecCapability.AUXILIARY_ITEMS);
    }

    /// Size of the PNG signature.
    @Override
    public int maxSignatureBytes() {
        return 8;
    }

    /// Checks the entire eight-byte signature.
    @Override
    public boolean matchesSignature(MemorySegment prefix) {
        return prefix.byteSize() >= 8 && prefix.get(LONG, 0) == SIGNATURE;
    }

    /// Inspects all metadata and checks chunk integrity without decoding scanlines.
    @Override
    public ImageHeader readHeader(MemorySegment source) {
        return PNGChunks.scan(source, CancellationToken.none()).info.header();
    }

    /// Validates the container and destination before allocating pixels.
    @Override
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        return new Session(source.asReadOnly(), options);
    }

    /// Starts decoding cumulative PNG prefixes.
    @Override
    public IncrementalDecodeSession openIncremental(DecodeOptions options) {
        return new PNGIncrementalDecodeSession(options);
    }

    /// Random and sequential access to static PNG and animated APNG images.
    @NotNullByDefault
    private static final class Session implements ImageDecodeSession {
        /// Borrowed input until closure.
        private @Nullable MemorySegment source;
        /// Verified chunk ranges.
        private final PNGChunks chunks;
        /// Immutable image metadata.
        private final ImageHeader header;
        /// Checked allocation policy.
        private final PNGOutput output;
        /// Lazily created compositor used only for APNG streams.
        private @Nullable APNGCanvasCompositor compositor;
        /// Sequential frame cursor.
        private int nextIndex;

        /// Opens a cursor over the complete PNG or APNG.
        Session(MemorySegment source, DecodeOptions options) {
            this.source = source;
            chunks = PNGChunks.scan(source, options.cancellationToken());
            header = chunks.info.header();
            output = PNGOutput.plan(chunks.info, header, options);
        }

        /// Rejects access after close.
        private MemorySegment input() {
            if (source == null) {
                throw new IllegalStateException("PNG session closed");
            }
            return source;
        }

        /// Returns all metadata including trailing Exif and APNG frame entries.
        @Override
        public ImageHeader header() {
            return header;
        }

        /// Borrows the exact verified payload from this session.
        @Override
        public MemorySegment openAuxiliaryData(AuxiliaryItemDescriptor item) {
            var data = input();
            if (header.auxiliaryItems().stream().noneMatch(entry -> entry == item)) {
                throw new IllegalArgumentException("Foreign PNG auxiliary item");
            }
            return data.asSlice(item.byteOffset(), item.byteLength()).asReadOnly();
        }

        /// Transfers the next frame sequentially until the end of the stream.
        @Override
        public @Nullable ImageFrame decodeNextFrame() {
            input();
            if (nextIndex >= header.frameCount()) {
                return null;
            }
            var frame = decodeFrame(nextIndex);
            nextIndex++;
            return frame;
        }

        /// Reconstructs frame {@code index}, compositing APNG frames on demand.
        @Override
        public ImageFrame decodeFrame(int index) {
            var data = input();
            if (index < 0 || index >= header.frameCount()) {
                throw new IndexOutOfBoundsException(index);
            }
            check(output.options().cancellationToken());
            if (chunks.info.hasAnimation()) {
                if (compositor == null) {
                    compositor = new APNGCanvasCompositor(chunks.info, output);
                }
                return compositor.decodeFrame(data, index);
            }
            try (var rows = new PNGRows(chunks.info, output, false)) {
                chunks.decode(data, rows);
                return rows.takeFrame();
            }
        }

        /// Rewinds the sequential cursor and resets APNG canvas state.
        @Override
        public void reset() {
            input();
            nextIndex = 0;
            if (compositor != null) {
                compositor.reset();
            }
        }

        /// Releases the input reference and any APNG canvas buffers.
        @Override
        public void close() {
            if (compositor != null) {
                compositor.close();
                compositor = null;
            }
            source = null;
        }
    }
}
