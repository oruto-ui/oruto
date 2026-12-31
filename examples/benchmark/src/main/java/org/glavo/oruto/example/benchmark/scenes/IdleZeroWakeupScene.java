package org.glavo.oruto.example.benchmark.scenes;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.CartesianChart;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.data.StreamingSeries;
import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.trace.SweepTrace;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextMarqueeMode;
import org.glavo.oruto.core.widgets.TextMarqueeTrigger;
import org.glavo.oruto.core.widgets.TextMarqueeConfig;
import org.glavo.oruto.widgets.ButtonMatrix;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Audits Oruto's Zero Idle Cost invariant over a rich settled UI tree (no wakeups, commits, or presents).
@NotNullByDefault
public final class IdleZeroWakeupScene implements BenchmarkScene {
    @Override public String id() { return "idle_zero_wakeup"; }
    @Override public String title() { return "Idle Zero-Wakeup Audit"; }
    @Override public String category() { return "Audit"; }
    @Override public float weight() { return 0f; }
    @Override public String description() { return "Verifies 0 UI commits and 0 presented frames while settled for 500 ms"; }
    @Override public boolean isIdleAudit() { return true; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        var series = StreamingSeries.sweep(200, 0.0, 199.0, 8);
        for (int i = 0; i < 160; i++) {
            series.appendY(Math.sin(i * 0.08));
        }
        var chart = CartesianChart.of(CartesianPlotModel.builder()
                .title("Paused Sweep")
                .addTrace(SweepTrace.of("idle", "Idle", series)
                        .withColor(Color.argb8(0xFF38BDF8))
                        .withYRange(new AxisRange(-1.2, 1.2)))
                .build());

        var rows = new ArrayList<ButtonMatrixRow>(4);
        for (int r = 0; r < 4; r++) {
            var cells = new ArrayList<ButtonMatrixCell>(4);
            for (int c = 0; c < 4; c++) {
                cells.add(ButtonMatrixCell.of("idle-" + r + "-" + c, r + ":" + c));
            }
            rows.add(ButtonMatrixRow.of(cells));
        }
        var selected = Signal.<@Unmodifiable Set<String>>of(new LinkedHashSet<>(Set.of("idle-0-0")));
        var marquee = Text.of("Idle marquee — quiescent unless focused or hovered so idle CPU and GPU usage stay zero")
                .fontSize(14f)
                .color(Color.argb8(0xFFE2E8F0))
                .maxLines(1)
                .marquee(TextMarqueeConfig.of(
                        TextMarqueeMode.PING_PONG,
                        TextMarqueeTrigger.ON_FOCUS_OR_HOVER,
                        48f,
                        java.time.Duration.ofMillis(900),
                        40f));
        return Box.of(
                Flex.column(
                        Box.of(marquee).width(320f).padding(12f, 8f),
                        Box.of(ButtonMatrix.multiSelect(rows, selected, selected::set)).padding(12f, 8f),
                        Box.of(chart).height(260f).padding(12f, 8f)
                ).gap(8f)
        ).background(Color.argb8(0xFF0F172A));
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        // Idle audit: never mutates state or schedules wakeups.
    }
}
