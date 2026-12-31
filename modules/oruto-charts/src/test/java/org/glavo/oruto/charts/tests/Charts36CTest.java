package org.glavo.oruto.charts.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.charts.CartesianChartWidget;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.ChartRenderer;
import org.glavo.oruto.charts.ChartViewState;
import org.glavo.oruto.charts.LegendPosition;
import org.glavo.oruto.charts.PieChartWidget;
import org.glavo.oruto.charts.PieChartModel;
import org.glavo.oruto.charts.PieSlice;
import org.glavo.oruto.charts.PolarChartWidget;
import org.glavo.oruto.charts.PolarChartModel;
import org.glavo.oruto.charts.PolarGridStyle;
import org.glavo.oruto.charts.PolarTrace;
import org.glavo.oruto.charts.SankeyChartWidget;
import org.glavo.oruto.charts.SankeyLayout;
import org.glavo.oruto.charts.SankeyLink;
import org.glavo.oruto.charts.SankeyModel;
import org.glavo.oruto.charts.SankeyNode;
import org.glavo.oruto.charts.SquarifiedTreemapLayout;
import org.glavo.oruto.charts.TreemapChartWidget;
import org.glavo.oruto.charts.TreemapModel;
import org.glavo.oruto.charts.TreemapNode;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.ChartPalette;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.trace.ContourTrace;
import org.glavo.oruto.charts.trace.WaterfallMeasure;
import org.glavo.oruto.charts.trace.WaterfallTrace;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Unit, layout invariant, interaction, and full vector PDF round-trip tests for Slice 36C charts.
@NotNullByDefault
final class Charts36CTest {
    private static HeadlessTestPlatform host() {
        return ChartTestSupport.host(800, 560);
    }

    /// Verifies Waterfall RELATIVE, TOTAL, and ABSOLUTE accumulation and autoscale coverage.
    @Test void waterfallAccumulationAndRender() {
        var labels = CategoryColumn.of("Start", "Gain", "Dip", "Reset", "Final");
        var vals = DoubleColumn.of(100, 40, -160, 50, 0);
        var measures = List.of(WaterfallMeasure.ABSOLUTE, WaterfallMeasure.RELATIVE,
                WaterfallMeasure.RELATIVE, WaterfallMeasure.ABSOLUTE, WaterfallMeasure.TOTAL);
        var wf = WaterfallTrace.of("Budget", labels, vals, measures).showValues(true);

        assertEquals(0.0, wf.barStart(0));
        assertEquals(100.0, wf.barEnd(0));
        assertEquals(100.0, wf.barStart(1));
        assertEquals(140.0, wf.barEnd(1));
        assertEquals(140.0, wf.barStart(2));
        assertEquals(-20.0, wf.barEnd(2));
        assertEquals(0.0, wf.barStart(3));
        assertEquals(50.0, wf.barEnd(3));
        assertEquals(0.0, wf.barStart(4));
        assertEquals(50.0, wf.barEnd(4));

        var model = CartesianPlotModel.builder().title("Waterfall").addTrace(wf).build();
        var auto = model.computeAutoRanges(Set.of());
        assertTrue(auto.y().min() <= -20.0 && auto.y().max() >= 140.0);

        DisplayList dl = ChartRenderer.renderDisplayList(model, new Size(640, 320),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH, ChartViewState.DEFAULT);
        assertFalse(dl.isEmpty());
    }

