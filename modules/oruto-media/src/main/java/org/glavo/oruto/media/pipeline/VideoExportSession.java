package org.glavo.oruto.media.pipeline;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.spi.output.RawFrameSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Streaming frame-to-video encoder session accepting live RGBA8 or BGRA8 frames without intermediate files.
@NotNullByDefault
public interface VideoExportSession extends AutoCloseable {
    /// Appends one decoded {@link PixelBuffer} frame (RGBA8 or BGRA8) matching the configured dimensions.
    void writeVideoFrame(PixelBuffer frame) throws IOException;

    /// Appends one raw RGBA8 frame from {@code rgbaPixels} with row spacing {@code strideBytes}.
    void writeVideoFrame(MemorySegment rgbaPixels, int strideBytes) throws IOException;

    /// Appends one raw frame from {@code pixels} in either RGBA8 (`bgraOrder = false`) or BGRA8 (`bgraOrder = true`).
    default void writeVideoFrame(MemorySegment pixels, int strideBytes, boolean bgraOrder) throws IOException {
        if (bgraOrder) {
            throw new UnsupportedOperationException("BGRA8 input is not supported by this export session");
        }
        writeVideoFrame(pixels, strideBytes);
    }

    /// Appends interleaved 32-bit float PCM samples when audio export is enabled.
    void writeAudioPCM(float[] interleavedSamples, int frameCount) throws IOException;

    /// Flushes buffered frames, closes the encoder stream cleanly, and verifies successful termination.
    void finish() throws IOException;

    /// Aborts encoding promptly and releases all underlying resources.
    void cancel();

    /// Returns the number of video frames successfully submitted so far.
    long writtenVideoFrames();

    /// Adapts this session directly into a {@link RawFrameSink} for {@code VirtualOutputHost}.
    default RawFrameSink asRawFrameSink() {
        return (frameId, width, height, strideBytes, bgraOrder, pixels, physicalDamage) -> {
            try {
                writeVideoFrame(pixels, strideBytes, bgraOrder);
            } catch (IOException ex) {
                throw new UncheckedIOException("Failed to export video frame " + frameId, ex);
            }
        };
    }

    /// Cancels the session if it has not already been finished.
    @Override
    default void close() {
        cancel();
    }
}
