package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
/// A finite user-space coordinate for a registered or custom axis.
@NotNullByDefault
public record VariationSetting(TableTag tag, float value) {
    /// Rejects nonfinite coordinates.
    public VariationSetting {
        java.util.Objects.requireNonNull(tag);
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid variation coordinate");
    }
    /// Typographic weight.
    public static VariationSetting weight(float value) { return new VariationSetting(VariationAxis.WGHT, value); }
    /// Width percentage.
    public static VariationSetting width(float value) { return new VariationSetting(VariationAxis.WDTH, value); }
    /// Slant angle.
    public static VariationSetting slant(float value) { return new VariationSetting(VariationAxis.SLNT, value); }
    /// Optical point size.
    public static VariationSetting opticalSize(float value) { return new VariationSetting(VariationAxis.OPSZ, value); }
}
