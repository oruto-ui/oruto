package org.glavo.oruto.charts.trace;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.scale.YAxisSlot;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Reference threshold line or shaded zone overlaid across a Cartesian plot area.
@NotNullByDefault
public final class ReferenceAnnotation {
    /// Visual geometry kind of a reference annotation.
    @NotNullByDefault
    public enum Kind {
        /// Horizontal dashed threshold line at a single Y coordinate.
        HORIZONTAL_LINE,
        /// Vertical dashed reference line at a single X coordinate.
        VERTICAL_LINE,
        /// Shaded horizontal band spanning {@code [start, end]} on Y.
        HORIZONTAL_BAND,
        /// Shaded vertical band spanning {@code [start, end]} on X.
        VERTICAL_BAND
    }

    /// Annotation geometry kind.
    private final Kind kind;
    /// Primary coordinate (or lower bound for bands).
    private final double start;
    /// Upper bound for bands (equal to {@link #start} for lines).
    private final double end;
    /// Optional pill/caption label.
    private final String label;
    /// Line or fill tint color.
    private final Color color;
    /// Associated vertical axis slot for horizontal annotations.
    private final YAxisSlot yAxis;

    /// Constructs a frozen annotation.
    private ReferenceAnnotation(Kind kind, double start, double end, String label, Color color, YAxisSlot yAxis) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.start = start;
        this.end = end;
        this.label = Objects.requireNonNull(label, "label");
        this.color = Objects.requireNonNull(color, "color");
        this.yAxis = Objects.requireNonNull(yAxis, "yAxis");
    }

    /// Creates a dashed horizontal threshold line at {@code y}.
    public static ReferenceAnnotation horizontalLine(double y, String label, Color color) {
        return new ReferenceAnnotation(Kind.HORIZONTAL_LINE, y, y, label, color, YAxisSlot.PRIMARY);
    }

    /// Creates a dashed vertical reference line at {@code x}.
    public static ReferenceAnnotation verticalLine(double x, String label, Color color) {
        return new ReferenceAnnotation(Kind.VERTICAL_LINE, x, x, label, color, YAxisSlot.PRIMARY);
    }

    /// Creates a shaded horizontal band spanning {@code [yMin, yMax]}.
    public static ReferenceAnnotation horizontalBand(double yMin, double yMax, String label, Color fill) {
        return new ReferenceAnnotation(Kind.HORIZONTAL_BAND, Math.min(yMin, yMax), Math.max(yMin, yMax),
                label, fill, YAxisSlot.PRIMARY);
    }

    /// Creates a shaded vertical band spanning {@code [xMin, xMax]}.
    public static ReferenceAnnotation verticalBand(double xMin, double xMax, String label, Color fill) {
        return new ReferenceAnnotation(Kind.VERTICAL_BAND, Math.min(xMin, xMax), Math.max(xMin, xMax),
                label, fill, YAxisSlot.PRIMARY);
    }

    /// Annotation kind.
    public Kind kind() { return kind; }
    /// Primary coordinate or lower band bound.
    public double start() { return start; }
    /// Upper band bound (equals {@link #start()} for lines).
    public double end() { return end; }
    /// Annotation caption label (empty if none).
    public String label() { return label; }
    /// Stroke or fill color.
    public Color color() { return color; }
    /// Target vertical axis slot.
    public YAxisSlot yAxis() { return yAxis; }

    /// Returns a copy bound to {@code slot}.
    public ReferenceAnnotation yAxis(YAxisSlot slot) {
        return new ReferenceAnnotation(kind, start, end, label, color, slot);
    }
}
