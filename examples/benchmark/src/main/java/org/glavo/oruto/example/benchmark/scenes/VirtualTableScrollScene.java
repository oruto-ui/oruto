package org.glavo.oruto.example.benchmark.scenes;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.collection.ColumnPin;
import org.glavo.oruto.widgets.collection.RowExtentPolicy;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// 10,000-row VirtualTable with variable row heights, frozen start column, status badges,
/// and live incremental ListDelta insertions while scrolling smoothly.
@NotNullByDefault
public final class VirtualTableScrollScene implements BenchmarkScene {
    /// Initial row count.
    private static final int INITIAL_ROWS = 10_000;

    /// Immutable telemetry row model.
    @NotNullByDefault
    public record BenchRow(int id, String service, String status, double latencyMs, String detail, float rowHeight) {}

    private @Nullable ListDataModel<BenchRow> model;
    private @Nullable ScrollController verticalScroll;
    private int nextId;

    @Override public String id() { return "virtual_table_scroll"; }
    @Override public String title() { return "VirtualTable Scroll (10k Rows)"; }
    @Override public String category() { return "Widgets"; }
    @Override public float weight() { return 1.25f; }
    @Override public String description() { return "10k-row variable-height VirtualTable with pinned column, badges, and live ListDelta inserts"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        var rng = new Random(cx.seed() ^ 0x7AB1EL);
        var initial = new ArrayList<BenchRow>(INITIAL_ROWS);
        String[] services = {"gateway", "scheduler", "rasterizer", "glyph-cache", "compositor", "storage"};
        String[] statuses = {"OK", "WARN", "SYNC", "IDLE"};
        for (int i = 0; i < INITIAL_ROWS; i++) {
            float height = 30f + (i % 3) * 10f;
            initial.add(new BenchRow(
                    i,
                    services[i % services.length] + "-" + (i % 12),
                    statuses[i % statuses.length],
                    0.8 + rng.nextDouble() * 14.0,
                    "Region " + (i % 8) + " · seq=" + i,
                    height));
        }
        var data = new ListDataModel<>(initial, BenchRow::id);
        var scroll = new ScrollController();
        model = data;
        verticalScroll = scroll;
        nextId = INITIAL_ROWS;

        var columns = List.<TableColumn<BenchRow>>of(
                new TableColumn<BenchRow>("id", "ID", 96f, 72f, 160f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() -> "#" + row.get().id())).fontSize(12f))
                                .padding(8f, 4f))
                        .withPin(ColumnPin.LEFT),
                new TableColumn<>("service", "Service", 180f, 120f, 320f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() -> row.get().service())).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("status", "Status", 120f, 96f, 200f, true, null,
                        (row, _) -> Box.of(Badge.of(Signal.computed(() -> row.get().status()))
                                .tone(Tone.INFORMATIVE)).padding(6f, 4f)),
                new TableColumn<>("latency", "Latency", 120f, 96f, 200f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() ->
                                String.format(java.util.Locale.ROOT, "%.2f ms", row.get().latencyMs()))).fontSize(12f))
                                .padding(8f, 4f)),
                new TableColumn<>("detail", "Detail", 320f, 160f, 640f, true, null,
                        (row, _) -> Box.of(Text.of(Signal.computed(() -> row.get().detail())).fontSize(12f))
                                .padding(8f, 4f))
        );

        var table = VirtualTable.of(data, BenchRow::id, columns)
                .rowExtentPolicy(RowExtentPolicy.variable(36f, BenchRow::rowHeight))
                .verticalController(scroll);
        return Box.of(table).background(Color.argb8(0xFF0F172A));
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        @Nullable var data = model;
        @Nullable var scroll = verticalScroll;
        if (data != null && frameIndex % 3 == 0) {
            int id = nextId++;
            data.insert(0, new BenchRow(id, "live-ingest", "SYNC", 1.25 + (frameIndex % 9) * 0.4,
                    "Inserted at frame " + frameIndex, 34f));
        }
        if (scroll != null && scroll.isAttached()) {
            float offset = (frameIndex * 29f) % 40_000f;
            scroll.jumpTo(offset);
        }
    }

    @Override
    public void reset() {
        model = null;
        verticalScroll = null;
        nextId = 0;
    }
}
