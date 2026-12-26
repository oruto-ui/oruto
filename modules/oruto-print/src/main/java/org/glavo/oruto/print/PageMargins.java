package org.glavo.oruto.print;

import org.jetbrains.annotations.NotNullByDefault;

/// Non-negative page margins in PDF points.
@SuppressWarnings("exports")
@NotNullByDefault
public record PageMargins(float topPt, float rightPt, float bottomPt, float leftPt) {
    /// Zero margins on all four sides.
    public static final PageMargins ZERO = all(0f);
    /// Standard half-inch ({@code 36 pt}) margins on all four sides.
    public static final PageMargins STANDARD = all(36f);

    /// Validates non-negative finite margins.
    public PageMargins {
        if (!Float.isFinite(topPt) || !Float.isFinite(rightPt) || !Float.isFinite(bottomPt) || !Float.isFinite(leftPt)
                || topPt < 0f || rightPt < 0f || bottomPt < 0f || leftPt < 0f) {
            throw new IllegalArgumentException("Page margins must be non-negative and finite");
        }
    }

    /// Uniform margins on all four sides.
    public static PageMargins all(float pt) {
        return new PageMargins(pt, pt, pt, pt);
    }

    /// Symmetric vertical and horizontal margins.
    public static PageMargins symmetric(float verticalPt, float horizontalPt) {
        return new PageMargins(verticalPt, horizontalPt, verticalPt, horizontalPt);
    }
}
