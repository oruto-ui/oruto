package org.glavo.oruto.print;

import org.glavo.oruto.base.geometry.Size;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Per-page physical size, margins, fitting mode, and background fill configuration.
@SuppressWarnings("exports")
@NotNullByDefault
public record PageOptions(PageSize size, PageMargins margins, PageFitMode fitMode, boolean paintBackground) {
    /// Validates non-null options and positive printable area.
    public PageOptions {
        Objects.requireNonNull(size);
        Objects.requireNonNull(margins);
        Objects.requireNonNull(fitMode);
        if (size.widthPt() - margins.leftPt() - margins.rightPt() <= 0f
                || size.heightPt() - margins.topPt() - margins.bottomPt() <= 0f) {
            throw new IllegalArgumentException("Margins leave no printable area");
        }
    }

    /// Creates a borderless page matching a logical viewport at 96 DPI ({@code 0.75 pt/px}).
    public static PageOptions exactViewport(Size logicalSize) {
        return new PageOptions(PageSize.ofLogicalPixels(logicalSize.width(), logicalSize.height()),
                PageMargins.ZERO, PageFitMode.ACTUAL_SIZE, true);
    }

    /// Creates a page fitting the scene inside standard half-inch margins.
    public static PageOptions fit(PageSize size) {
        return new PageOptions(size, PageMargins.STANDARD, PageFitMode.FIT_CONTAIN, true);
    }

    /// Creates options with background painting enabled.
    public static PageOptions of(PageSize size, PageMargins margins, PageFitMode fitMode) {
        return new PageOptions(size, margins, fitMode, true);
    }
}
