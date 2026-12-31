package org.glavo.oruto.example.benchmark;

import java.util.Arrays;
import java.util.Objects;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.example.benchmark.scenes.BenchmarkScene;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Decorating {@link SurfacePresenter} recording per-frame wall times, commit deltas, and
/// {@link PresentationMetrics} into preallocated primitive arrays with zero steady-state GC.
@NotNullByDefault
public final class BenchmarkInstrumentingPresenter implements SurfacePresenter {
    /// 60 Hz frame budget in nanoseconds (16.6667 ms).
    public static final double BUDGET_60HZ_NS = 1_000_000_000.0 / 60.0;
    /// 120 Hz frame budget in nanoseconds (8.3333 ms).
    public static final double BUDGET_120HZ_NS = 1_000_000_000.0 / 120.0;

    /// Underlying presenter performing CPU or GPU presentation.
    private SurfacePresenter delegate;
    /// Whether the active scene window should accumulate statistics.
    private boolean recording;
    /// Preallocated wall-clock frame durations (nanoseconds).
    private long[] wallNanos = new long[256];
    /// Preallocated synchronous present call durations (nanoseconds).
    private long[] presentNanos = new long[256];
    /// Preallocated UI commit durations (nanoseconds).
    private long[] commitNanos = new long[256];
    /// Scratch copy reused for percentile sorting.
    private long[] sortScratch = new long[256];
    /// Number of recorded presentation samples in the active scene.
    private int frameSampleCount;
    /// Number of recorded UI commit samples in the active scene.
    private int commitSampleCount;
    /// Number of commits observed since {@link #beginScene}.
    private int commitCount;
    /// Number of presentations completed since {@link #beginScene}.
    private int presentedFrames;
    /// Last seen {@link Scene#commitVersion()} used to detect commits without polling.
    private long lastCommitVersion = -1L;
    /// Timestamp of the previous presentation for wall-clock inter-frame measurement.
    private long lastFrameEndNanos;
    /// Cumulative presentation breakdown counters for the active scene.
    private long totalAcquireWaitNanos;
    private long totalRasterNanos;
    private long totalSubmitNanos;
    private long totalDamageRects;
    private long totalDirtyTiles;
    private long totalTiles;
    private long totalSyncedBytes;
    private long totalTransferRegions;
    /// Most recent presentation metrics returned by {@link #delegate}.
    private @Nullable PresentationMetrics lastMetrics;
    /// Last computed live FPS for the optional HUD badge.
    private volatile double liveFps;
    /// Last computed live dirty-tile percentage for the optional HUD badge.
    private volatile double liveDirtyTilePercent;

