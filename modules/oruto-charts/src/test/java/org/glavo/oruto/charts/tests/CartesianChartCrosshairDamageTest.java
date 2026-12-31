package org.glavo.oruto.charts.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.charts.CartesianChartWidget;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies that moving the hover crosshair on a dense {@link CartesianChartWidget} reuses the cached
/// static background {@code DisplayList} and yields a narrow multi-rect {@link DamageRegion}.
@NotNullByDefault
final class CartesianChartCrosshairDamageTest {
    private static float totalArea(DamageRegion region) {
        float sum = 0f;
        for (Rect r : region.rects()) sum += r.width() * r.height();
        return sum;
    }

    @Test
    void crosshairMoveReusesBackgroundAndLimitsDamageArea() {
        int n = 1_000;
        double[] xs = new double[n];
        double[] ys = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = i;
            ys[i] = Math.sin(i * 0.03) * 100.0;
        }
        var model = CartesianPlotModel.builder()
                .title("Crosshair Damage")
                .addTrace(LineTrace.of("Signal", DoubleColumn.ofUnsafe(xs), DoubleColumn.ofUnsafe(ys)))
                .build();

        try (var app = ChartTestSupport.host(800f, 500f)) {
            var chart = CartesianChartWidget.of(model);
            app.mount(ChartTestSupport.withEnv(chart));
            app.commit();

            var plotRect = chart.plotAreaBounds();
            assertFalse(plotRect.isEmpty());
            var y = plotRect.centerY();

            ChartTestSupport.pointer(app, PointerAction.MOVE, plotRect.x() + 150f, y, 0f, 0, 0, 10_000_000L);
            var bgBefore = java.util.Objects.requireNonNull(chart.cachedBackgroundList());
            var sceneBefore = java.util.Objects.requireNonNull(app.runtime().lastScene());

            ChartTestSupport.pointer(app, PointerAction.MOVE, plotRect.x() + 450f, y, 0f, 0, 0, 20_000_000L);
            var bgAfter = java.util.Objects.requireNonNull(chart.cachedBackgroundList());
            var sceneAfter = java.util.Objects.requireNonNull(app.runtime().lastScene());

            assertSame(bgBefore, bgAfter,
                    "Static plot background DisplayList must be reused across crosshair moves");

            var damage = SceneDamage.computeDamageRegion(sceneBefore, sceneAfter);
            float chartArea = 800f * 500f;
            float ratio = totalArea(damage) / chartArea;
            assertTrue(damage.size() >= 2,
                    "Expected separated crosshair/marker damage rects, got " + damage.size() + ": " + damage.rects());
            assertTrue(ratio < 0.15f,
                    "Expected crosshair move damage < 15% of 800x500 chart, got " + (ratio * 100f) + "%: " + damage.rects());
        }
    }
}
