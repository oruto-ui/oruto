package org.glavo.oruto.example.benchmark;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.collection.ColumnPin;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Oruto 1.0 summary scorecard displayed upon completing a windowed benchmark run.
@NotNullByDefault
public record BenchmarkSummaryView(
        BenchmarkReport report,
        @Nullable List<BenchmarkReport.SceneDiff> diffs,
        Runnable onRerun,
        Runnable onSwitchBackend,
        Runnable onCopyMarkdown,
        String switchBackendLabel
) implements View {
    /// Validates required callbacks and report payload.
    public BenchmarkSummaryView {
        Objects.requireNonNull(report, "report");
        Objects.requireNonNull(onRerun, "onRerun");
        Objects.requireNonNull(onSwitchBackend, "onSwitchBackend");
        Objects.requireNonNull(onCopyMarkdown, "onCopyMarkdown");
        Objects.requireNonNull(switchBackendLabel, "switchBackendLabel");
    }

    @Override
    public WidgetSource build(BuildContext cx) {
        var env = report.environment();
        var rows = Signal.of(report.scenes());
        var columns = List.<TableColumn<BenchmarkReport.SceneResult>>of(
                new TableColumn<BenchmarkReport.SceneResult>("id", "Scene", 220f, 160f, 360f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() -> row.get().id())).fontSize(12f))
                                .padding(8f, 4f))
                        .withPin(ColumnPin.LEFT),
                new TableColumn<>("category", "Cat", 96f, 64f, 140f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() -> row.get().category())).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("fps", "FPS", 90f, 64f, 140f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() ->
                                String.format(Locale.ROOT, "%.1f", row.get().fps()))).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("avg", "Avg ms", 90f, 64f, 140f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() ->
                                String.format(Locale.ROOT, "%.2f", row.get().avgFrameMs()))).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("p95", "P95 ms", 90f, 64f, 140f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() ->
                                String.format(Locale.ROOT, "%.2f", row.get().p95Ms()))).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("commits", "Commits", 90f, 64f, 140f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() ->
                                Integer.toString(row.get().commitCount()))).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("dirty", "Dirty %", 90f, 64f, 140f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() ->
                                String.format(Locale.ROOT, "%.1f%%", row.get().dirtyTilePercent()))).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("status", "Status", 130f, 96f, 240f, true, null,
                        (row, _) -> Box.of(Badge.of(Signal.computed(() -> statusLabel(row.get())))
                                .tone(Tone.INFORMATIVE)).padding(6f, 4f))
        );

        var header = Box.of(
                Flex.row(
                        Flex.column(
                                Text.of("Oruto End-to-End Benchmark Scorecard").fontSize(20f).color(Color.WHITE),
                                Text.of(env.platformId() + " / " + env.backendId() + " (" + env.adapterName() + ") · "
                                        + env.viewportWidth() + "x" + env.viewportHeight() + " @ "
                                        + String.format(Locale.ROOT, "%.2fx", env.scaleFactor())
                                        + " · pacing=" + env.pacingMode())
                                        .fontSize(12f)
                                        .color(Color.argb8(0xFF94A3B8))
                        ).gap(4f),
                        Box.of(
                                Flex.column(
                                        Text.of("Weighted FPS").fontSize(11f).color(Color.argb8(0xFF93C5FD)),
                                        Text.of(String.format(Locale.ROOT, "%.1f", report.weightedFps()))
                                                .fontSize(28f).color(Color.WHITE)
                                ).gap(2f)
                        ).padding(16f, 8f).cornerRadius(10f).background(Color.argb8(0xFF1E3A8A)),
                        Flex.row(
                                ActionButton.of("Re-run", onRerun),
                                ActionButton.of(switchBackendLabel, onSwitchBackend),
                                ActionButton.of("Copy Markdown", onCopyMarkdown)
                        ).gap(8f)
                ).gap(16f)
        ).padding(20f, 16f).background(Color.argb8(0xFF0F172A));

        return Box.of(
                Flex.column(
                        header,
                        Box.of(VirtualTable.of(rows, BenchmarkReport.SceneResult::id, columns)).padding(16f, 8f)
                ).gap(8f)
        ).background(Color.argb8(0xFF0B1120));
    }

    /// Formats a concise status pill label for each scene row.
    private static String statusLabel(BenchmarkReport.SceneResult result) {
        if (!result.passed()) return "FAIL";
        if (result.idleAudit()) return "IDLE_OK";
        if (result.expectZeroSteadyCommits()) return "ZERO_COMMIT";
        return "PASS";
    }
}