    /// Verifies Marching Squares ContourTrace with twin Gaussian peaks, NaN hole, filled/line modes, and interpolation.
    @Test void contourMarchingSquaresAndInterpolation() {
        int n = 20;
        double[] xs = new double[n];
        double[] ys = new double[n];
        double[] z = new double[n * n];
        for (int i = 0; i < n; i++) {
            xs[i] = i;
            ys[i] = i;
        }
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < n; c++) {
                double d1 = (c - 6) * (c - 6) + (r - 6) * (r - 6);
                double d2 = (c - 14) * (c - 14) + (r - 13) * (r - 13);
                z[r * n + c] = Math.exp(-d1 / 18.0) + 0.85 * Math.exp(-d2 / 22.0);
            }
        }
        z[5 * n + 5] = Double.NaN;

        var filledContour = ContourTrace.of("Peaks", DoubleColumn.ofUnsafe(xs), DoubleColumn.ofUnsafe(ys),
                DoubleColumn.ofUnsafe(z)).levels(8).colorScale(ColorScale.VIRIDIS).filled(true).showLines(true);
        var geom = filledContour.geometry();
        assertFalse(geom.bands().isEmpty(), "Expected filled Marching Squares band polygons");
        assertFalse(geom.segments().isEmpty(), "Expected Marching Squares isoline segments");
        assertTrue(filledContour.interpolateAt(6.0, 6.0) > 0.9, "Peak interpolation should be near 1.0");
        assertTrue(Double.isNaN(filledContour.interpolateAt(5.0, 5.0)), "NaN corner must yield NaN");

        var modelFilled = CartesianPlotModel.builder().addTrace(filledContour).build();
        assertFalse(ChartRenderer.renderDisplayList(modelFilled, new Size(640, 360),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH, ChartViewState.DEFAULT).isEmpty());

        var modelLinesOnly = CartesianPlotModel.builder().addTrace(filledContour.filled(false)).build();
        assertFalse(ChartRenderer.renderDisplayList(modelLinesOnly, new Size(640, 360),
                Themes.light(), TestFonts.chain(), Locale.ENGLISH, ChartViewState.DEFAULT).isEmpty());

        // Saddle cell (10, 0, 10, 0): 4-triangle fan clipping emits convex polygons <= 5 vertices matching MS.
        var saddle = ContourTrace.of("Saddle", DoubleColumn.of(0.0, 1.0), DoubleColumn.of(0.0, 1.0),
                        DoubleColumn.of(10.0, 0.0, 0.0, 10.0))
                .levels(2).filled(true).showLines(true);
        var saddleGeom = saddle.geometry();
        assertFalse(saddleGeom.bands().isEmpty());
        for (var band : saddleGeom.bands()) {
            assertTrue(band.xs().length <= 5, "Center-fan clipped triangle must have <= 5 vertices, got " + band.xs().length);
        }
    }

    /// Verifies Pie/Donut selection and legend toggle/isolate.
    @Test void pieDonutSelectionAndLegend() {
        try (var app = host()) {
            var model = PieChartModel.builder()
                    .title("Subsystems")
                    .holeRatio(0.55f)
                    .centerTitle("100%")
                    .addSlice(PieSlice.of("core", "Core", 40))
                    .addSlice(PieSlice.of("gpu", "GPU", 35))
                    .addSlice(PieSlice.of("text", "Text", 25))
                    .build();
            var picked = new AtomicReference<@Nullable PieSlice>();
            var chart = PieChartWidget.of(model).onSliceSelect(picked::set);
            app.mount(ChartTestSupport.withEnv(chart));
            app.commit();

            Rect b = ChartTestSupport.bounds(app, chart);
            // Click top-right slice (Core, starts at -90 deg).
            ChartTestSupport.pointer(app, PointerAction.DOWN, b.x() + b.width() * 0.45f, b.y() + b.height() * 0.30f, 0f, 1, 1, 500_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, b.x() + b.width() * 0.45f, b.y() + b.height() * 0.30f, 0f, 1, 0, 510_000_000L);
            assertNotNull(picked.get());
            assertEquals("core", picked.get().id());

            // Click first legend item on right to toggle hidden.
            float lx = b.maxX() - 40f;
            float ly = b.y() + 44f;
            ChartTestSupport.pointer(app, PointerAction.DOWN, lx, ly, 0f, 1, 1, 1_000_000_000L);
            ChartTestSupport.pointer(app, PointerAction.UP, lx, ly, 0f, 1, 0, 1_010_000_000L);
            assertTrue(chart.hiddenSliceIds().contains("core"));

            ChartTestSupport.assertValidPDF(chart.snapshotScene(new Size(520, 340)), "PieChartWidget");

            // Verify TOP and BOTTOM legends render cleanly too.
            for (var pos : List.of(LegendPosition.TOP, LegendPosition.BOTTOM)) {
                var posChart = PieChartWidget.of(PieChartModel.builder()
                        .title("Legend " + pos)
                        .legendPosition(pos)
                        .addSlice(PieSlice.of("a", "Alpha", 60))
                        .addSlice(PieSlice.of("b", "Beta", 40))
                        .build());
                app.mount(ChartTestSupport.withEnv(posChart));
                app.commit();
                ChartTestSupport.assertValidPDF(posChart.snapshotScene(new Size(480, 300)), "PieChartWidget " + pos);
            }
        }
    }

    /// Verifies Polar/Radar polygon & circle grids, initial visibility, legend positions, and PDF export.
    @Test void polarChartPolygonCircleAndPDF() {
        try (var app = host()) {
            var cats = CategoryColumn.of("Speed", "Memory", "Latency", "Portability", "Vector");
            var model = PolarChartModel.builder()
                    .title("Backends")
                    .categories(cats)
                    .gridStyle(PolarGridStyle.POLYGON)
                    .legendPosition(LegendPosition.RIGHT)
                    .addTrace(PolarTrace.of("Vulkan", DoubleColumn.of(95, 80, 92, 85, 90)).id("vk"))
                    .addTrace(PolarTrace.of("CPU", DoubleColumn.of(50, 95, 65, 100, 98)).id("cpu").visible(false))
                    .build();
            var chart = PolarChartWidget.of(model);
            app.mount(ChartTestSupport.withEnv(chart));
            app.commit();
            assertEquals(Set.of("cpu"), chart.hiddenTraceIds(), "PolarChartWidget must honor initiallyVisible(false)");
            ChartTestSupport.assertValidPDF(chart.snapshotScene(new Size(500, 340)), "PolarChartWidget Polygon");

            var circleModel = PolarChartModel.builder()
                    .title("Circle Grid")
                    .categories(cats)
                    .legendPosition(LegendPosition.BOTTOM)
                    .gridStyle(PolarGridStyle.CIRCLE)
                    .addTrace(PolarTrace.of("WebGL2", DoubleColumn.of(78, 82, 74, 96, 88)))
                    .build();
            var circleChart = PolarChartWidget.of(circleModel);
            app.mount(ChartTestSupport.withEnv(circleChart));
            app.commit();
            ChartTestSupport.assertValidPDF(circleChart.snapshotScene(new Size(500, 340)), "PolarChartWidget Circle");
        }
    }

    /// Verifies SquarifiedTreemapLayout invariants (zero sibling overlap, containment, area ratio) and drill-down.
    @Test void treemapInvariantsAndDrillDown() {
        var root = TreemapNode.branch("all", "All", List.of(
                TreemapNode.branch("core", "Core", List.of(
                        TreemapNode.leaf("base", "Base", 30),
                        TreemapNode.leaf("scene", "Scene", 20))),
                TreemapNode.branch("gpu", "GPU", List.of(
                        TreemapNode.leaf("d3d11", "D3D11", 25),
                        TreemapNode.leaf("vk", "Vulkan", 25)))));

        var outer = new Rect(0, 0, 600, 400);
        var tiles = SquarifiedTreemapLayout.layout(root, outer, ChartPalette.ORUTO_MODERN, 0f, 0f);
        var topLevel = tiles.stream().filter(t -> t.depth() == 0).toList();
        assertEquals(2, topLevel.size());
        for (int i = 0; i < topLevel.size(); i++) {
            Rect a = topLevel.get(i).bounds();
            assertTrue(a.x() >= -0.1f && a.y() >= -0.1f && a.maxX() <= 600.1f && a.maxY() <= 400.1f,
                    "Tile must stay inside parent bounds: " + a);
            for (int j = i + 1; j < topLevel.size(); j++) {
                Rect inter = a.intersect(topLevel.get(j).bounds());
                assertTrue(inter.width() * inter.height() < 1.0f, "Sibling tiles must not overlap");
            }
        }
        double totalArea = topLevel.stream().mapToDouble(t -> t.bounds().width() * t.bounds().height()).sum();
        assertEquals(600.0 * 400.0, totalArea, 500.0);

        try (var app = host()) {
            var chart = TreemapChartWidget.of(TreemapModel.builder(root).title("Modules").build());
            app.mount(ChartTestSupport.withEnv(chart));
            app.commit();
            assertEquals("all", chart.currentRootId());
            chart.drillDown("core");
            app.commit();
            assertEquals("core", chart.currentRootId());
            ChartTestSupport.assertValidPDF(chart.snapshotScene(new Size(640, 360)), "TreemapChartWidget DrillDown");
            chart.resetDrillDown();
            app.commit();
            assertEquals("all", chart.currentRootId());
        }
    }

    /// Verifies Sankey topological column ordering, validation, non-overlapping slots, and PDF export.
    @Test void sankeyLayoutInvariantsAndPDF() {
        assertThrows(IllegalArgumentException.class, () -> new SankeyNode("bad", "Bad", null, -1));
        var model = SankeyModel.builder()
                .title("Render Pipeline")
                .addNode(SankeyNode.of("scene", "Scene"))
                .addNode(SankeyNode.of("sdf", "SDF"))
                .addNode(SankeyNode.of("strip", "Strips"))
                .addNode(SankeyNode.of("gpu", "GPU"))
                .addNode(SankeyNode.of("pdf", "PDF"))
                .addLink(SankeyLink.of("scene", "sdf", 60))
                .addLink(SankeyLink.of("scene", "strip", 40))
                .addLink(SankeyLink.of("sdf", "gpu", 50))
                .addLink(SankeyLink.of("sdf", "pdf", 10))
                .addLink(SankeyLink.of("strip", "gpu", 30))
                .addLink(SankeyLink.of("strip", "pdf", 10))
                .build();

        var layout = SankeyLayout.layout(model, new Rect(0, 0, 700, 300));
        assertEquals(3, layout.columnCount());
        for (var l : layout.links()) {
            assertTrue(layout.nodes().get(l.sourceNodeIndex()).column()
                    < layout.nodes().get(l.targetNodeIndex()).column(),
                    "DAG link must flow strictly left to right");
            assertTrue(l.y0End() > l.y0Start() && l.y1End() > l.y1Start());
        }

        try (var app = host()) {
            var chart = SankeyChartWidget.of(model);
            app.mount(ChartTestSupport.withEnv(chart));
            app.commit();
            ChartTestSupport.assertValidPDF(chart.snapshotScene(new Size(720, 360)), "SankeyChartWidget");
        }
    }

    /// Verifies Waterfall + Contour Cartesian charts export cleanly to PDF 1.7.
    @Test void waterfallAndContourPDFRoundTrip() {
        var wf = WaterfallTrace.of("Frame", CategoryColumn.of("A", "B", "T"),
                DoubleColumn.of(10, -3, 0),
                List.of(WaterfallMeasure.RELATIVE, WaterfallMeasure.RELATIVE, WaterfallMeasure.TOTAL));
        int n = 10;
        double[] z = new double[n * n];
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < n; c++) z[r * n + c] = Math.sin(r * 0.5) * Math.cos(c * 0.5);
        }
        var ct = ContourTrace.of("Field", n, n, DoubleColumn.ofUnsafe(z)).levels(6);

        try (var app = host()) {
            var wfChart = CartesianChartWidget.of(CartesianPlotModel.builder().title("WF").addTrace(wf).build());
            app.mount(ChartTestSupport.withEnv(wfChart));
            app.commit();
            ChartTestSupport.assertValidPDF(wfChart.snapshotScene(new Size(600, 320)), "Waterfall");

            var ctChart = CartesianChartWidget.of(CartesianPlotModel.builder().title("CT").addTrace(ct).build());
            app.mount(ChartTestSupport.withEnv(ctChart));
            app.commit();
            ChartTestSupport.assertValidPDF(ctChart.snapshotScene(new Size(600, 320)), "Contour");
        }
    }
}
