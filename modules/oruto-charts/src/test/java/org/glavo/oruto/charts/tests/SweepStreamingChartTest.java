package org.glavo.oruto.charts.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.charts.CartesianChartWidget;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.ChartRenderer;
import org.glavo.oruto.charts.ChartViewState;
import org.glavo.oruto.charts.data.StreamingSeries;
import org.glavo.oruto.charts.data.StreamingUpdateMode;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.SoftwareRefreshHint;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies {@link StreamingUpdateMode#SWEEP} ring buffer semantics, X-bucketed sub-DisplayList damage
/// isolation (< 5% single-step damage, split wrap-around rects), chrome reuse, e-paper hints, and PDF scene output.
@NotNullByDefault
final class SweepStreamingChartTest {
    /// Sums the area of all rectangles inside {@code region}.
    private static float totalArea(DamageRegion region) {
        float sum = 0f;
        for (Rect r : region.rects()) sum += r.width() * r.height();
        return sum;
    }

    /// Circular sweep wraps in place, masks exactly {@code gapSlots} ahead of writeIndex, and resets cleanly.
    @Test void sweepRingBufferWrapAroundAndGapMasking() {
        var series = StreamingSeries.sweep(200, 0.0, 10.0, 8);
        assertEquals(StreamingUpdateMode.SWEEP, series.updateMode());
        assertEquals(8, series.gapSlots());
        assertEquals(-1, series.writeIndex());
        assertFalse(series.isSlotVisible(0));
        assertEquals(0.0, series.xAtSlot(0), 1e-9);
        assertEquals(10.0, series.xAtSlot(199), 1e-9);

        // Fill first 50 slots: slots 0..49 visible, 50..199 invisible.
        for (int i = 0; i < 50; i++) series.appendY(Math.sin(i * 0.1));
        assertEquals(49, series.writeIndex());
        assertEquals(50, series.size());
        assertTrue(series.isSlotVisible(0));
        assertTrue(series.isSlotVisible(49));
        assertFalse(series.isSlotVisible(50));

        // Fill past wrap-around to writeIndex = 10: slots 11..18 are the 8-slot blank erase gap.
        for (int i = 50; i < 211; i++) series.appendY(Math.cos(i * 0.1));
        assertEquals(200, series.size());
        assertEquals(10, series.writeIndex());
        assertEquals(211L, series.totalSamplesWritten());
        assertTrue(series.isSlotVisible(10));
        for (int g = 11; g <= 18; g++) {
            assertFalse(series.isSlotVisible(g), "Gap slot " + g + " must be masked");
        }
        assertTrue(series.isSlotVisible(19));
        assertTrue(series.isSlotVisible(199));

        long prevEpoch = series.clearEpoch();
        series.clear();
        assertEquals(prevEpoch + 1L, series.clearEpoch());
        assertEquals(-1, series.writeIndex());
        assertEquals(0, series.size());
        assertEquals(10.0, series.xAtSlot(199), 1e-9);
    }

    /// Single-step update on a 400-point 800x400 SweepTrace emits < 5% damage and reuses background/axes DisplayLists.
    @Test void singleStepSweepDamageIsUnderFivePercentAndReusesChrome() {
        int n = 400;
        var series = StreamingSeries.sweep(n, 0.0, n - 1.0, 8);
        for (int i = 0; i < n; i++) {
            series.appendY(Math.sin(i * 0.06));
        }
        // Advance write head to the middle of the plot so both write and erase fronts are active.
        for (int i = 0; i < 180; i++) {
            series.appendY(Math.sin((n + i) * 0.06));
        }
        var trace = SweepTrace.of("ch1", "CH1", series)
                .withColor(Color.argb8(0xff2563eb))
                .withYRange(new AxisRange(-1.2, 1.2));
        var model = CartesianPlotModel.builder()
                .title("Oscilloscope")
                .addTrace(trace)
                .build();

        try (var app = ChartTestSupport.host(800f, 400f)) {
            var chart = CartesianChartWidget.of(model);
            var env = Environment.empty()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.DISPLAY_MEDIUM, DisplayMedium.E_PAPER);
            app.mount(chart, env);
            app.commit();

            var plotRect = chart.plotAreaBounds();
            assertFalse(plotRect.isEmpty());
            var bgBefore = Objects.requireNonNull(chart.cachedBackgroundList());
            var axesBefore = Objects.requireNonNull(chart.cachedAxesList());
            var sceneBefore = Objects.requireNonNull(app.runtime().lastScene());

            series.appendY(Math.sin((n + 180) * 0.06));
            app.commit();

            var bgAfter = Objects.requireNonNull(chart.cachedBackgroundList());
            var axesAfter = Objects.requireNonNull(chart.cachedAxesList());
            var sceneAfter = Objects.requireNonNull(app.runtime().lastScene());

            assertSame(bgBefore, bgAfter, "Static background DisplayList must remain identical across sweep ticks");
            assertSame(axesBefore, axesAfter, "Foreground axes DisplayList must remain identical across sweep ticks");
            assertEquals(SoftwareRefreshHint.FAST_PARTIAL, chart.lastRefreshHint());

            var damage = SceneDamage.computeDamageRegion(sceneBefore, sceneAfter);
            assertFalse(damage.isEmpty(), "Expected non-empty damage region after appending a sweep sample");
            float plotArea = plotRect.width() * plotRect.height();
            float ratio = totalArea(damage) / plotArea;
            assertTrue(ratio < 0.05f,
                    "Expected single-step sweep damage < 5% of plot area, got " + (ratio * 100f)
                            + "% with rects=" + damage.rects() + " plotRect=" + plotRect);
        }
    }

    /// Wrapping from slot capacity-1 back to slot 0 produces separated narrow strips instead of a full-width rect.
    @Test void wrapAroundProducesTwoSeparateNarrowDamageStrips() {
        int n = 400;
        var series = StreamingSeries.sweep(n, 0.0, n - 1.0, 8);
        for (int i = 0; i < n; i++) {
            series.appendY(Math.sin(i * 0.05));
        }
        assertEquals(n - 1, series.writeIndex());
        var model = CartesianPlotModel.builder()
                .title("Wrap")
                .addTrace(SweepTrace.of("ch1", "CH1", series).withYRange(new AxisRange(-1.2, 1.2)))
                .build();

        try (var app = ChartTestSupport.host(800f, 400f)) {
            var chart = CartesianChartWidget.of(model);
            app.mount(ChartTestSupport.withEnv(chart));
            app.commit();
            var plotRect = chart.plotAreaBounds();
            var sceneBefore = Objects.requireNonNull(app.runtime().lastScene());

            // Advance from slot 399 -> slot 0 (wrap across right and left plot edges).
            series.appendY(0.25);
            app.commit();
            var sceneAfter = Objects.requireNonNull(app.runtime().lastScene());
            var damage = SceneDamage.computeDamageRegion(sceneBefore, sceneAfter);

            assertTrue(damage.size() >= 2,
                    "Wrap-around must yield separate right/left narrow damage rects, got " + damage.rects());
            float maxAllowedWidth = plotRect.width() * 0.2f;
            for (Rect r : damage.rects()) {
                assertTrue(r.width() < maxAllowedWidth,
                        "Damage rect inflated across plot width: " + r + " plotRect=" + plotRect);
            }
        }
    }

    /// Stateless ChartRenderer.renderScene emits a valid vector scene suitable for :oruto-print PDF export.
    @Test void renderSceneProducesCompleteVectorSceneForPdf() {
        var series = StreamingSeries.sweep(100, 0.0, 10.0, 4);
        for (int i = 0; i < 60; i++) series.appendY(Math.sin(i * 0.2));
        var model = CartesianPlotModel.builder()
                .title("PDF Sweep")
                .addTrace(SweepTrace.of("ch1", "CH1", series).withYRange(new AxisRange(-1.2, 1.2)))
                .build();
        var scene = ChartRenderer.renderScene(model, new Size(640f, 320f),
                Theme.from(Environment.empty()), TestFonts.chain(), Locale.ROOT, ChartViewState.DEFAULT);
        assertNotNull(scene);
        assertNotNull(scene.root());
    }
}
