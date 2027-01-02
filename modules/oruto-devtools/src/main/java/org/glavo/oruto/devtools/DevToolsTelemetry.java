package org.glavo.oruto.devtools;

import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.CommitSnapshot;
import org.glavo.oruto.core.input.EventRouteTrace;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import java.util.*;
import org.jetbrains.annotations.*;

/// Bounded histories shared between the UI writer and the presentation worker.
@NotNullByDefault
public final class DevToolsTelemetry {
    /// Commit and presentation timings in microseconds. A negative present time denotes an unpresented commit.
    @NotNullByDefault
    public record Frame(long version, int dirtyMask, long commitMicros, long presentMicros,
                        float damageRatio, int tiles, int damageRects, long syncedBytes, int nodes, int tickers,
                        long acquireWaitMicros, long rasterMicros, long submitMicros, int transferRegions) {
        /// Creates a frame entry without three-stage presentation timings or transfer region count.
        public Frame(long version, int dirtyMask, long commitMicros, long presentMicros,
                     float damageRatio, int tiles, int damageRects, long syncedBytes, int nodes, int tickers) {
            this(version, dirtyMask, commitMicros, presentMicros, damageRatio, tiles, damageRects, syncedBytes,
                    nodes, tickers, 0L, 0L, 0L, 0);
        }

        /// Compact transfer count for the HUD and the performance history.
        public String syncLabel() {
            return syncedBytes < 1024 ? syncedBytes + " B" : String.format(Locale.ROOT, "%.1f KiB", syncedBytes / 1024d);
        }

        /// Compact three-stage latency summary in milliseconds, or empty when stage timings are absent.
        public String stageSummary() {
            if (acquireWaitMicros == 0 && rasterMicros == 0 && submitMicros == 0) return "";
            return String.format(Locale.ROOT, "W %.2f / R %.2f / S %.2f ms",
                    acquireWaitMicros / 1000d, rasterMicros / 1000d, submitMicros / 1000d);
        }
    }

    /// Publication identity without a reference to the signal or its value.
    @NotNullByDefault
    public record Write(long sourceId, @Nullable String label, long revision, int affectedObservers) {}

    /// A logical damage rectangle on the unscaled host timeline.
    @NotNullByDefault
    public record Flash(Rect bounds, long startNanos) {}

    /// Maximum flash lifetime in host nanoseconds.
    public static final long FADE_NANOS = 600_000_000L;
    /// Default maximum number of event routing traces retained in the ring buffer.
    public static final int DEFAULT_EVENT_TRACE_CAPACITY = 256;
    /// Ring indexed by commit version, including skipped frames.
    private final @Nullable Frame[] frames = new Frame[64];
    /// Versions for which the application changed independently of the overlay.
    private final long[] changed = new long[64];
    /// Actual completion timestamps.
    private final long[] times = new long[60];
    /// Publication and damage histories in reverse chronological order.
    private final ArrayDeque<Write> writes = new ArrayDeque<>();
    /// Recent damage only.
    private final ArrayDeque<Flash> highlights = new ArrayDeque<>();
    /// Bounded ring buffer of captured event route traces, newest first.
    private final ArrayDeque<EventRouteTrace> eventTraces = new ArrayDeque<>();
    /// Maximum capacity of {@link #eventTraces}.
    private final int eventTraceCapacity;
    /// High water marks.
    private long latest, presented;
    /// Last successful submission, independent of commit versions.
    private long lastPresentationId;

    /// Last successful submission including independent animation frames.
    public synchronized long lastPresentationId() {
        return lastPresentationId;
    }

    /// Latest unscaled UI time.
    private long now;
    /// Optional active backend summary string (for example hybrid mode and transition reason).
    private volatile @Nullable String backendSummary;
    /// Optional render graph snapshot from the most recent presented frame.
    private volatile @Nullable RenderGraphStats renderGraphStats;

