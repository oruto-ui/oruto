package org.glavo.oruto.charts.scene3d.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.charts.scene3d.Chart3DWidget;
import org.glavo.oruto.charts.scene3d.Hover3DInfo;
import org.glavo.oruto.charts.scene3d.Plot3DModel;
import org.glavo.oruto.charts.scene3d.Plot3DSpace;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scale.LinearScale;
import org.glavo.oruto.charts.scene3d.Line3DTrace;
import org.glavo.oruto.charts.scene3d.Scatter3DTrace;
import org.glavo.oruto.charts.scene3d.Surface3DTrace;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.print.PageOptions;
import org.glavo.oruto.print.PDFDocument;
import org.glavo.oruto.print.PDFImageData;
import org.glavo.oruto.print.PDFPixelFormat;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene3d.InstancedMeshNode3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Unit, Z-buffer intersection, picking, adaptive back-wall, theme, idle budget, and PDF export tests for Slice 37C.
@NotNullByDefault
final class Charts37CTest {
    /// Verifies bidirectional asymmetric data <-> scene cube coordinate mapping with data Z mapped to scene +Y.
    @Test
    void plot3DSpaceRoundTrip() {
        var space = new Plot3DSpace(
                new AxisRange(100.0, 200.0),
                new AxisRange(-5.0, 5.0),
                new AxisRange(0.0, 1000.0),
                LinearScale.INSTANCE, LinearScale.INSTANCE, LinearScale.INSTANCE,
                1.2f, 0.8f, 0.6f);

        Vec3 lo = space.dataToWorld(100.0, -5.0, 0.0);
        Vec3 hi = space.dataToWorld(200.0, 5.0, 1000.0);
        assertEquals(-1.2f, lo.x(), 1e-4f);
        assertEquals(-0.6f, lo.y(), 1e-4f, "data Z=min should map to scene -halfZ");
        assertEquals(0.8f, lo.z(), 1e-4f, "data Y=min should map to scene +halfY");
        assertEquals(1.2f, hi.x(), 1e-4f);
        assertEquals(0.6f, hi.y(), 1e-4f, "data Z=max should map to scene +halfZ");
        assertEquals(-0.8f, hi.z(), 1e-4f, "data Y=max should map to scene -halfY");

        Vec3 mid = space.dataToWorld(135.5, 2.25, 780.0);
        double[] back = space.worldToData(mid);
        assertEquals(135.5, back[0], 1e-3);
        assertEquals(2.25, back[1], 1e-3);
        assertEquals(780.0, back[2], 1e-2);
    }

