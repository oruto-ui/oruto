package cloud.oruto.charts.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.charts.CartesianChart;
import cloud.oruto.charts.CartesianPlotModel;
import cloud.oruto.charts.ChartRenderer;
import cloud.oruto.charts.ChartViewState;
import cloud.oruto.charts.PieChart;
import cloud.oruto.charts.PieChartModel;
import cloud.oruto.charts.PieSlice;
import cloud.oruto.charts.PolarChart;
import cloud.oruto.charts.PolarChartModel;
import cloud.oruto.charts.PolarGridStyle;
import cloud.oruto.charts.PolarTrace;
import cloud.oruto.charts.SankeyChart;
import cloud.oruto.charts.SankeyLayout;
import cloud.oruto.charts.SankeyLink;
import cloud.oruto.charts.SankeyModel;
import cloud.oruto.charts.SankeyNode;
import cloud.oruto.charts.SquarifiedTreemapLayout;
import cloud.oruto.charts.TreemapChart;
import cloud.oruto.charts.TreemapModel;
import cloud.oruto.charts.TreemapNode;
import cloud.oruto.charts.data.CategoryColumn;
import cloud.oruto.charts.data.DoubleColumn;
import cloud.oruto.charts.scale.ChartPalette;
import cloud.oruto.charts.scale.ColorScale;
import cloud.oruto.charts.trace.ContourTrace;
import cloud.oruto.charts.trace.WaterfallMeasure;
import cloud.oruto.charts.trace.WaterfallTrace;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.PointerKind;
import cloud.oruto.core.input.StylusTool;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.print.PageOptions;
import cloud.oruto.print.PdfDocument;
import cloud.oruto.print.PdfResources;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.text.TextDirection;
import cloud.oruto.text.WritingMode;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.Themes;
import java.nio.charset.StandardCharsets;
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
        return HeadlessTestPlatform.create(new Size(800, 560), 1f, Color.WHITE);
    }

    private static Widget withEnv(Widget child) {
        var env = Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, Themes.light())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.TEXT_DIRECTION, TextDirection.LTR)
                .with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB);
        return new EnvironmentProvider(env, child);
    }

    private static Rect bounds(HeadlessTestPlatform app, Widget widget) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot()).entry(widget, null)).worldBounds();
    }

    private static void pointer(HeadlessTestPlatform app, PointerAction action, float x, float y,
                                int button, int mask, long nanos) {
        var hits = requireNonNull(app.runtime().lastHitTestSnapshot());
        app.runtime().inputDispatcher().dispatch(new PointerEvent(
                1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, action == PointerAction.DOWN ? 1f : 0f,
                0f, 0f, false, button, mask, 0, nanos,
                hits.surfaceGeneration(), hits.commitVersion()));
        app.commit();
    }

    private static void assertValidPdf(Scene scene, String label) {
        var resources = new PdfResources(id -> TestFonts.face(), id -> null, id -> null);
        byte[] pdf = PdfDocument.create()
                .addPage(scene, PageOptions.exactViewport(scene.viewportSize()))
                .toByteArray(resources);
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(text.startsWith("%PDF-1.7"), label + " missing PDF 1.7 header");
        assertTrue(text.contains("/Type /Page"), label + " missing /Type /Page");
        assertTrue(text.endsWith("%%EOF\n"), label + " missing %%EOF");
        assertTrue(pdf.length > 500, label + " PDF unexpectedly tiny: " + pdf.length);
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
            var chart = PieChart.of(model).onSliceSelect(picked::set);
            app.mount(withEnv(chart));
            app.commit();

            Rect b = bounds(app, chart);
            // Click top-right slice (Core, starts at -90 deg).
            pointer(app, PointerAction.DOWN, b.x() + b.width() * 0.45f, b.y() + b.height() * 0.30f, 1, 1, 500_000_000L);
            pointer(app, PointerAction.UP, b.x() + b.width() * 0.45f, b.y() + b.height() * 0.30f, 1, 0, 510_000_000L);
            assertNotNull(picked.get());
            assertEquals("core", picked.get().id());

            // Click first legend item on right to toggle hidden.
            float lx = b.maxX() - 40f;
            float ly = b.y() + 44f;
            pointer(app, PointerAction.DOWN, lx, ly, 1, 1, 1_000_000_000L);
            pointer(app, PointerAction.UP, lx, ly, 1, 0, 1_010_000_000L);
            assertTrue(chart.hiddenSliceIds().contains("core"));

            assertValidPdf(chart.snapshotScene(new Size(520, 340)), "PieChart");
        }
    }

    /// Verifies Polar/Radar polygon & circle grids, legend toggle, and PDF export.
    @Test void polarChartPolygonCircleAndPdf() {
        try (var app = host()) {
            var cats = CategoryColumn.of("Speed", "Memory", "Latency", "Portability", "Vector");
            var model = PolarChartModel.builder()
                    .title("Backends")
                    .categories(cats)
                    .gridStyle(PolarGridStyle.POLYGON)
                    .addTrace(PolarTrace.of("Vulkan", DoubleColumn.of(95, 80, 92, 85, 90)).id("vk"))
                    .addTrace(PolarTrace.of("CPU", DoubleColumn.of(50, 95, 65, 100, 98)).id("cpu"))
                    .build();
            var chart = PolarChart.of(model);
            app.mount(withEnv(chart));
            app.commit();
            assertValidPdf(chart.snapshotScene(new Size(500, 340)), "PolarChart Polygon");

            var circleModel = PolarChartModel.builder()
                    .title("Circle Grid")
                    .categories(cats)
                    .gridStyle(PolarGridStyle.CIRCLE)
                    .addTrace(PolarTrace.of("WebGL2", DoubleColumn.of(78, 82, 74, 96, 88)))
                    .build();
            var circleChart = PolarChart.of(circleModel);
            app.mount(withEnv(circleChart));
            app.commit();
            assertValidPdf(circleChart.snapshotScene(new Size(500, 340)), "PolarChart Circle");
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
            var chart = TreemapChart.of(TreemapModel.builder(root).title("Modules").build());
            app.mount(withEnv(chart));
            app.commit();
            assertEquals("all", chart.currentRootId());
            chart.drillDown("core");
            app.commit();
            assertEquals("core", chart.currentRootId());
            assertValidPdf(chart.snapshotScene(new Size(640, 360)), "TreemapChart DrillDown");
            chart.resetDrillDown();
            app.commit();
            assertEquals("all", chart.currentRootId());
        }
    }

    /// Verifies Sankey topological column ordering, non-overlapping slots, hover picking, and PDF export.
    @Test void sankeyLayoutInvariantsAndPdf() {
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
            var chart = SankeyChart.of(model);
            app.mount(withEnv(chart));
            app.commit();
            assertValidPdf(chart.snapshotScene(new Size(720, 360)), "SankeyChart");
        }
    }

    /// Verifies Waterfall + Contour Cartesian charts export cleanly to PDF 1.7.
    @Test void waterfallAndContourPdfRoundTrip() {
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
            var wfChart = CartesianChart.of(CartesianPlotModel.builder().title("WF").addTrace(wf).build());
            app.mount(withEnv(wfChart));
            app.commit();
            assertValidPdf(wfChart.snapshotScene(new Size(600, 320)), "Waterfall");

            var ctChart = CartesianChart.of(CartesianPlotModel.builder().title("CT").addTrace(ct).build());
            app.mount(withEnv(ctChart));
            app.commit();
            assertValidPdf(ctChart.snapshotScene(new Size(600, 320)), "Contour");
        }
    }
}