    /// Creates an instrumenting wrapper around {@code delegate}.
    public BenchmarkInstrumentingPresenter(SurfacePresenter delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /// Replaces the delegate presenter (for example after a backend switch).
    public void setDelegate(SurfacePresenter delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /// Returns the currently wrapped delegate presenter.
    public SurfacePresenter delegate() {
        return delegate;
    }

    /// Resets per-scene primitive accumulators and starts or stops recording.
    public void beginScene(int expectedSamples, boolean record, long initialCommitVersion) {
        int cap = Math.max(16, expectedSamples);
        if (wallNanos.length < cap) {
            wallNanos = new long[cap];
            presentNanos = new long[cap];
            commitNanos = new long[cap];
            sortScratch = new long[cap];
        }
        frameSampleCount = 0;
        commitSampleCount = 0;
        commitCount = 0;
        presentedFrames = 0;
        lastCommitVersion = initialCommitVersion;
        lastFrameEndNanos = System.nanoTime();
        totalAcquireWaitNanos = 0L;
        totalRasterNanos = 0L;
        totalSubmitNanos = 0L;
        totalDamageRects = 0L;
        totalDirtyTiles = 0L;
        totalTiles = 0L;
        totalSyncedBytes = 0L;
        totalTransferRegions = 0L;
        recording = record;
    }

    /// Suspends recording without clearing accumulated samples.
    public void stopRecording() {
        recording = false;
    }

    /// Records one UI commit cycle invoked by the benchmark runner.
    public void recordCommit(long elapsedNanos, boolean committed) {
        if (!recording || !committed) return;
        ensureCommitCapacity();
        commitNanos[commitSampleCount++] = Math.max(0L, elapsedNanos);
        commitCount++;
    }

    /// Records one complete wall-clock frame interval measured by the benchmark runner.
    public void recordWallFrame(long elapsedNanos) {
        if (!recording) return;
        ensureFrameCapacity();
        wallNanos[frameSampleCount++] = Math.max(0L, elapsedNanos);
        if (elapsedNanos > 0L) {
            liveFps = 1_000_000_000.0 / elapsedNanos;
        }
    }

    /// Returns the number of presentations completed during the active window.
    public int presentedFrames() {
        return presentedFrames;
    }

    /// Returns the number of UI commits observed during the active window.
    public int commitCount() {
        return commitCount;
    }

    /// Returns the most recently sampled live FPS value.
    public double liveFps() {
        return liveFps;
    }

    /// Returns the most recently sampled dirty-tile percentage (`0..100`).
    public double liveDirtyTilePercent() {
        return liveDirtyTilePercent;
    }

    /// Delegates presentation while capturing timing, commit deltas, and {@link PresentationMetrics}.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                           @Nullable DamageRegion logicalDamage, long presentationId) {
        long start = System.nanoTime();
        boolean ok = delegate.present(surface, scene, pose, logicalDamage, presentationId);
        long end = System.nanoTime();
        @Nullable PresentationMetrics metrics = delegate.lastPresentationMetrics();
        lastMetrics = metrics;

        long commitVersion = scene.commitVersion();
        if (recording && ok) {
            if (lastCommitVersion >= 0L && commitVersion > lastCommitVersion) {
                commitCount += (int) (commitVersion - lastCommitVersion);
            }
            lastCommitVersion = commitVersion;

            long presentElapsed = Math.max(0L, end - start);
            int idx = presentedFrames;
            if (idx >= presentNanos.length) {
                presentNanos = Arrays.copyOf(presentNanos, presentNanos.length * 2);
            }
            presentNanos[idx] = presentElapsed;
            presentedFrames = idx + 1;

            if (metrics != null) {
                totalAcquireWaitNanos += metrics.acquireWaitNanos();
                totalRasterNanos += metrics.rasterNanos();
                totalSubmitNanos += metrics.submitNanos();
                totalDamageRects += metrics.damageRects();
                totalDirtyTiles += metrics.dirtyTiles();
                totalTiles += metrics.totalTiles();
                totalSyncedBytes += metrics.syncedBytes();
                totalTransferRegions += metrics.transferRegions();
                if (metrics.totalTiles() > 0) {
                    liveDirtyTilePercent = 100.0 * metrics.dirtyTiles() / metrics.totalTiles();
                }
            }
            lastFrameEndNanos = end;
        }
        return ok;
    }

    /// Builds an immutable {@link BenchmarkReport.SceneResult} from the active window's samples.
    public BenchmarkReport.SceneResult finishScene(BenchmarkScene scene,
                                                   int explicitCommitCount,
                                                   double wallDurationMs,
                                                   @Nullable String error) {
        recording = false;
        int frames = presentedFrames;
        int wallCount = frameSampleCount;
        long[] walls = wallCount > 0 ? wallNanos : presentNanos;
        int activeWallCount = wallCount > 0 ? wallCount : frames;

        double avgFrameMs = meanMillis(walls, activeWallCount);
        double p50Ms = percentileMillis(walls, activeWallCount, 0.50);
        double p95Ms = percentileMillis(walls, activeWallCount, 0.95);
        double p99Ms = percentileMillis(walls, activeWallCount, 0.99);
        double fps = avgFrameMs > 0.0 ? 1000.0 / avgFrameMs : 0.0;
        double jank60 = jankPercent(walls, activeWallCount, BUDGET_60HZ_NS);
        double jank120 = jankPercent(walls, activeWallCount, BUDGET_120HZ_NS);

        double avgCommitMs = meanMillis(commitNanos, commitSampleCount);
        double p95CommitMs = percentileMillis(commitNanos, commitSampleCount, 0.95);
        double avgPresentMs = meanMillis(presentNanos, frames);
        double acquireWaitMs = frames > 0 ? (totalAcquireWaitNanos / (double) frames) / 1_000_000.0 : 0.0;
        double rasterMs = frames > 0 ? (totalRasterNanos / (double) frames) / 1_000_000.0 : 0.0;
        double submitMs = frames > 0 ? (totalSubmitNanos / (double) frames) / 1_000_000.0 : 0.0;
        double dirtyTilePercent = totalTiles > 0 ? 100.0 * totalDirtyTiles / totalTiles : 0.0;
        double avgDamageRects = frames > 0 ? totalDamageRects / (double) frames : 0.0;
        long avgSyncedBytes = frames > 0 ? totalSyncedBytes / frames : 0L;

        int commits = Math.max(commitCount, explicitCommitCount);
        boolean passed = error == null;
        if (passed && scene.expectZeroSteadyCommits() && commits != 0) {
            passed = false;
            error = "Expected 0 steady UI commits, observed " + commits;
        }
        if (passed && scene.isIdleAudit() && (commits != 0 || frames != 0)) {
            passed = false;
            error = "Expected 0 idle commits and 0 presents, observed commits=" + commits + ", presents=" + frames;
        }
        return new BenchmarkReport.SceneResult(
                scene.id(), scene.title(), scene.category(), scene.weight(),
                frames, commits, wallDurationMs,
                avgFrameMs, p50Ms, p95Ms, p99Ms, fps, jank60, jank120,
                avgCommitMs, p95CommitMs, avgPresentMs,
                acquireWaitMs, rasterMs, submitMs,
                dirtyTilePercent, avgDamageRects, avgSyncedBytes,
                scene.expectZeroSteadyCommits(), scene.isIdleAudit(), passed, error);
    }

    /// Grows wall-frame sample storage only if the actual count exceeded the estimate.
    private void ensureFrameCapacity() {
        if (frameSampleCount >= wallNanos.length) {
            wallNanos = Arrays.copyOf(wallNanos, wallNanos.length * 2);
            if (sortScratch.length < wallNanos.length) sortScratch = new long[wallNanos.length];
        }
    }

    /// Grows commit sample storage only if the actual count exceeded the estimate.
    private void ensureCommitCapacity() {
        if (commitSampleCount >= commitNanos.length) {
            commitNanos = Arrays.copyOf(commitNanos, commitNanos.length * 2);
            if (sortScratch.length < commitNanos.length) sortScratch = new long[commitNanos.length];
        }
    }

    /// Computes arithmetic mean in milliseconds.
    private static double meanMillis(long[] samples, int count) {
        if (count <= 0) return 0.0;
        long sum = 0L;
        for (int i = 0; i < count; i++) sum += samples[i];
        return (sum / (double) count) / 1_000_000.0;
    }

    /// Computes nearest-rank percentile in milliseconds using the reused scratch array.
    private double percentileMillis(long[] samples, int count, double quantile) {
        if (count <= 0) return 0.0;
        if (sortScratch.length < count) sortScratch = new long[count];
        System.arraycopy(samples, 0, sortScratch, 0, count);
        Arrays.sort(sortScratch, 0, count);
        int idx = Math.clamp((int) Math.ceil(quantile * count) - 1, 0, count - 1);
        return sortScratch[idx] / 1_000_000.0;
    }

    /// Computes percentage of frames exceeding {@code budgetNanos}.
    private static double jankPercent(long[] samples, int count, double budgetNanos) {
        if (count <= 0) return 0.0;
        int over = 0;
        for (int i = 0; i < count; i++) {
            if (samples[i] > budgetNanos) over++;
        }
        return 100.0 * over / count;
    }

    @Override
    public void hibernate() {
        delegate.hibernate();
    }

    @Override
    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        delegate.configureText(layout, hinting);
    }

    @Override
    public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                               ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        delegate.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
    }

    @Override
    public boolean supportsIndependentPresentation(Surface surface) {
        return delegate.supportsIndependentPresentation(surface);
    }

    @Override
    public @Nullable PresentationMetrics lastPresentationMetrics() {
        return lastMetrics != null ? lastMetrics : delegate.lastPresentationMetrics();
    }
}