    /// Builds two intersecting Surface3dTraces (ripple + tilted solid plane) with wireframe & floor projection
    /// and verifies unit normals plus both colors visible in the Z-buffered software raster.
    @Test
    void intersectingSurfacesZBufferAndExtras() {
        int n = 16;
        double[] coords = new double[n];
        double[] ripple = new double[n * n];
        double[] plane = new double[n * n];
        for (int i = 0; i < n; i++) coords[i] = -2.0 + 4.0 * i / (n - 1);
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < n; c++) {
                double x = coords[c], y = coords[r];
                ripple[r * n + c] = Math.cos(Math.hypot(x, y) * 2.0);
                plane[r * n + c] = 0.0;
            }
        }
        var model = Plot3DModel.builder()
                .title("Intersecting Surfaces")
                .addTrace(Surface3DTrace.of("Ripple", DoubleColumn.of(coords), DoubleColumn.of(coords), DoubleColumn.of(ripple))
                        .colorScale(ColorScale.VIRIDIS)
                        .showWireframe(true)
                        .projectContourFloor(true))
                .addTrace(Surface3DTrace.of("Plane", DoubleColumn.of(coords), DoubleColumn.of(coords), DoubleColumn.of(plane))
                        .solidColor(Color.srgb(0.95f, 0.25f, 0.25f))
                        .opacity(0.9f))
                .build();

        var chart = Chart3DWidget.of(model);
        try (var app = ChartTestSupport.host(640, 480)) {
            app.mount(ChartTestSupport.withEnv(chart, Themes.light()));
            app.commit();
            Scene3D scene3d = chart.viewport().currentScene();
            assertTrue(scene3d.nodes().stream().anyMatch(nd -> nd.id().equals("Ripple#wire")));
            assertTrue(scene3d.nodes().stream().anyMatch(nd -> nd.id().equals("Ripple#floor")));

            for (var nd : scene3d.nodes()) {
                if (nd.mesh().topology() == GPUTopology.TRIANGLES && nd.id().equals("Ripple")) {
                    Mesh3D m = nd.mesh();
                    assertTrue(m.vertexCount() > 0);
                    for (int i = 0; i < m.vertexCount(); i++) {
                        int o = i * Mesh3D.FLOATS_PER_VERTEX;
                        Vec3 norm = new Vec3(m.vertexFloat(o + 4), m.vertexFloat(o + 5), m.vertexFloat(o + 6));
                        assertEquals(1f, norm.length(), 1e-2f, "Surface vertex normal must be unit length");
                    }
                }
            }

            int[] pixels = new Software3DRasterizer().render(scene3d, 160, 120);
            boolean sawRedPlane = false;
            boolean sawRipple = false;
            for (int px : pixels) {
                int r = (px >>> 24) & 0xff;
                int g = (px >>> 16) & 0xff;
                int b = (px >>> 8) & 0xff;
                if (r > 160 && g < 110 && b < 110) sawRedPlane = true;
                if (g > 110 && b > 80 && r < 130) sawRipple = true;
            }
            assertTrue(sawRedPlane, "Expected red threshold plane pixels");
            assertTrue(sawRipple, "Expected Viridis ripple surface pixels");
        }
    }

    /// Verifies Scatter3DTrace batches all points into one Node3D Mesh3D and ray picking resolves exact index & label.
    @Test
    void scatter3DBatchingAndExactRayPicking() {
        int count = 50;
        double[] xs = new double[count];
        double[] ys = new double[count];
        double[] zs = new double[count];
        double[] sz = new double[count];
        double[] cv = new double[count];
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            double ang = i * 0.45;
            xs[i] = Math.cos(ang) * 2.0;
            ys[i] = Math.sin(ang) * 2.0;
            zs[i] = i * 0.2;
            sz[i] = 10.0 + i;
            cv[i] = i;
            labels[i] = "Pt-" + i;
        }
        // Place point #25 squarely at the center so a direct ray hits it cleanly.
        xs[25] = 0.0; ys[25] = 0.0; zs[25] = 5.0; sz[25] = 60.0;

        var trace = Scatter3DTrace.of("Clusters", DoubleColumn.of(xs), DoubleColumn.of(ys), DoubleColumn.of(zs))
                .sizeColumn(DoubleColumn.of(sz), 0.03f, 0.09f)
                .colorColumn(DoubleColumn.of(cv), ColorScale.PLASMA)
                .labels(CategoryColumn.of(labels));
        var hiddenTrace = Scatter3DTrace.of("Hidden", DoubleColumn.of(0.0), DoubleColumn.of(0.0), DoubleColumn.of(0.0))
                .id("hidden-trace")
                .visible(false);
        var model = Plot3DModel.builder().addTrace(trace).addTrace(hiddenTrace).showGridWalls(false).build();
        var hovered = new AtomicReference<@Nullable Hover3DInfo>();
        var chart = Chart3DWidget.of(model).onHover(hovered::set);

        try (var app = ChartTestSupport.host(640, 480)) {
            app.mount(ChartTestSupport.withEnv(chart, Themes.light()));
            app.commit();
            assertEquals(Set.of("hidden-trace"), chart.hiddenTraceIds(), "Chart3DWidget must honor initiallyVisible(false)");
            // View straight down the Z axis so the surrounding radius-2 helix cannot occlude center point #25.
            chart.viewTop();
            app.commit();
            Scene3D s = chart.viewport().currentScene();
            assertEquals(0, s.nodes().stream().filter(n -> n.id().equals("Clusters")).count(),
                    "Scatter trace must not emit flat Node3D entries");
            var root = requireNonNull(s.root(), "Scatter trace must emit a hierarchical root group");
            var instancedNodes = root.children().stream()
                    .filter(InstancedMeshNode3D.class::isInstance)
                    .map(InstancedMeshNode3D.class::cast)
                    .filter(n -> n.id().equals("Clusters"))
                    .toList();
            assertEquals(1, instancedNodes.size(), "All scatter points must emit a single InstancedMeshNode3D");
            assertEquals(count, instancedNodes.getFirst().instances().instanceCount());

            var space = model.computeSpace(Set.of("hidden-trace"));
            Vec3 targetWorld = space.dataToWorld(0.0, 0.0, 5.0);
            var vpRect = ChartTestSupport.bounds(app, chart.viewport());
            var clip = s.camera().viewProjectionMatrix(vpRect.width() / vpRect.height()).transformVec4(Vec4.of(targetWorld, 1f));
            float sx = vpRect.x() + (clip.x() / clip.w() * 0.5f + 0.5f) * vpRect.width();
            float sy = vpRect.y() + (0.5f - clip.y() / clip.w() * 0.5f) * vpRect.height();
            ChartTestSupport.pointer(app, PointerAction.MOVE, sx, sy, 0f, 0, 0, 10_000_000L);
            Hover3DInfo info = requireNonNull(hovered.get(), "Hover pick must resolve point #25");
            assertEquals(25, info.pointIndex());
            assertEquals("Pt-25", info.pointLabel());
        }
    }

    /// Ensures Line3DTrace breaks cleanly across NaN entries with zero NaN vertices in the emitted LINES mesh.
    @Test
    void line3DNanGapHandling() {
        var model = Plot3DModel.builder()
                .showGridWalls(false)
                .addTrace(Line3DTrace.of("Helix",
                        DoubleColumn.of(0.0, 1.0, Double.NaN, 2.0, 3.0),
                        DoubleColumn.of(0.0, 1.0, 0.0, 2.0, 3.0),
                        DoubleColumn.of(0.0, 1.0, 0.0, 2.0, 3.0))
                        .colorColumn(DoubleColumn.of(0.0, 1.0, 2.0, 3.0, 4.0), ColorScale.PLASMA))
                .build();
        var chart = Chart3DWidget.of(model);
        try (var app = ChartTestSupport.host(480, 360)) {
            app.mount(ChartTestSupport.withEnv(chart, Themes.light()));
            app.commit();
            var node = chart.viewport().currentScene().nodes().stream()
                    .filter(n -> n.id().equals("Helix")).findFirst().orElseThrow();
            assertEquals(GPUTopology.LINES, node.mesh().topology());
            // Segment (0,1) + Segment (3,4) = 2 segments = 4 indices.
            assertEquals(4, node.mesh().indexCount(), "NaN break must yield exactly 2 line segments");
            for (int i = 0; i < node.mesh().vertexCount() * Mesh3D.FLOATS_PER_VERTEX; i++) {
                assertTrue(Float.isFinite(node.mesh().vertexFloat(i)), "Line3d mesh must contain no NaN values");
            }
        }
    }

    /// Checks adaptive back-wall flipping across opposite camera octants.
    @Test
    void adaptiveBackWallSelection() {
        var space = new Plot3DSpace(new AxisRange(0, 1), new AxisRange(0, 1), new AxisRange(0, 1),
                LinearScale.INSTANCE, LinearScale.INSTANCE, LinearScale.INSTANCE, 1f, 1f, 1f);
        float[] frontRightTop = space.backWallCoords(new Vec3(3f, 2f, 3f));
        assertArrayEquals(new float[] {-1f, -1f, -1f}, frontRightTop);

        float[] backLeftBottom = space.backWallCoords(new Vec3(-3f, -2f, -3f));
        assertArrayEquals(new float[] {1f, 1f, 1f}, backLeftBottom);
    }

    /// Verifies snapshotScene exports a valid PDF 1.7 document embedding the 3D raster image + selectable vector text.
    @Test
    void pdfExportRoundTrip() {
        var model = Plot3DModel.builder()
                .title("Chart3DWidget PDF Proof")
                .addTrace(Surface3DTrace.of("Wave", 8, 8, DoubleColumn.range(0.0, 0.25, 64)))
                .build();
        var chart = Chart3DWidget.of(model);
        try (var app = ChartTestSupport.host(640, 480)) {
            app.mount(ChartTestSupport.withEnv(chart, Themes.light()));
            app.commit();
            var liveFrame = requireNonNull(chart.viewport().surfaceChannel().frame3D());
            var liveProducer = liveFrame.producer();
            Scene scene = chart.snapshotScene(new Size(640, 480));
            var afterFrame = requireNonNull(chart.viewport().surfaceChannel().frame3D());
            assertSame(liveProducer, afterFrame.producer(), "snapshotScene must preserve the live GPU producer");
            var resources = new PDFResources(
                    id -> TestFonts.face(),
                    id -> null,
                    id -> {
                        var pf = chart.viewport().surfaceChannel().pixelFrame();
                        if (pf == null) return null;
                        return new PDFImageData(pf.pixels(), pf.width(), pf.height(), pf.strideBytes(),
                                PDFPixelFormat.RGBA8_UNORM, pf.premultipliedAlpha());
                    });
            byte[] pdf = PDFDocument.create().addPage(scene, PageOptions.exactViewport(new Size(640, 480)))
                    .toByteArray(resources);
            String latin = new String(pdf, StandardCharsets.ISO_8859_1);
            assertTrue(latin.startsWith("%PDF-1.7\n"));
            assertTrue(latin.contains("/Subtype /Image"), "Expected embedded 3D raster image in PDF");
            assertTrue(latin.contains("/Type /Font"), "Expected selectable vector text font in PDF");
        }
    }

    /// Confirms stationary Chart3DWidget mounts cleanly across Light, Dark, and High-Contrast themes with 0 active tickers.
    @Test
    void themeSafetyAndZeroIdleWakeups() {
        var model = Plot3DModel.builder()
                .title("Idle Test")
                .addTrace(Surface3DTrace.of("Grid", 6, 6, DoubleColumn.range(0.0, 0.5, 36)))
                .build();
        for (Theme theme : List.of(Themes.light(), Themes.dark(), Themes.highContrast())) {
            var chart = Chart3DWidget.of(model);
            try (var app = ChartTestSupport.host(520, 380)) {
                app.mount(ChartTestSupport.withEnv(chart, theme));
                app.commit();
                assertEquals(0, app.runtime().activeTickers(), "Stationary Chart3DWidget must have 0 active tickers");
                chart.viewTop();
                chart.viewFront();
                chart.viewIsometric();
                chart.resetCamera();
                assertEquals(0, app.runtime().activeTickers());
            }
        }
    }
}
