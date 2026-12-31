package org.glavo.oruto.charts;

import org.glavo.oruto.charts.scale.ChartPalette;
import java.util.HashSet;
import java.util.Objects;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable specification for a squarified {@link TreemapChartWidget}.
@NotNullByDefault
public final class TreemapModel {
    private final String title;
    private final String subtitle;
    private final TreemapNode root;
    private final ChartPalette palette;
    private final float padding;
    private final float headerHeight;
    private final float cornerRadius;
    private final @Nullable DoubleFunction<String> valueFormatter;
    private final boolean enableDrillDown;

    private TreemapModel(Builder b) {
        this.title = b.title;
        this.subtitle = b.subtitle;
        this.root = Objects.requireNonNull(b.root, "root");
        TreemapNode.validateUniqueIds(this.root, new HashSet<>());
        this.palette = b.palette;
        this.padding = Math.max(0f, b.padding);
        this.headerHeight = Math.max(0f, b.headerHeight);
        this.cornerRadius = Math.max(0f, b.cornerRadius);
        this.valueFormatter = b.valueFormatter;
        this.enableDrillDown = b.enableDrillDown;
    }

    public static Builder builder(TreemapNode root) { return new Builder(root); }

    public String title() { return title; }
    public String subtitle() { return subtitle; }
    public TreemapNode root() { return root; }
    public ChartPalette palette() { return palette; }
    public float padding() { return padding; }
    public float headerHeight() { return headerHeight; }
    public float cornerRadius() { return cornerRadius; }
    public @Nullable DoubleFunction<String> valueFormatter() { return valueFormatter; }
    public boolean enableDrillDown() { return enableDrillDown; }

    /// Fluent builder for {@link TreemapModel}.
    @NotNullByDefault
    public static final class Builder {
        private String title = "";
        private String subtitle = "";
        private final TreemapNode root;
        private ChartPalette palette = ChartPalette.ORUTO_MODERN;
        private float padding = 3f;
        private float headerHeight = 20f;
        private float cornerRadius = 4f;
        private @Nullable DoubleFunction<String> valueFormatter;
        private boolean enableDrillDown = true;

        private Builder(TreemapNode root) { this.root = Objects.requireNonNull(root, "root"); }

        public Builder title(String v) { this.title = Objects.requireNonNull(v); return this; }
        public Builder subtitle(String v) { this.subtitle = Objects.requireNonNull(v); return this; }
        public Builder palette(ChartPalette p) { this.palette = Objects.requireNonNull(p); return this; }
        public Builder padding(float px) { this.padding = px; return this; }
        public Builder headerHeight(float px) { this.headerHeight = px; return this; }
        public Builder cornerRadius(float px) { this.cornerRadius = px; return this; }
        public Builder valueFormatter(@Nullable DoubleFunction<String> f) { this.valueFormatter = f; return this; }
        public Builder enableDrillDown(boolean enabled) { this.enableDrillDown = enabled; return this; }

        public TreemapModel build() { return new TreemapModel(this); }
    }
}
