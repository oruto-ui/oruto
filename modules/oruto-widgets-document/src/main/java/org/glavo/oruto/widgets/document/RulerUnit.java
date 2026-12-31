package org.glavo.oruto.widgets.document;

import org.jetbrains.annotations.NotNullByDefault;

/// Measurement unit rendered on {@link DocumentRuler}.
@NotNullByDefault
public enum RulerUnit {
    /// Centimeters (`96 / 2.54` logical px per cm).
    CENTIMETERS(96f / 2.54f, "cm", 2),
    /// Inches (`96` logical px per inch).
    INCHES(96f, "in", 4),
    /// PDF points (`4 / 3` logical px per pt).
    POINTS(4f / 3f, "pt", 2);

    /// Logical pixels (96 DPI) per major unit.
    private final float pixelsPerUnit;
    /// Short display suffix.
    private final String suffix;
    /// Minor subdivisions per major unit tick.
    private final int subdivisions;

    /// Initializes ruler unit geometry.
    RulerUnit(float pixelsPerUnit, String suffix, int subdivisions) {
        this.pixelsPerUnit = pixelsPerUnit;
        this.suffix = suffix;
        this.subdivisions = subdivisions;
    }

    /// Logical pixels per major unit tick at 100% zoom.
    public float pixelsPerUnit() { return pixelsPerUnit; }

    /// Display abbreviation.
    public String suffix() { return suffix; }

    /// Number of minor subdivisions per major unit interval.
    public int subdivisions() { return subdivisions; }
}
