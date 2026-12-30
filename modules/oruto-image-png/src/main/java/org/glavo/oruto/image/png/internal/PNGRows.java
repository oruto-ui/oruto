package org.glavo.oruto.image.png.internal;

import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.image.png.internal.PNG.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Persistent zlib stream with exactly one pass-local scanline pending at a time.
@NotNullByDefault
public final class PNGRows implements AutoCloseable {
    /// Source configuration.
    private final PNGMetadata info;
    /// Destination policy.
    private final PNGOutput output;
    /// Whether to stop at preview boundaries.
    private final boolean progressive;
    /// Scanline schedule.
    private final @Unmodifiable List<PNGPass> passes;
    /// Exact inflated byte budget including filter bytes.
    private final long expectedRawBytes;
    /// Filter predictor distance in bytes.
    private final int bpp;
    /// Cropped row conversion.
    private final PNGPixels pixels;
    /// Compressed bytes retained across pass boundaries.
    private final byte[] input = new byte[16384];
    /// Current and previous unfiltered scanlines.
    private byte[] row, previous;
    /// Position in the schedule and current pass.
    private int passIndex, rowIndex;
    /// Length and filled portion of the current scanline.
    private int length, filled;
    /// Most recently completed preview pass.
    private int preview;
    /// Zlib state owned until close.
    private final Inflater inflater;
    /// Destination until ownership is transferred.
    private @Nullable PixelBuffer buffer;

    /// Validates scanline sizes before acquiring native resources.
    public PNGRows(PNGMetadata info, PNGOutput output, boolean progressive) {
        this.info = info;
        this.output = output;
        this.progressive = progressive;
        passes = info.interlaced ? PNGPass.ADAM7 : PNGPass.PLAIN;
        bpp = Math.max(1, (info.bits + 7) / 8);
        int capacity = 0;
        long expected = 0;
        for (var pass : passes) {
            int count = pass.height(info);
            if (count == 0) {
                continue;
            }
            long size = pass.rowBytes(info);
            if (size > Integer.MAX_VALUE - 8 || size > (Long.MAX_VALUE - expected) / count) {
                throw new ImageLimitExceededException("PNG scanline budget overflow");
            }
            expected += size * count;
            capacity = Math.max(capacity, (int) size);
        }
        expectedRawBytes = expected;
        row = new byte[capacity];
        previous = new byte[capacity];
        pixels = new PNGPixels(info, output);
        startPass();
        inflater = new Inflater();
        try {
            buffer = output.allocate();
        } finally {
            if (buffer == null) {
                inflater.end();
            }
        }
    }

    /// Resets filter history and omits empty passes.
    private void startPass() {
        rowIndex = 0;
        while (passIndex < passes.size()) {
            var pass = passes.get(passIndex);
            if (pass.height(info) > 0) {
                length = (int) pass.rowBytes(info);
                Arrays.fill(previous, 0, length, (byte) 0);
                return;
            }
            passIndex++;
        }
        // A single extra byte detects excess output without expanding the rest.
        length = 1;
    }

    /// Stages a bounded portion of one IDAT payload.
    int supply(MemorySegment source, long offset, int available) {
        check(output.options().cancellationToken());
        require(!inflater.finished() && inflater.needsInput(), "Extra PNG compressed data");
        int n = Math.min(available, input.length);
        MemorySegment.copy(source, JAVA_BYTE, offset, input, 0, n);
        inflater.setInput(input, 0, n);
        return n;
    }

    /// Drains available bytes, stopping only for a pass preview or more input.
    boolean pump() {
        try {
            while (!inflater.finished()) {
                int n = inflater.inflate(row, filled, length - filled);
                require(inflater.getBytesWritten() <= expectedRawBytes, "Excess PNG scanline data");
                if (n == 0 && !inflater.finished()) {
                    require(!inflater.needsDictionary() && inflater.needsInput(), "Invalid PNG zlib state");
                    return false;
                }
                filled += n;
                if (filled == length && finishRow()) {
                    return true;
                }
            }
            verifyEnd();
            return false;
        } catch (DataFormatException invalid) {
            throw new CorruptImageException("Invalid PNG zlib stream");
        }
    }

    /// Reverses the byte predictor and publishes one reconstructed scanline.
    private boolean finishRow() {
        check(output.options().cancellationToken());
        int filter = row[0] & 255;
        for (int i = 1; i < length; i++) {
            int left = i > bpp ? row[i - bpp] & 255 : 0;
            int corner = i > bpp ? previous[i - bpp] & 255 : 0;
            row[i] += (byte) predict(filter, left, previous[i] & 255, corner);
        }
        var pass = passes.get(passIndex);
        pixels.paint(row, pass, pass.y() + rowIndex * pass.dy(), Objects.requireNonNull(buffer));
        byte[] swap = previous;
        previous = row;
        row = swap;
        filled = 0;
        if (++rowIndex == pass.height(info)) {
            preview = passIndex++;
            startPass();
            return progressive && info.interlaced && preview < 6;
        }
        return false;
    }

    /// Requires a complete zlib trailer and exactly the expected scanlines.
    void verifyEnd() {
        require(inflater.finished() && inflater.getRemaining() == 0 && inflater.getBytesWritten() == expectedRawBytes,
                "Incomplete or overlong PNG data");
    }

    /// Completed cropped rows for serial images or a full interlaced preview.
    int decodedRows() {
        var crop = output.crop();
        return info.interlaced || passIndex == passes.size() ? crop.height()
                : Math.clamp(rowIndex - crop.y(), 0, crop.height());
    }

    /// Last completed interlace pass, or zero for serial output.
    int previewIndex() {
        return preview;
    }

    /// Copies completed rows into independent storage, clearing missing rows.
    ImageFrame snapshot() {
        var frame = output.allocate();
        try {
            var target = frame.segment();
            var source = Objects.requireNonNull(buffer);
            int count = decodedRows();
            long bytes = output.format().minStrideBytes(frame.width());
            for (int y = 0; y < frame.height(); y++) {
                check(output.options().cancellationToken());
                if (y < count) {
                    MemorySegment.copy(source.segment(), source.rowOffset(y), target, frame.rowOffset(y), bytes);
                } else {
                    target.asSlice(frame.rowOffset(y), bytes).fill((byte) 0);
                }
            }
            return new ImageFrame(frame, 0, 0);
        } catch (RuntimeException | Error failure) {
            frame.close();
            throw failure;
        }
    }

    /// Transfers the validated destination to the caller.
    public ImageFrame takeFrame() {
        check(output.options().cancellationToken());
        var result = new ImageFrame(Objects.requireNonNull(buffer), 0, 0);
        buffer = null;
        return result;
    }

    /// Releases both zlib state and any unclaimed destination.
    @Override
    public void close() {
        try {
            if (buffer != null) {
                buffer.close();
                buffer = null;
            }
        } finally {
            inflater.end();
        }
    }
}