    /// Starts with empty histories and {@link #DEFAULT_EVENT_TRACE_CAPACITY}.
    public DevToolsTelemetry() {
        this(DEFAULT_EVENT_TRACE_CAPACITY);
    }

    /// Starts with empty histories and an explicit event trace ring buffer capacity.
    public DevToolsTelemetry(int eventTraceCapacity) {
        if (eventTraceCapacity <= 0) {
            throw new IllegalArgumentException("eventTraceCapacity must be positive: " + eventTraceCapacity);
        }
        this.eventTraceCapacity = eventTraceCapacity;
        Arrays.fill(changed, -1L);
    }

    /// Captures the UI half of a frame.
    synchronized void commit(CommitSnapshot snapshot, long nanos, int nodes, int tickers, long time, boolean app) {
        now = time;
        latest = snapshot.commitVersion();
        int index = (int) latest & 63;
        changed[index] = app ? latest : -1;
        frames[index] = new Frame(latest, snapshot.dirtyMaskProcessed(), nanos / 1000, -1, 0, 0, 0, 0, nodes, tickers);
    }

    /// Associates asynchronous results only with the matching commit.
    synchronized void present(Scene scene, @Nullable Rect damage, long elapsed, boolean flash) {
        present(scene, damage == null ? null : DamageRegion.of(damage), null, elapsed, flash);
    }

    /// Records logical coverage separately from measured tile and transfer counts.
    synchronized void present(Scene scene, @Nullable DamageRegion damage, @Nullable PresentationMetrics metrics,
                              long elapsed, boolean flash) {
        present(scene, damage, metrics, elapsed, flash, scene.commitVersion());
    }

    /// Associates a submission with its logical commit.
    synchronized void present(Scene scene, @Nullable DamageRegion damage, @Nullable PresentationMetrics metrics,
                              long elapsed, boolean flash, long presentationId) {
        lastPresentationId = presentationId;
        long version = scene.commitVersion();
        int index = (int) version & 63;
        @Nullable Frame frame = frames[index];
        if (frame != null && frame.version() != version || version + 64 <= latest) return;
        if (frame == null) {
            latest = Math.max(latest, version);
            frame = new Frame(version, 0, 0, -1, 0, 0, 0, 0, 0, 0);
        }
        times[(int) (presented++ % 60)] = System.nanoTime();
        var size = scene.viewportSize();
        var viewport = new Rect(0, 0, size.width(), size.height());
        boolean measured = metrics != null && metrics.totalTiles() > 0;
        var touched = IntDamageRegion.EMPTY;
        double area = 0;
        double scale = scene.scaleFactor() / 32d;
        for (var rect : damage == null ? List.of(viewport) : damage.rects()) {
            var clipped = viewport.intersect(rect);
            if (clipped.isEmpty()) continue;
            area += (double) clipped.width() * clipped.height();
            if (!measured) {
                int x = (int) Math.floor(clipped.x() * scale);
                int y = (int) Math.floor(clipped.y() * scale);
                int right = (int) Math.ceil(clipped.maxX() * scale);
                int bottom = (int) Math.ceil(clipped.maxY() * scale);
                touched = touched.union(new IntRect(x, y, right - x, bottom - y));
            }
            if (flash && changed[index] == version) {
                if (highlights.size() == 32) highlights.removeLast();
                highlights.addFirst(new Flash(clipped, now));
            }
        }
        float ratio = viewport.isEmpty() ? 0
                : (float) Math.clamp(area / ((double) size.width() * size.height()), 0, 1);
        int tiles = measured ? metrics.dirtyTiles() : (int) touched.totalPixels();
        int rects = metrics != null ? metrics.damageRects() : damage == null ? 1 : damage.size();
        frames[index] = new Frame(version, frame.dirtyMask(), frame.commitMicros(), elapsed / 1000,
                ratio, tiles, rects, metrics == null ? 0 : metrics.syncedBytes(), frame.nodes(), frame.tickers(),
                metrics == null ? 0 : metrics.acquireWaitNanos() / 1000,
                metrics == null ? 0 : metrics.rasterNanos() / 1000,
                metrics == null ? 0 : metrics.submitNanos() / 1000,
                metrics == null ? 0 : metrics.transferRegions());
    }

