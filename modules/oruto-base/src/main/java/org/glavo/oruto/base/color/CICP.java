package org.glavo.oruto.base.color;

import org.jetbrains.annotations.NotNullByDefault;

/// H.273 coding-independent code points, including unassigned byte values.
@NotNullByDefault
public record CICP(int colorPrimaries, int transferCharacteristics, int matrixCoefficients, boolean fullRange) {
    /// Full-range SRGB RGB.
    public static final CICP SRGB = new CICP(1, 13, 0, true);
    /// Full-range LINEAR SRGB RGB.
    public static final CICP LINEAR_SRGB = new CICP(1, 8, 0, true);
    /// Full-range DISPLAY P3 RGB.
    public static final CICP DISPLAY_P3 = new CICP(12, 13, 0, true);
    /// Full-range REC2020 RGB.
    public static final CICP REC2020 = new CICP(9, 14, 0, true);
    /// Full-range REC2100 PQ RGB.
    public static final CICP REC2100_PQ = new CICP(9, 16, 0, true);
    /// Full-range REC2100 HLG RGB.
    public static final CICP REC2100_HLG = new CICP(9, 18, 0, true);

    /// Requires unsigned byte code points.
    public CICP {
        if (((colorPrimaries | transferCharacteristics | matrixCoefficients) & ~255) != 0) {
            throw new IllegalArgumentException("CICP code point outside 0..255");
        }
    }
}
