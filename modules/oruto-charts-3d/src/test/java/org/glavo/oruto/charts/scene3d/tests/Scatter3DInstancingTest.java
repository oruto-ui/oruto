package org.glavo.oruto.charts.scene3d.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.scene3d.Chart3DWidget;
import org.glavo.oruto.charts.scene3d.Hover3DInfo;
import org.glavo.oruto.charts.scene3d.Plot3DModel;
import org.glavo.oruto.charts.scene3d.Scatter3DTrace;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.scene3d.InstancedMeshNode3D;
import org.glavo.oruto.scene3d.PickHit3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.theme.Themes;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Tests hardware/software instancing, ray picking, and software rasterization for {@link Scatter3DTrace}.
@NotNullByDefault
final class Scatter3DInstancingTest {
    /// Verifies a dense 5,000-point scatter trace emits a single {@link InstancedMeshNode3D} with zero flat
    /// per-point {@code Node3D} explosion and renders visible colored markers cleanly.
    @Test
    void dense5000PointScatterEmitsSingleInstancedNodeAndRenders() {
        int count = 5_000;
        double[] xs = new double[count];
        double[] ys = new double[count];
        double[] zs = new double[count];
        double[] colors = new double[count];
        double[] sizes = new double[count];
        for (int i = 0; i < count; i++) {
            double t = i * 0.037;
            double r = 1.0 + (i % 7) * 0.15;
            xs[i] = Math.cos(t) * r;
            ys[i] = Math.sin(t) * r;
            zs[i] = (double) i / count;
            colors[i] = zs[i];
            sizes[i] = 1.0 + (i % 5);
        }

        var trace = Scatter3DTrace.of("Cloud5k", DoubleColumn.of(xs), DoubleColumn.of(ys), DoubleColumn.of(zs))
                .colorColumn(DoubleColumn.of(colors), ColorScale.VIRIDIS)
                .sizeColumn(DoubleColumn.of(sizes), 0.02f, 0.05f)
                .opacity(0.85f);
        var model = Plot3DModel.builder()
                .showGridWalls(false)
                .addTrace(trace)
                .build();
        var chart = Chart3DWidget.of(model);

        try (var app = ChartTestSupport.host(640, 480)) {
            app.mount(ChartTestSupport.withEnv(chart, Themes.light()));
            app.commit();
            Scene3D scene = chart.viewport().currentScene();

            assertEquals(0, scene.nodes().stream().filter(n -> n.id().equals("Cloud5k")).count(),
                    "Scatter trace must not emit flat Node3D entries");
            var root = requireNonNull(scene.root(), "Expected hierarchical root Group3D for instanced scatter");
            assertEquals(1, root.children().size(), "Expected exactly one child in scatter root");
            var instNode = assertInstanceOf(InstancedMeshNode3D.class, root.children().getFirst());
            assertEquals("Cloud5k", instNode.id());
            assertSame(trace, instNode.userData());
            assertEquals(count, instNode.instances().instanceCount());
            assertTrue(instNode.instances().hasColors());
            assertTrue(instNode.material().transparent(), "Expected transparent material when opacity < 1");

            // Software rasterization should produce colored non-background marker pixels.
            int bgRGBA = Themes.light().palette().surface().toRGBA8();
            int[] pixels = new Software3DRasterizer().render(scene, 160, 120);
            int nonBgPixels = 0;
            for (int px : pixels) {
                if (px != bgRGBA) nonBgPixels++;
            }
            assertTrue(nonBgPixels > 50, "Expected visible instanced marker pixels, got " + nonBgPixels);
        }
    }

    /// Verifies direct ray picking resolves {@link PickHit3D#instanceIndex()} and {@link Chart3DWidget} hover picking
    /// maps it back to the exact original point index even when earlier entries are {@code NaN}.
    @Test
    void instancedRayPickResolvesExactPointIndexWithNanSkipped() {
        double[] xs = {Double.NaN, -2.0, 2.0, 0.0};
        double[] ys = {0.0, -2.0, 2.0, 0.0};
        double[] zs = {0.0, 0.0, 10.0, 5.0};
        String[] labels = {"Skipped", "CornerA", "CornerB", "CenterTarget"};
        var trace = Scatter3DTrace.of("PickCloud", DoubleColumn.of(xs), DoubleColumn.of(ys), DoubleColumn.of(zs))
                .color(Color.srgb(0.2f, 0.6f, 0.95f))
                .markerRadius(0.12f)
                .labels(CategoryColumn.of(labels));
        var model = Plot3DModel.builder()
                .showGridWalls(false)
                .addTrace(trace)
                .build();
        var hovered = new AtomicReference<@Nullable Hover3DInfo>();
        var chart = Chart3DWidget.of(model).onHover(hovered::set);

        try (var app = ChartTestSupport.host(640, 480)) {
            app.mount(ChartTestSupport.withEnv(chart, Themes.light()));
            app.commit();
            chart.viewTop();
            app.commit();

            Scene3D scene = chart.viewport().currentScene();
            var space = model.computeSpace(Set.of());
            Vec3 targetWorld = space.dataToWorld(0.0, 0.0, 5.0);

            // Direct Scene3D ray pick must report instanceIndex == 2 (since index 0 was NaN and skipped).
            Vec3 camPos = scene.camera().position();
            Ray directRay = new Ray(camPos, targetWorld.sub(camPos).normalized());
            PickHit3D hit = requireNonNull(scene.pick(directRay), "Expected direct ray pick hit on center marker");
            assertEquals("PickCloud", hit.node().id());
            assertEquals(2, hit.instanceIndex(), "NaN at point 0 shifts point 3 to instance index 2");

            // Widget hover pick must translate instanceIndex 2 back to original point index 3.
            var vpRect = ChartTestSupport.bounds(app, chart.viewport());
            var clip = scene.camera().viewProjectionMatrix(vpRect.width() / vpRect.height())
                    .transformVec4(Vec4.of(targetWorld, 1f));
            float sx = vpRect.x() + (clip.x() / clip.w() * 0.5f + 0.5f) * vpRect.width();
            float sy = vpRect.y() + (0.5f - clip.y() / clip.w() * 0.5f) * vpRect.height();
            ChartTestSupport.pointer(app, PointerAction.MOVE, sx, sy, 0f, 0, 0, 10_000_000L);

            Hover3DInfo info = requireNonNull(hovered.get(), "Expected hover info for center marker");
            assertEquals(3, info.pointIndex());
            assertEquals("CenterTarget", info.pointLabel());
            assertEquals(0.0, info.x(), 1e-6);
            assertEquals(0.0, info.y(), 1e-6);
            assertEquals(5.0, info.z(), 1e-6);
        }
    }
}
