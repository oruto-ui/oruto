package org.glavo.oruto.charts.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.charts.CartesianChartWidget;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.*;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Touch and native trackpad gestures on real cartesian axes.
@NotNullByDefault
final class ChartScaleGestureTest {
    /// Known visual domains so span changes do not depend on tick formatting.
    private static CartesianChartWidget chart() {
        var data = DoubleColumn.range(0, 1, 100);
        var axis = AxisSpec.linear().fixedRange(new AxisRange(0, 100));
        return CartesianChartWidget.of(CartesianPlotModel.builder().xAxis(axis).yAxis(axis)
                .addTrace(LineTrace.of("Data", data, data)).build());
    }

    /// Several input samples may precede a single render.
    private static void send(UIRuntime ui, int id, PointerAction action, float x, float y) {
        ui.inputDispatcher().dispatch(new PointerEvent(id, PointerKind.TOUCH, action, x, y,
                1, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Expanding and shrinking about the same focal point restores the original domains.
    @Test void pinchAndPan() {
        try (var host = ChartTestSupport.host(800, 500)) {
            var chart = chart();
            host.mount(ChartTestSupport.withEnv(chart));
            var ui = host.runtime();
            send(ui, 1, DOWN, 350, 250);
            send(ui, 2, DOWN, 450, 250);
            send(ui, 1, MOVE, 300, 250);
            send(ui, 2, MOVE, 500, 250);
            assertNull(ui.inputDispatcher().capturedTarget(1));
            assertNull(ui.inputDispatcher().capturedTarget(2));
            assertEquals(50, requireNonNull(chart.activeXRange()).span(), 1e-4);
            assertEquals(50, requireNonNull(chart.activeYRange()).span(), 1e-4);
            send(ui, 1, MOVE, 350, 250);
            send(ui, 2, MOVE, 450, 250);
            assertEquals(100, requireNonNull(chart.activeXRange()).span(), 1e-4);
            assertEquals(50, requireNonNull(chart.activeXRange()).center(), 1e-4);
            assertEquals(50, requireNonNull(chart.activeYRange()).center(), 1e-4);
            send(ui, 1, MOVE, 380, 270);
            send(ui, 2, MOVE, 480, 270);
            assertTrue(requireNonNull(chart.activeXRange()).center() < 50);
            assertTrue(requireNonNull(chart.activeYRange()).center() > 50);
            assertEquals(100, requireNonNull(chart.activeYRange()).span(), 1e-4);
            send(ui, 1, UP, 380, 270);
            send(ui, 2, UP, 480, 270);
            host.commit();
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// Native magnification is restricted to the plot and anchored to the cursor.
    @Test void nativeZoom() {
        try (var host = ChartTestSupport.host(800, 500)) {
            var chart = chart();
            host.mount(ChartTestSupport.withEnv(chart));
            var ui = host.runtime();
            for (float x : new float[]{1, 250}) {
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, MAGNIFY, x, 250,
                        1, ui.surfaceGeneration(), ui.commitVersion()).withGestureValues(1.5f, 0));
                if (x == 1) assertNull(chart.activeXRange());
            }
            assertEquals(100 / 1.5, requireNonNull(chart.activeXRange()).span(), 1e-6);
            assertEquals(100 / 1.5, requireNonNull(chart.activeYRange()).span(), 1e-6);
            assertTrue(requireNonNull(chart.activeXRange()).center() < 50);
        }
    }
}