    /// Captures only scalar diagnostics.
    synchronized void publish(long id, @Nullable String label, long revision, int count) {
        if (writes.size() == 64) writes.removeLast();
        writes.addFirst(new Write(id, label, revision, count));
    }

    /// Appends a routed event trace into the bounded ring buffer, evicting the oldest when full.
    public synchronized void recordEventTrace(EventRouteTrace trace) {
        Objects.requireNonNull(trace, "trace");
        if (eventTraces.size() == eventTraceCapacity) eventTraces.removeLast();
        eventTraces.addFirst(trace);
    }

    /// Returns captured event route traces in newest-first order.
    public synchronized @Unmodifiable List<EventRouteTrace> eventTraces() {
        return List.copyOf(eventTraces);
    }

    /// Returns the number of currently retained event route traces.
    public synchronized int eventTraceCount() {
        return eventTraces.size();
    }

    /// Returns the configured maximum capacity of the event trace ring buffer.
    public int eventTraceCapacity() {
        return eventTraceCapacity;
    }

    /// Clears only the captured event route traces.
    public synchronized void clearEventTraces() {
        eventTraces.clear();
    }

    /// Current presentation rate over at most sixty completions.
    public synchronized int fps() {
        if (presented < 2) return 0;
        int count = (int) Math.min(60, presented);
        long last = times[(int) ((presented - 1) % 60)];
        if (System.nanoTime() - last > 1_000_000_000L) return 0;
        return Math.round((count - 1) * 1e9f / Math.max(1, last - times[(int) ((presented - count) % 60)]));
    }

    /// Newest frames first.
    public synchronized @Unmodifiable List<Frame> frames() {
        var list = new ArrayList<Frame>();
        for (int i = 0; i < 64; i++) {
            @Nullable var f = frames[(int) (latest - i) & 63];
            if (f != null && f.version() == latest - i) list.add(f);
        }
        return List.copyOf(list);
    }

    /// Recent writes, newest first.
    public synchronized @Unmodifiable List<Write> signals() { return List.copyOf(writes); }

    /// Recent application damage.
    public synchronized @Unmodifiable List<Flash> flashes() { return List.copyOf(highlights); }

    /// Whether another fade frame is due.
    synchronized boolean flashing() { return !highlights.isEmpty(); }

    /// Drops expired highlights.
    synchronized void expire(long time) {
        while (!highlights.isEmpty() && time - highlights.getLast().startNanos() >= FADE_NANOS) highlights.removeLast();
    }

    /// Immediately clears all active damage highlights.
    synchronized void clearFlashes() {
        highlights.clear();
    }

    /// Records the latest active backend summary reported by the presenter.
    public void setBackendSummary(@Nullable String summary) {
        this.backendSummary = summary;
    }

    /// Returns the latest active backend summary, or {@code null} when unspecified.
    public @Nullable String backendSummary() {
        return backendSummary;
    }

    /// Records the latest render graph statistics snapshot reported by the presenter.
    public void setRenderGraphStats(@Nullable RenderGraphStats stats) {
        this.renderGraphStats = stats;
    }

    /// Returns the latest render graph statistics snapshot, or {@code null} when unavailable.
    public @Nullable RenderGraphStats renderGraphStats() {
        return renderGraphStats;
    }

    /// Resets all histories.
    public synchronized void clear() {
        Arrays.fill(frames, null);
        Arrays.fill(changed, -1L);
        latest = presented = 0;
        highlights.clear();
        writes.clear();
        eventTraces.clear();
        renderGraphStats = null;
    }
}
