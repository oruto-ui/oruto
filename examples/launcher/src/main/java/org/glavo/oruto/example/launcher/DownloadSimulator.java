package org.glavo.oruto.example.launcher;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.charts.data.StreamingSeries;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Deterministic scheduler. Only occupied transfer slots request frames.
@NotNullByDefault
final class DownloadSimulator {
    /// Window preferences and installation targets.
    private final LauncherStore store;
    /// Searchable virtual packages.
    final @Unmodifiable List<CatalogItem> catalog;
    /// Transfer rows in enqueue order.
    final Signal<@Unmodifiable List<DownloadTask>> tasks = Signal.of(List.of());
    /// Receipts survive clearing the queue.
    private final Signal<@Unmodifiable Set<String>> installed = Signal.of(Set.of());
    /// Last sixty instantaneous rates, in MB/s.
    final StreamingSeries rates = StreamingSeries.withCapacity(60);
    /// Five-sample moving average.
    final StreamingSeries average = StreamingSeries.withCapacity(60);
    /// Recent rate samples.
    private final ArrayDeque<Double> recent = new ArrayDeque<>();
    /// Monotonic task ids.
    private int sequence;
    /// Simulation time, excluding idle intervals.
    private double seconds;
    /// Next telemetry sample.
    private double nextSample;

    /// Creates a catalog with multiple versions and loader variants.
    DownloadSimulator(LauncherStore store) {
        this.store = store;
        var packages = new ArrayList<CatalogItem>();
        for (var category : Category.values()) {
            for (int i = 0; i < 12; i++) {
                var game = store.instances.peek().get(i % 4);
                String name = category == Category.MOD && i == 0 ? "Vertex API" :
                        InstanceLibrary.prefix(i) + " " + switch (category) {
                            case GAME -> game.gameVersion();
                            case MOD -> "Lights";
                            case RESOURCE -> "Weave";
                            case SHADER -> "Prism";
                            case MODPACK -> "Expedition";
                        };
                packages.add(new CatalogItem(category.name() + i, category, name, game.badge(), InstanceLibrary.prefix(i + 4)
                        + " Studio", 135782 - i * 9001, List.of(game.gameVersion()), game.loader(), (18L + 4L * i) << 20));
            }
        }
        catalog = List.copyOf(packages);
    }

    /// Resolves an existing task for this target and package.
    Optional<DownloadTask> find(CatalogItem item) {
        int target = store.selectedInstanceId.get();
        return tasks.get().stream().filter(t -> t.item().equals(item) && t.target() == target
                && t.stage() != DownloadStage.COMPLETED).findFirst();
    }

    /// Consults the current manifest so deleting a mod makes it installable again.
    boolean installed(CatalogItem item) {
        var inventory = store.library.current();
        return switch (item.category()) {
            case MOD -> inventory.mods().get().stream().anyMatch(mod -> mod.id().equals(item.id()));
            case RESOURCE -> inventory.resources().get().stream().anyMatch(pack -> pack.name().equals(item.title()));
            case SHADER -> inventory.shaders().get().stream().anyMatch(pack -> pack.name().equals(item.title()));
            case GAME, MODPACK -> installed.get().contains(item.id());
        };
    }

    /// Enqueues a package without duplicating active work.
    void enqueue(CatalogItem item) {
        if (installed(item) || find(item).isPresent()) return;
        var list = new ArrayList<>(tasks.peek());
        list.add(new DownloadTask(++sequence, store.selectedInstanceId.peek(), item, DownloadStage.QUEUED,
                TransferPhase.RESOLVING, 0, 0, 0, ""));
        schedule(list);
    }

    /// Currently occupied slots.
    long active() {
        return tasks.get().stream().filter(t -> t.stage() == DownloadStage.DOWNLOADING).count();
    }

    /// Rebalances when the concurrency setting changes.
    void rebalance() {
        schedule(new ArrayList<>(tasks.peek()));
    }

