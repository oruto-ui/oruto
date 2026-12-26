package org.glavo.oruto.base.color;

import org.jetbrains.annotations.NotNullByDefault;

/// H.273 coding-independent code points, including unassigned byte values.
@SuppressWarnings("exports")
@NotNullByDefault
public record Cicp(int colorPrimaries, int transferCharacteristics, int matrixCoefficients, boolean fullRange) {
    /// Full-range SRGB RGB.
    public static final Cicp SRGB = new Cicp(1, 13, 0, true);
    /// Full-range LINEAR SRGB RGB.
    public static final Cicp LINEAR_SRGB = new Cicp(1, 8, 0, true);
    /// Full-range DISPLAY P3 RGB.
    public static final Cicp DISPLAY_P3 = new Cicp(12, 13, 0, true);
    /// Full-range REC2020 RGB.
    public static final Cicp REC2020 = new Cicp(9, 14, 0, true);
    /// Full-range REC2100 PQ RGB.
    public static final Cicp REC2100_PQ = new Cicp(9, 16, 0, true);
    /// Full-range REC2100 HLG RGB.
    public static final Cicp REC2100_HLG = new Cicp(9, 18, 0, true);

    /// Requires unsigned byte code points.
    public Cicp {
        if (((colorPrimaries | transferCharacteristics | matrixCoefficients) & ~255) != 0) {
            throw new IllegalArgumentException("CICP code point outside 0..255");
        }
    }
}
