package org.glavo.oruto.base.color;

import org.jetbrains.annotations.NotNullByDefault;

/// RGB encoding and dynamic range.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ColorSpace {
    /// Standard sRGB.
    SRGB(Cicp.SRGB),
    /// Linear light with sRGB primaries.
    LINEAR_SRGB(Cicp.LINEAR_SRGB),
    /// P3 primaries with the sRGB transfer curve.
    DISPLAY_P3(Cicp.DISPLAY_P3),
    /// BT.2020 SDR.
    REC2020(Cicp.REC2020),
    /// Extended-range linear sRGB (scRGB).
    EXTENDED_LINEAR_SRGB(Cicp.LINEAR_SRGB),
    /// BT.2100 perceptual quantizer.
    REC2100_PQ(Cicp.REC2100_PQ),
    /// BT.2100 hybrid log-gamma.
    REC2100_HLG(Cicp.REC2100_HLG);

    /// Full-range RGB metadata.
    private final Cicp cicp;

    /// Associates the encoding with its code points.
    ColorSpace(Cicp cicp) {
        this.cicp = cicp;
    }

    /// Returns the corresponding CICP tuple.
    public Cicp cicp() {
        return cicp;
    }

    /// Reports a linear-light encoding.
    public boolean isLinear() {
        return cicp.transferCharacteristics() == 8;
    }

    /// Reports a gamut extending beyond standard sRGB.
    public boolean isWideGamut() {
        return this != SRGB && this != LINEAR_SRGB;
    }

    /// Reports support for extended luminance.
    public boolean isHdr() {
        return this == EXTENDED_LINEAR_SRGB || this == REC2100_PQ || this == REC2100_HLG;
    }
}