    /// Promotes queued tasks and returns excess work to the queue.
    private void schedule(ArrayList<DownloadTask> list) {
        int slots = store.settings.peek().maxConcurrentDownloads();
        boolean wake = active() == 0;
        for (int i = 0; i < list.size(); i++) {
            var t = list.get(i);
            if (t.stage() == DownloadStage.DOWNLOADING && slots-- <= 0) list.set(i, t.move(DownloadStage.QUEUED));
        }
        for (int i = 0; i < list.size() && slots > 0; i++) {
            var t = list.get(i);
            if (t.stage() == DownloadStage.QUEUED) {
                list.set(i, t.move(DownloadStage.DOWNLOADING));
                slots--;
            }
        }
        tasks.set(List.copyOf(list));
        if (wake && active() > 0) store.context.session().runtime().notifyTickerActive();
    }

    /// Pauses, cancels or requeues one transfer. Retrying cancelled work starts from zero.
    void control(int id, DownloadStage next) {
        var list = new ArrayList<>(tasks.peek());
        list.replaceAll(t -> {
            if (t.id() != id || t.stage() == DownloadStage.COMPLETED) return t;
            if (next == DownloadStage.QUEUED && t.stage() != DownloadStage.PAUSED) {
                return new DownloadTask(id, t.target(), t.item(), next, TransferPhase.RESOLVING, 0, 0, 0, "");
            }
            return t.move(next);
        });
        schedule(list);
    }

    /// Removes completed rows while retaining installation receipts.
    void clearCompleted() {
        tasks.set(tasks.peek().stream().filter(t -> t.stage() != DownloadStage.COMPLETED).toList());
    }

    /// Advances by virtual seconds in bounded steps, including stage and queue transitions.
    void step(double deltaSeconds) {
        while (deltaSeconds > 1e-9 && active() > 0) {
            double dt = Math.min(deltaSeconds, 0.1);
            deltaSeconds -= dt;
            seconds += dt;
            var list = new ArrayList<>(tasks.peek());
            list.replaceAll(t -> t.stage() == DownloadStage.DOWNLOADING ? advance(t, dt) : t);
            schedule(list);
            if (seconds >= nextSample || active() == 0) {
                nextSample = seconds + 0.2;
                double rate = list.stream().mapToLong(DownloadTask::speedBytesPerSec).sum() / 1e6;
                recent.addLast(rate);
                if (recent.size() > 5) recent.removeFirst();
                rates.append(seconds, rate);
                average.append(seconds, recent.stream().mapToDouble(Double::doubleValue).average().orElse(0));
            }
        }
    }

    /// Resolves metadata, streams chunks, optionally verifies and installs.
    private DownloadTask advance(DownloadTask t, double dt) {
        var phase = t.phase();
        double age = t.phaseSeconds() + dt;
        long done = t.bytesDone();
        long speed = 0;
        switch (phase) {
            case RESOLVING -> {
                if (age >= 0.4) phase = TransferPhase.CHUNKS;
            }
            case CHUNKS -> {
                double base = switch (store.settings.peek().mirrorSource()) {
                    case OFFICIAL -> 4;
                    case BALANCED -> 7;
                    case CACHE -> 16;
                };
                speed = (long) ((base + 1.6 * Math.sin(seconds * 3 + t.id())) * 1e6);
                done = Math.min(t.item().sizeBytes(), done + Math.round(dt * speed));
                if (done == t.item().sizeBytes()) {
                    phase = store.settings.peek().verify() ? TransferPhase.VERIFYING : TransferPhase.INSTALLING;
                }
            }
            case VERIFYING -> {
                if (age >= 0.6) phase = TransferPhase.INSTALLING;
            }
            case INSTALLING -> {
                if (age >= 0.4) {
                    store.library.install(t.target(), t.item());
                    var receipts = new HashSet<>(installed.peek());
                    receipts.add(t.item().id());
                    installed.set(Set.copyOf(receipts));
                    return t.move(DownloadStage.COMPLETED);
                }
            }
        }
        return new DownloadTask(t.id(), t.target(), t.item(), t.stage(), phase, done, speed,
                phase == t.phase() ? age : 0, "");
    }
}
