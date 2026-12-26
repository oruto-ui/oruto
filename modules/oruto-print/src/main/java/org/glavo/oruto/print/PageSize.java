package org.glavo.oruto.print;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical page dimensions in PDF points ({@code 1 pt = 1/72 inch}).
@SuppressWarnings("exports")
@NotNullByDefault
public record PageSize(float widthPt, float heightPt) {
    /// ISO A4 portrait page size ({@code 210 x 297 mm}).
    public static final PageSize A4 = new PageSize(595.28f, 841.89f);
    /// ISO A3 portrait page size ({@code 297 x 420 mm}).
    public static final PageSize A3 = new PageSize(841.89f, 1190.55f);
    /// US Letter portrait page size ({@code 8.5 x 11 in}).
    public static final PageSize LETTER = new PageSize(612f, 792f);
    /// US Legal portrait page size ({@code 8.5 x 14 in}).
    public static final PageSize LEGAL = new PageSize(612f, 1008f);

    /// Validates positive finite point dimensions.
    public PageSize {
        if (!Float.isFinite(widthPt) || !Float.isFinite(heightPt) || widthPt <= 0f || heightPt <= 0f) {
            throw new IllegalArgumentException("Page size must be positive and finite");
        }
    }

    /// Converts millimeter dimensions to PDF points.
    public static PageSize ofMillimeters(float widthMm, float heightMm) {
        return new PageSize(widthMm * 72f / 25.4f, heightMm * 72f / 25.4f);
    }

    /// Converts inch dimensions to PDF points.
    public static PageSize ofInches(float widthIn, float heightIn) {
        return new PageSize(widthIn * 72f, heightIn * 72f);
    }

    /// Converts standard 96 DPI logical pixels to PDF points ({@code 0.75 pt/px}).
    public static PageSize ofLogicalPixels(float widthPx, float heightPx) {
        return new PageSize(widthPx * 0.75f, heightPx * 0.75f);
    }

    /// Returns a landscape-oriented copy where {@code widthPt >= heightPt}.
    public PageSize landscape() {
        return widthPt >= heightPt ? this : new PageSize(heightPt, widthPt);
    }

    /// Returns a portrait-oriented copy where {@code heightPt >= widthPt}.
    public PageSize portrait() {
        return heightPt >= widthPt ? this : new PageSize(heightPt, widthPt);
    }
}
