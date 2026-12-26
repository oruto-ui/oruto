package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.ChartPalette;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable specification for a Radar or Polar chart.
@NotNullByDefault
public final class PolarChartModel {
    private final String title;
    private final String subtitle;
    private final @Nullable CategoryColumn categories;
    private final @Nullable AxisRange radialRange;
    private final int radialTickCount;
    private final PolarGridStyle gridStyle;
    private final float startAngleDegrees;
    private final @Unmodifiable List<PolarTrace> traces;
    private final ChartPalette palette;
    private final LegendPosition legendPosition;

    private PolarChartModel(Builder b) {
        this.title = b.title;
        this.subtitle = b.subtitle;
        this.categories = b.categories;
        this.radialRange = b.radialRange;
        this.radialTickCount = Math.max(2, b.radialTickCount);
        this.gridStyle = b.gridStyle != null ? b.gridStyle
                : (b.categories != null ? PolarGridStyle.POLYGON : PolarGridStyle.CIRCLE);
        this.startAngleDegrees = b.startAngleDegrees;
        this.traces = List.copyOf(b.traces);
        this.palette = b.palette;
        this.legendPosition = b.legendPosition;
    }

    public static Builder builder() { return new Builder(); }

    public String title() { return title; }
    public String subtitle() { return subtitle; }
    public @Nullable CategoryColumn categories() { return categories; }
    public @Nullable AxisRange radialRange() { return radialRange; }
    public int radialTickCount() { return radialTickCount; }
    public PolarGridStyle gridStyle() { return gridStyle; }
    public float startAngleDegrees() { return startAngleDegrees; }
    public @Unmodifiable List<PolarTrace> traces() { return traces; }
    public ChartPalette palette() { return palette; }
    public LegendPosition legendPosition() { return legendPosition; }

    public Color colorOf(int i) {
        @Nullable Color explicit = traces.get(i).color();
        return explicit != null ? explicit : palette.colorAt(i);
    }

    /// Fluent immutable builder for {@link PolarChartModel}.
    @NotNullByDefault
    public static final class Builder {
        /// Starts with the default chart settings and no data.
        public Builder() {}

        private String title = "";
        private String subtitle = "";
        private @Nullable CategoryColumn categories;
        private @Nullable AxisRange radialRange;
        private int radialTickCount = 4;
        private @Nullable PolarGridStyle gridStyle;
        private float startAngleDegrees = -90f;
        private final List<PolarTrace> traces = new ArrayList<>();
        private ChartPalette palette = ChartPalette.OKABE_ITO;
        private LegendPosition legendPosition = LegendPosition.TOP;

        public Builder title(String v) { this.title = Objects.requireNonNull(v); return this; }
        public Builder subtitle(String v) { this.subtitle = Objects.requireNonNull(v); return this; }
        public Builder categories(@Nullable CategoryColumn c) { this.categories = c; return this; }
        public Builder radialRange(@Nullable AxisRange r) { this.radialRange = r; return this; }
        public Builder radialTickCount(int count) { this.radialTickCount = count; return this; }
        public Builder gridStyle(PolarGridStyle style) { this.gridStyle = Objects.requireNonNull(style); return this; }
        public Builder startAngleDegrees(float deg) { this.startAngleDegrees = deg; return this; }
        public Builder addTrace(PolarTrace trace) { this.traces.add(Objects.requireNonNull(trace)); return this; }
        public Builder palette(ChartPalette p) { this.palette = Objects.requireNonNull(p); return this; }
        public Builder legendPosition(LegendPosition pos) { this.legendPosition = Objects.requireNonNull(pos); return this; }

        public PolarChartModel build() { return new PolarChartModel(this); }
    }
}
