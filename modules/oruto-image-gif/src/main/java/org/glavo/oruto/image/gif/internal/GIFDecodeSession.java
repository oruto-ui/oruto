package org.glavo.oruto.image.gif.internal;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageFrame;
import org.glavo.oruto.image.ImageHeader;
import org.glavo.oruto.image.spi.ImageDecodeSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-consumer GIF decode session supporting O(1) sequential playback and random-access seeking.
@NotNullByDefault
public final class GIFDecodeSession implements ImageDecodeSession {
    /// Scanned container metadata and frame directory.
    private final GIFParser.Container container;
    /// Decode options enforcing limits and cancellation.
    private final DecodeOptions options;
    /// Borrowed input segment until closed.
    private @Nullable MemorySegment source;
    /// Reusable canvas compositor allocated lazily on first frame decode.
    private @Nullable GIFCanvasCompositor compositor;
    /// Index of the next frame to decode onto the compositor canvas.
    private int currentIndex;
    /// Sequential cursor for {@link #decodeNextFrame()}.
    private int nextSequentialIndex;

    /// Scans container metadata and validates limits without decompressing LZW pixels.
    public GIFDecodeSession(MemorySegment source, DecodeOptions options) {
        this.options = Objects.requireNonNull(options);
        MemorySegment readOnly = Objects.requireNonNull(source).asReadOnly();
        this.container = GIFParser.scan(readOnly, options);
        this.source = readOnly;
    }

    /// Returns the scanned container header.
    @Override
    public ImageHeader header() {
        return container.header();
    }

    /// Decodes and returns the next frame sequentially, or {@code null} at the end of the animation.
    @Override
    public @Nullable ImageFrame decodeNextFrame() {
        ensureOpen();
        if (nextSequentialIndex >= container.frames().size()) {
            return null;
        }
        ImageFrame frame = decodeFrame(nextSequentialIndex);
        nextSequentialIndex++;
        return frame;
    }

    /// Decodes the composited frame at zero-based {@code index}, rewinding cleanly when seeking backward.
    @Override
    public ImageFrame decodeFrame(int index) {
        MemorySegment data = ensureOpen();
        int frameCount = container.frames().size();
        if (index < 0 || index >= frameCount) {
            throw new IndexOutOfBoundsException("GIF frame index out of bounds: " + index);
        }
        GIFParser.checkCancelled(options.cancellationToken());

        GIFCanvasCompositor active = compositor;
        if (active == null) {
            active = new GIFCanvasCompositor(
                    container.screen().canvasWidth(),
                    container.screen().canvasHeight(),
                    options,
                    container.header().alphaMode()
            );
            compositor = active;
        }

        if (index < currentIndex) {
            active.reset();
            currentIndex = 0;
        }

        int[] gct = container.screen().globalColorTable();
        while (currentIndex < index) {
            active.renderFrame(data, container.frames().get(currentIndex++), gct, false);
        }
        ImageFrame result = active.renderFrame(data, container.frames().get(currentIndex++), gct, true);
        return Objects.requireNonNull(result);
    }

    /// Rewinds both sequential and compositor state back to frame 0.
    @Override
    public void reset() {
        ensureOpen();
        nextSequentialIndex = 0;
        currentIndex = 0;
        if (compositor != null) {
            compositor.reset();
        }
    }

    /// Releases input references and working canvas buffers while leaving emitted frames intact.
    @Override
    public void close() {
        if (compositor != null) {
            compositor.close();
            compositor = null;
        }
        source = null;
    }

    /// Returns the borrowed source segment or throws if closed.
    private MemorySegment ensureOpen() {
        MemorySegment data = source;
        if (data == null) {
            throw new IllegalStateException("GIF session closed");
        }
        return data;
    }
}
