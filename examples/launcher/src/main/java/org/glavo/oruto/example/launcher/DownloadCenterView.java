package org.glavo.oruto.example.launcher;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.CartesianChart;
import org.glavo.oruto.charts.CartesianPlotModel;
import org.glavo.oruto.charts.scale.AxisSpec;
import org.glavo.oruto.charts.trace.LineTrace;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.VirtualList;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Searchable catalog and a live, collapsible transfer monitor.
@NotNullByDefault
final class DownloadCenterView {
    /// Localized controls.
    private final LauncherUI ui;
    /// Background transfer owner.
    private final DownloadSimulator downloads;
    /// Catalog section.
    private final Signal<Category> category = Signal.of(Category.GAME);
    /// Search text.
    private final Signal<String> query = Signal.of("");
    /// Loader restriction.
    private final Signal<String> loader = Signal.of("*");
    /// Version restriction.
    private final Signal<String> version = Signal.of("*");
    /// Queue visibility.
    private final Signal<Boolean> expanded = Signal.of(true);

    /// Shares the scheduler with the sidebar and mod inspector.
    DownloadCenterView(LauncherUI ui) {
        this.ui = ui;
        downloads = ui.store.downloads;
    }

    /// Combines category, title, game version and loader.
    private @Unmodifiable List<CatalogItem> filtered() {
        String text = query.get().strip().toLowerCase(Locale.ROOT);
        return downloads.catalog.stream().filter(item -> item.category() == category.get()
                && (loader.get().equals("*") || loaderName(item.loader()).equals(loader.get()))
                && (version.get().equals("*") || item.supportedVersions().contains(version.get()))
                && item.title().toLowerCase(Locale.ROOT).contains(text)).toList();
    }

    /// Places the queue below the catalog when space is limited.
    WidgetSpec build() {
        var m = ui.m();
        var names = List.of(m.versions(), m.mods(), m.modpacks(), m.resources(), m.shaders());
        var list = VirtualList.of(Signal.computed(this::filtered), CatalogItem::id,
                (entry, _) -> Switch.of(entry, this::item)).estimatedItemExtent(90);
        var catalog = ui.card(Box.of(list).height(470));
        return page(ui.card(ui.wizardActions(), Wrap.create().gap(8).children(Arrays.stream(Category.values())
                        .map(c -> choice(names.get(c.ordinal()), () -> c == category.get(), () -> category.set(c))).toList()),
                bar(Box.of(TextField.controlled(query, query::set).placeholder(m.search()).clearable(true)).width(190),
                        Box.of(ComboBox.controlled(List.of("*", "Vanilla", "Fabric", "Forge", "NeoForge"),
                                v -> v.equals("*") ? m.loader() : v, loader, loader::set)).width(145),
                        Box.of(ComboBox.controlled(List.of("*", "1.21.4", "1.21.1", "1.20.1"),
                                v -> v.equals("*") ? m.version() : v, version, version::set)).width(125),
                        choice(m.queue(), expanded::get, () -> expanded.set(!expanded.peek())))),
                Switch.of(expanded, visible -> visible ? AdaptivePair.of(800, catalog, queue()).weights(11, 10).gap(12) : catalog));
    }

    /// Each recycled package row reads its current receipt and queue status.
    private WidgetSpec item(CatalogItem item) {
        var m = ui.m();
        return Box.of(row(Flex.grow(1, column(ui.heading(item.title()), ui.note(item.summary() + " · " + item.author()),
                        ui.note(item.downloads() + " ↓   ·   " + FileEntry.formatSize(item.sizeBytes()))).gap(3)),
                Switch.of(Signal.computed(() -> downloads.installed(item) ? m.installed()
                        : downloads.find(item).isPresent() ? m.queued() : m.install()), label ->
                        ActionButton.of(label, () -> {
                            downloads.enqueue(item);
                            expanded.set(true);
                        }).disabled(!label.equals(m.install()))))).padding(4, 10);
    }

    /// Displays bounded rate history, aggregate progress and per-task controls.
    private WidgetSpec queue() {
        var m = ui.m();
        var chart = CartesianChart.controlled(Signal.computed(() -> {
            downloads.rates.revision().get();
            return CartesianPlotModel.builder().xAxis(AxisSpec.of(m.seconds())).yAxis(AxisSpec.of("MB/s"))
                    .showModeBar(false)
                    .addTrace(LineTrace.of(m.speed(), downloads.rates.snapshotX(), downloads.rates.snapshotY()).color(ui.palette().accent()))
                    .addTrace(LineTrace.of(m.average(), downloads.average.snapshotX(), downloads.average.snapshotY()).color(ui.palette().positive()))
                    .build();
        }));
        return ui.card(row(Flex.grow(1, Text.of(Signal.computed(() -> m.active() + " · " + downloads.active()))),
                        ActionButton.of(m.clearDone(), downloads::clearCompleted)),
                Box.of(chart).height(175),
                ProgressBar.of(Signal.computedDouble(() -> downloads.tasks.get().stream()
                        .filter(t -> t.stage() != DownloadStage.CANCELLED).mapToDouble(DownloadTask::progress).average().orElse(0))),
                Box.of(VirtualList.of(downloads.tasks, DownloadTask::id, (task, _) ->
                        column(Text.of(Signal.computed(() -> task.get().item().title() + " · " + status(task.get()))).maxLines(1),
                                ProgressBar.of(Signal.computedDouble(() -> task.get().progress())),
                                Switch.of(Signal.computed(() -> task.get().stage()), stage -> controls(task.peek().id(), stage)))
                                .gap(6)).estimatedItemExtent(92)).height(220));
    }

    /// Actions available in the selected scheduler state.
    private WidgetSpec controls(int id, DownloadStage stage) {
        var m = ui.m();
        if (stage == DownloadStage.COMPLETED) return Badge.of(m.installed());
        if (stage == DownloadStage.CANCELLED || stage == DownloadStage.FAILED) {
            return ActionButton.of(m.retry(), () -> downloads.control(id, DownloadStage.QUEUED));
        }
        boolean paused = stage == DownloadStage.PAUSED;
        return bar(ActionButton.of(paused ? m.resume() : m.pause(), () -> downloads.control(id,
                        paused ? DownloadStage.QUEUED : DownloadStage.PAUSED)),
                ActionButton.of(m.cancel(), () -> downloads.control(id, DownloadStage.CANCELLED)));
    }

    /// Localized phase and current speed.
    private String status(DownloadTask t) {
        var m = ui.m();
        return switch (t.stage()) {
            case COMPLETED -> m.installed();
            case PAUSED -> m.paused();
            case QUEUED -> m.queued();
            case FAILED -> m.failed() + " " + t.errorMessage();
            case CANCELLED -> m.cancelled();
            case DOWNLOADING -> switch (t.phase()) {
                case RESOLVING -> m.resolve();
                case CHUNKS -> m.chunks() + " " + Math.round(t.speedBytesPerSec() / 1e6) + " MB/s";
                case VERIFYING -> m.verifying();
                case INSTALLING -> m.installing();
            };
        };
    }
}
