package org.glavo.oruto.image.png;

import java.util.Objects;
import org.glavo.oruto.image.PixelBuffer;
import org.jetbrains.annotations.NotNullByDefault;

/// One frame supplied to {@link APNGImageEncoder#encodeAnimation}.
@NotNullByDefault
public record APNGFrame(
        PixelBuffer pixels,
        int xOffset,
        int yOffset,
        int delayNum,
        int delayDen,
        int disposeOp,
        int blendOp
) {
    /// Leave canvas untouched after displaying this frame.
    public static final int DISPOSE_NONE = 0;
    /// Clear this frame's region to transparent black after display.
    public static final int DISPOSE_BACKGROUND = 1;
    /// Restore this frame's region to the prior canvas contents after display.
    public static final int DISPOSE_PREVIOUS = 2;
    /// Replace destination pixels directly (preserving alpha verbatim).
    public static final int BLEND_SOURCE = 0;
    /// Composite using Porter-Duff Source-Over.
    public static final int BLEND_OVER = 1;

    /// Validates offsets, delay fields, and operation codes.
    public APNGFrame {
        Objects.requireNonNull(pixels);
        if (xOffset < 0 || yOffset < 0) {
            throw new IllegalArgumentException("APNG frame offset must be non-negative");
        }
        if (delayNum < 0 || delayNum > 0xFFFF || delayDen < 0 || delayDen > 0xFFFF) {
            throw new IllegalArgumentException("APNG delay values must fit in unsigned 16-bit integers");
        }
        if (disposeOp < DISPOSE_NONE || disposeOp > DISPOSE_PREVIOUS) {
            throw new IllegalArgumentException("Invalid APNG disposeOp: " + disposeOp);
        }
        if (blendOp < BLEND_SOURCE || blendOp > BLEND_OVER) {
            throw new IllegalArgumentException("Invalid APNG blendOp: " + blendOp);
        }
    }

    /// Creates a full-canvas frame at origin {@code (0, 0)}.
    public static APNGFrame of(PixelBuffer pixels, int delayNum, int delayDen, int disposeOp, int blendOp) {
        return new APNGFrame(pixels, 0, 0, delayNum, delayDen, disposeOp, blendOp);
    }
}
