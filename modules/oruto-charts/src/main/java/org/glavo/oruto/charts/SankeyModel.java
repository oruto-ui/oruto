package org.glavo.oruto.charts;

import org.glavo.oruto.charts.scale.ChartPalette;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable specification for a {@link SankeyChartWidget}.
@NotNullByDefault
public final class SankeyModel {
    private final String title;
    private final String subtitle;
    private final @Unmodifiable List<SankeyNode> nodes;
    private final @Unmodifiable List<SankeyLink> links;
    private final float nodeWidth;
    private final float nodePadding;
    private final float linkOpacity;
    private final ChartPalette palette;
    private final @Nullable DoubleFunction<String> valueFormatter;

    private SankeyModel(Builder b) {
        this.title = b.title;
        this.subtitle = b.subtitle;
        this.nodes = List.copyOf(b.nodes);
        this.links = List.copyOf(b.links);
        this.nodeWidth = Math.max(4f, b.nodeWidth);
        this.nodePadding = Math.max(2f, b.nodePadding);
        this.linkOpacity = Math.clamp(b.linkOpacity, 0.05f, 1f);
        this.palette = b.palette;
        this.valueFormatter = b.valueFormatter;

        var ids = new HashSet<String>(nodes.size() * 2);
        for (var n : nodes) {
            if (!ids.add(n.id())) throw new IllegalArgumentException("Duplicate SankeyNode id: " + n.id());
        }
        for (var l : links) {
            if (!ids.contains(l.sourceId())) throw new IllegalArgumentException("Unknown Sankey sourceId: " + l.sourceId());
            if (!ids.contains(l.targetId())) throw new IllegalArgumentException("Unknown Sankey targetId: " + l.targetId());
        }
    }

    public static Builder builder() { return new Builder(); }

    public String title() { return title; }
    public String subtitle() { return subtitle; }
    public @Unmodifiable List<SankeyNode> nodes() { return nodes; }
    public @Unmodifiable List<SankeyLink> links() { return links; }
    public float nodeWidth() { return nodeWidth; }
    public float nodePadding() { return nodePadding; }
    public float linkOpacity() { return linkOpacity; }
    public ChartPalette palette() { return palette; }
    public @Nullable DoubleFunction<String> valueFormatter() { return valueFormatter; }

    /// Fluent builder for {@link SankeyModel}.
    @NotNullByDefault
    public static final class Builder {
        /// Starts with the default chart settings and no data.
        public Builder() {}

        private String title = "";
        private String subtitle = "";
        private final List<SankeyNode> nodes = new ArrayList<>();
        private final List<SankeyLink> links = new ArrayList<>();
        private float nodeWidth = 16f;
        private float nodePadding = 14f;
        private float linkOpacity = 0.38f;
        private ChartPalette palette = ChartPalette.ORUTO_MODERN;
        private @Nullable DoubleFunction<String> valueFormatter;

        public Builder title(String v) { this.title = Objects.requireNonNull(v); return this; }
        public Builder subtitle(String v) { this.subtitle = Objects.requireNonNull(v); return this; }
        public Builder addNode(SankeyNode node) { this.nodes.add(Objects.requireNonNull(node)); return this; }
        public Builder nodes(List<SankeyNode> list) { this.nodes.clear(); list.forEach(this::addNode); return this; }
        public Builder addLink(SankeyLink link) { this.links.add(Objects.requireNonNull(link)); return this; }
        public Builder links(List<SankeyLink> list) { this.links.clear(); list.forEach(this::addLink); return this; }
        public Builder nodeWidth(float px) { this.nodeWidth = px; return this; }
        public Builder nodePadding(float px) { this.nodePadding = px; return this; }
        public Builder linkOpacity(float a) { this.linkOpacity = a; return this; }
        public Builder palette(ChartPalette p) { this.palette = Objects.requireNonNull(p); return this; }
        public Builder valueFormatter(@Nullable DoubleFunction<String> f) { this.valueFormatter = f; return this; }

        public SankeyModel build() { return new SankeyModel(this); }
    }
}
