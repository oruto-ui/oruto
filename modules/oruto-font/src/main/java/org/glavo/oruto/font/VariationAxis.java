package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
/// User-space range and naming metadata in fvar order.
@NotNullByDefault
public record VariationAxis(TableTag tag, float minValue, float defaultValue, float maxValue, int flags, int nameId) {
    /// Registered weight axis.
    public static final TableTag WGHT = TableTag.of("wght");
    /// Registered width axis.
    public static final TableTag WDTH = TableTag.of("wdth");
    /// Registered slant axis.
    public static final TableTag SLNT = TableTag.of("slnt");
    /// Registered italic axis.
    public static final TableTag ITAL = TableTag.of("ital");
    /// Registered optical size axis.
    public static final TableTag OPSZ = TableTag.of("opsz");

    /// Maps the asymmetric user range onto the normalized unit interval.
    float normalize(float value) {
        float x = Math.clamp(value, minValue, maxValue);
        if (x == defaultValue) return 0;
        return (x - defaultValue) / (x < defaultValue ? defaultValue - minValue : maxValue - defaultValue);
    }
}
