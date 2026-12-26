package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.scale.ChartPalette;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable specification for a Pie or Donut chart.
@NotNullByDefault
public final class PieChartModel {
    private final String title;
    private final String subtitle;
    private final @Unmodifiable List<PieSlice> slices;
    private final float holeRatio;
    private final String centerTitle;
    private final String centerSubtitle;
    private final float startAngleDegrees;
    private final float padAngleDegrees;
    private final float pullOnHover;
    private final float pullOnSelect;
    private final boolean showLabels;
    private final ChartPalette palette;
    private final LegendPosition legendPosition;
    private final @Nullable DoubleFunction<String> valueFormatter;

    private PieChartModel(Builder b) {
        this.title = b.title;
        this.subtitle = b.subtitle;
        this.slices = List.copyOf(b.slices);
        this.holeRatio = Math.clamp(b.holeRatio, 0f, 0.85f);
        this.centerTitle = b.centerTitle;
        this.centerSubtitle = b.centerSubtitle;
        this.startAngleDegrees = b.startAngleDegrees;
        this.padAngleDegrees = Math.clamp(b.padAngleDegrees, 0f, 10f);
        this.pullOnHover = Math.max(0f, b.pullOnHover);
        this.pullOnSelect = Math.max(0f, b.pullOnSelect);
        this.showLabels = b.showLabels;
        this.palette = b.palette;
        this.legendPosition = b.legendPosition;
        this.valueFormatter = b.valueFormatter;
    }

    public static Builder builder() { return new Builder(); }

    public String title() { return title; }
    public String subtitle() { return subtitle; }
    public @Unmodifiable List<PieSlice> slices() { return slices; }
    public float holeRatio() { return holeRatio; }
    public String centerTitle() { return centerTitle; }
    public String centerSubtitle() { return centerSubtitle; }
    public float startAngleDegrees() { return startAngleDegrees; }
    public float padAngleDegrees() { return padAngleDegrees; }
    public float pullOnHover() { return pullOnHover; }
    public float pullOnSelect() { return pullOnSelect; }
    public boolean showLabels() { return showLabels; }
    public ChartPalette palette() { return palette; }
    public LegendPosition legendPosition() { return legendPosition; }
    public @Nullable DoubleFunction<String> valueFormatter() { return valueFormatter; }

    /// Resolves effective color for slice index {@code i}.
    public Color colorOf(int i) {
        @Nullable Color explicit = slices.get(i).color();
        return explicit != null ? explicit : palette.colorAt(i);
    }

    /// Fluent immutable builder for {@link PieChartModel}.
    @NotNullByDefault
    public static final class Builder {
        /// Starts with the default chart settings and no data.
        public Builder() {}

        private String title = "";
        private String subtitle = "";
        private final List<PieSlice> slices = new ArrayList<>();
        private float holeRatio;
        private String centerTitle = "";
        private String centerSubtitle = "";
        private float startAngleDegrees = -90f;
        private float padAngleDegrees = 1.2f;
        private float pullOnHover = 6f;
        private float pullOnSelect = 10f;
        private boolean showLabels = true;
        private ChartPalette palette = ChartPalette.OKABE_ITO;
        private LegendPosition legendPosition = LegendPosition.RIGHT;
        private @Nullable DoubleFunction<String> valueFormatter;

        public Builder title(String v) { this.title = Objects.requireNonNull(v); return this; }
        public Builder subtitle(String v) { this.subtitle = Objects.requireNonNull(v); return this; }
        public Builder addSlice(PieSlice slice) { this.slices.add(Objects.requireNonNull(slice)); return this; }
        public Builder slices(List<PieSlice> list) { this.slices.clear(); list.forEach(this::addSlice); return this; }
        public Builder holeRatio(float ratio) { this.holeRatio = ratio; return this; }
        public Builder centerTitle(String v) { this.centerTitle = Objects.requireNonNull(v); return this; }
        public Builder centerSubtitle(String v) { this.centerSubtitle = Objects.requireNonNull(v); return this; }
        public Builder startAngleDegrees(float deg) { this.startAngleDegrees = deg; return this; }
        public Builder padAngleDegrees(float deg) { this.padAngleDegrees = deg; return this; }
        public Builder pullOnHover(float px) { this.pullOnHover = px; return this; }
        public Builder pullOnSelect(float px) { this.pullOnSelect = px; return this; }
        public Builder showLabels(boolean show) { this.showLabels = show; return this; }
        public Builder palette(ChartPalette p) { this.palette = Objects.requireNonNull(p); return this; }
        public Builder legendPosition(LegendPosition pos) { this.legendPosition = Objects.requireNonNull(pos); return this; }
        public Builder valueFormatter(@Nullable DoubleFunction<String> f) { this.valueFormatter = f; return this; }

        public PieChartModel build() { return new PieChartModel(this); }
    }
}
