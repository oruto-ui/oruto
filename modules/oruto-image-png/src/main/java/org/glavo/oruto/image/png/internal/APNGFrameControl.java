package org.glavo.oruto.image.png.internal;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Verified APNG frame control descriptor and its associated compressed data slices.
@NotNullByDefault
public final class APNGFrameControl {
    /// Byte slice of zlib payload inside a verified {@code IDAT} or {@code fdAT} chunk.
    @NotNullByDefault
    public record DataRange(long payloadOffset, int payloadLength) {}

    /// Zero-based animation frame index.
    public final int index;
    /// Subframe width in pixels.
    public final int width;
    /// Subframe height in pixels.
    public final int height;
    /// Horizontal offset on the full canvas.
    public final int xOffset;
    /// Vertical offset on the full canvas.
    public final int yOffset;
    /// Frame delay numerator.
    public final int delayNum;
    /// Effective frame delay denominator (zero on wire normalized to 100).
    public final int delayDen;
    /// APNG dispose operation ({@code 0 = NONE}, {@code 1 = BACKGROUND}, {@code 2 = PREVIOUS}).
    public final int disposeOp;
    /// APNG blend operation ({@code 0 = SOURCE}, {@code 1 = OVER}).
    public final int blendOp;
    /// Frame duration in nanoseconds.
    public final long durationNanos;
    /// Ordered compressed payload ranges belonging to this frame.
    private final List<DataRange> dataRanges = new ArrayList<>();

    /// Creates a validated APNG frame descriptor.
    public APNGFrameControl(int index, int width, int height, int xOffset, int yOffset,
                            int delayNum, int rawDelayDen, int disposeOp, int blendOp) {
        this.index = index;
        this.width = width;
        this.height = height;
        this.xOffset = xOffset;
        this.yOffset = yOffset;
        this.delayNum = delayNum;
        this.delayDen = rawDelayDen == 0 ? 100 : rawDelayDen;
        this.disposeOp = disposeOp;
        this.blendOp = blendOp;
        this.durationNanos = Math.round((delayNum * 1_000_000_000.0) / this.delayDen);
    }

    /// Appends a verified compressed payload range from {@code IDAT} or {@code fdAT}.
    public void addDataRange(long payloadOffset, int payloadLength) {
        dataRanges.add(new DataRange(payloadOffset, payloadLength));
    }

    /// Returns an immutable snapshot of compressed payload slices for this frame.
    public @Unmodifiable List<DataRange> dataRanges() {
        return List.copyOf(dataRanges);
    }

    /// Whether this frame has received at least one compressed payload chunk.
    public boolean hasData() {
        return !dataRanges.isEmpty();
    }
}
