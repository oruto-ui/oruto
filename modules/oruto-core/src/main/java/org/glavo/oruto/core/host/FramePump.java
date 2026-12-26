package org.glavo.oruto.core.host;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import java.util.function.LongSupplier;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import java.util.concurrent.FutureTask;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.scene.sync.SceneDeltaEngine;
import org.glavo.oruto.scene.sync.SlowConsumerChannel;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.glavo.oruto.spi.resource.ConsumerId;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.Surface;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// One surface's synchronous queue or asynchronous single-slot mailbox.
@NotNullByDefault
final class FramePump implements AutoCloseable {
    /// One outstanding synchronous mutation, submitted by the platform thread.
    private volatile @Nullable FutureTask<Void> barrier;

    /// Independent queue namespaces for windows and their owned popups.
    private static final AtomicLong NEXT_ID = new AtomicLong();
    /// Local software consumer.
    private final ConsumerId consumer = new ConsumerId(NEXT_ID.incrementAndGet());
    /// Only this pump signals this queue's completion.
    private final QueueKey queue = new QueueKey(consumer.value(), 0);
    /// Target retained until the last fence completes.
    private final Surface surface;
    /// Synchronous rasterization boundary.
    private final SurfacePresenter presenter;
    /// Resource ledger shared by the window family.
    private final ResourceLifecycleTracker tracker;
    /// Queued deltas for the dedicated worker, absent in inline mode.
    private final @Nullable SlowConsumerChannel channel;
    /// Dedicated consumer, if enabled.
    private final @Nullable Thread worker;
    /// Current logical holds, guarded by this monitor.
    private @Unmodifiable Set<ResourceKey> pins = Set.of();
    /// Highest commit version submitted to the channel or inline presenter, guarded by this monitor.
    private long publishedVersion = -1;
    /// Pending delta leases use commit versions in a separate namespace.
    private final ConsumerId pendingConsumer = new ConsumerId(NEXT_ID.incrementAndGet());
    /// Monotonic host time.
    private final LongSupplier clock;
    /// Mirror demand, checked independently of primary commits.
    private final BooleanSupplier demand;
    /// Time between samples, in nanoseconds.
    private final long compositionIntervalNanos;
    /// Earliest next render-side sample.
    private long nextTickNanos;
    /// Submission identity on this consumer.
    private long nextPresentationId;
    /// Successful submissions, including composition ticks.
    private volatile long presentedFrameCount;
    /// Latest successful submission identity.
    private volatile long lastPresentationId;
    /// Current presentation permission.
    private volatile boolean surfaceActive = true;
    /// Last reconstructed snapshot, retained for incremental delivery.
    private @Nullable Scene base;
    /// Resources held across independent samples, guarded by this monitor.
    private @Unmodifiable Set<ResourceKey> renderBasePins = Set.of();
    /// A suspended mirror must reacquire its base before submitting again.
    private boolean basePinned;
    /// Last successful presentation, confined to the presenter thread.
    private @Nullable Scene lastPresentedScene;
    /// Sample corresponding to the retained pixels.
    private @Nullable EvaluatedPose lastPresentedPose;
    /// Alternating workspaces keep the previous presentation intact during comparison.
    private EvaluatedPose.Workspace scratch = new EvaluatedPose.Workspace();
    /// Workspace backing the previous sample.
    private EvaluatedPose.Workspace retained = new EvaluatedPose.Workspace();
    /// True until a final sample has been delivered or proven visually redundant.
    private boolean ticking;
    /// One UI writer may request a synchronous barrier after its last publication.
    private volatile boolean trimming;
    /// A fresh browser baseline is needed even without a new commit.
    private volatile boolean replay;
    /// Forces the next newly published frame to repaint full damage without replaying the stale base.
    private volatile boolean resetDamage;
    /// Last version submitted to the mirror channel.
    private long enqueued = -1;
    /// Set when no more producers can publish.
    private volatile boolean stopping;
    /// Latest successfully displayed commit, including after shutdown.
    private volatile long presented;
    /// Propagated on the next UI commit or during shutdown.
    private volatile @Nullable Throwable failure;

    /// Starts an idle worker only for asynchronous sessions.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderThreadingMode mode) {
        this(surface, presenter, tracker, mode, false);
    }

    /// Mirror workers share the native consumer ID allocator.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderThreadingMode mode,
              boolean mirror) {
        this(surface, presenter, tracker, mode, mirror, System::nanoTime, surface.compositionIntervalNanos(), () -> true);
    }

    /// Configures host time, pacing and optional viewer demand.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderThreadingMode mode,
              boolean mirror, LongSupplier clock, long intervalNanos, BooleanSupplier demand) {
        if (intervalNanos <= 0) throw new IllegalArgumentException("Nonpositive composition interval");
        this.clock = clock;
        this.demand = demand;
        compositionIntervalNanos = intervalNanos;
        this.surface = surface;
        this.presenter = presenter;
        this.tracker = tracker;
        if (mode == RenderThreadingMode.INLINE) {
            channel = null;
            worker = null;
        } else {
            var mailbox = new SlowConsumerChannel(pendingConsumer, surface.surfaceGeneration(), 1 << 20, tracker);
            channel = mailbox;
            worker = Thread.ofPlatform().name((mirror ? "Oruto-Mirror-" : "Oruto-Render-") + consumer.value()).unstarted(() -> drain(mailbox));
            worker.start();
        }
    }

    /// Advances logical pins even while the surface is occluded.
    void publish(Scene scene, boolean active) {
        checkFailure();
        var next = dependencies(scene);
        synchronized (this) {
            if (!pins.equals(next)) {
                tracker.replaceScenePins(pins, next);
                pins = next;
            }
            if (active && scene.commitVersion() > publishedVersion) publishedVersion = scene.commitVersion();
        }
        if (!active) return;
        if (channel == null) {
            install(scene, next);
            render(scene, clock.getAsLong(), false);
        } else {
            channel.publish(scene, List.of());
            LockSupport.unpark(worker);
        }
    }

    /// Resolves both resource namespaces once per snapshot.
    private static @Unmodifiable Set<ResourceKey> dependencies(Scene scene) {
        if (scene.imageDependencies().isEmpty() && scene.fontDependencies().isEmpty()) return Set.of();
        var next = new HashSet<ResourceKey>();
        for (var id : scene.imageDependencies()) next.add(ResourceKey.of(id));
        for (var id : scene.fontDependencies()) next.add(ResourceKey.of(id));
        return Set.copyOf(next);
    }

    /// Acquires the new base before retiring the old one or its mailbox lease.
    private synchronized void install(Scene scene, Set<ResourceKey> resources) {
        base = scene;
        ticking = false;
        basePinned = surfaceActive;
        replaceBasePins(basePinned ? resources : Set.of());
    }

    /// Transitions base ownership atomically with respect to mirror suspension.
    private synchronized void replaceBasePins(Set<ResourceKey> resources) {
        if (renderBasePins.equals(resources)) return;
        tracker.replaceScenePins(renderBasePins, resources);
        renderBasePins = Set.copyOf(resources);
    }

    /// Enables scheduling. Reactivation waits for a fresh commit or explicit mirror replay.
    void setActive(boolean active) {
        surfaceActive = active;
        LockSupport.unpark(worker);
    }

    /// Re-presents the latest scene if nothing has been presented yet without duplicating channel versions.
    synchronized void republishIfUnpresented(Scene scene) {
        checkFailure();
        if (stopping || presented > 0) return;
        if (channel == null) {
            clearDamage();
            publish(scene, true);
        } else if (scene.commitVersion() > publishedVersion) {
            publish(scene, true);
        } else {
            replay = true;
            LockSupport.unpark(worker);
        }
    }

    /// Drops logical pins while in-flight frames retain their own leases.
    synchronized void suspendMirror() {
        replay = false;
        if (!surfaceActive) return;
        surfaceActive = false;
        basePinned = false;
        replaceBasePins(Set.of());
        trimming = true;
        releasePins();
        LockSupport.unpark(worker);
    }

    /// A negotiation change can require another full draw of the same commit.
    synchronized void mirror(Scene scene, boolean refresh) {
        if (scene.commitVersion() < enqueued) return;
        refresh |= !surfaceActive;
        surfaceActive = true;
        trimming = false;
        if (refresh) replay = true;
        if (scene.commitVersion() > enqueued) {
            publish(scene, true);
            enqueued = scene.commitVersion();
        } else if (refresh) {
            publish(scene, false);
            LockSupport.unpark(worker);
        }
    }

    /// Reacquires a completed commit only if no newer frame is queued.
    private synchronized boolean replay(SlowConsumerChannel mailbox) {
        if (!replay || mailbox.hasPending()) return false;
        replay = false;
        clearDamage();
        basePinned = true;
        replaceBasePins(pins);
        return true;
    }

    /// Parks between requests and drains pending work on shutdown.
    private void drain(SlowConsumerChannel mailbox) {
        try {
            while (true) {
                var delta = mailbox.poll();
                if (delta == null) {
                    if (replay && base != null && replay(mailbox)) {
                        render(base, clock.getAsLong(), false);
                        continue;
                    }
                    var task = barrier;
                    if (task != null) {
                        if (mailbox.hasPending()) continue;
                        task.run();
                        synchronized (this) {
                            barrier = null;
                            notifyAll();
                        }
                        continue;
                    }
                    if (trimming) {
                        if (mailbox.hasPending()) continue;
                        trim();
                        synchronized (this) {
                            trimming = false;
                            notifyAll();
                        }
                        continue;
                    }
                    if (stopping && !mailbox.hasPending()) return;
                    if (!surfaceActive || base == null || !ticking || resetDamage) {
                        LockSupport.park(this);
                        continue;
                    }
                    if (!demand.getAsBoolean()) {
                        suspendMirror();
                        continue;
                    }
                    long now = clock.getAsLong();
                    long delay = nextTickNanos - now;
                    if (delay > 0) {
                        LockSupport.parkNanos(this, delay);
                    } else if (!mailbox.hasPending() && !stopping && barrier == null && !trimming) {
                        render(base, now, true);
                    }
                    continue;
                }
                Scene next = base == null ? Objects.requireNonNull(delta.fullSnapshot()) : SceneDeltaEngine.apply(base, delta);
                install(next, dependencies(next));
                tracker.markFrameSuperseded(pendingConsumer, delta.targetVersion());
                if (replay || resetDamage) {
                    replay = false;
                    resetDamage = false;
                    clearDamage();
                }
                render(next, clock.getAsLong(), false);
            }
        } catch (Throwable cause) {
            synchronized (this) {
                failure = cause;
                notifyAll();
            }
        }
    }

    /// Discards the damage baseline after a failed presentation or backend reset.
    private void clearDamage() {
        lastPresentedScene = null;
        lastPresentedPose = null;
    }

    /// Includes the first tick past a finite endpoint until its pixels have been delivered.
    boolean hasActiveCompositionWork(long nowNanos) {
        return surfaceActive && base != null && ticking;
    }

    /// Samples an inline presentation callback without entering a UI phase.
    boolean tickComposition(long nowNanos) {
        if (worker != null || !hasActiveCompositionWork(nowNanos)) return false;
        return render(Objects.requireNonNull(base), nowNanos, true);
    }

    /// Leases resources while the base still holds them, even if a mirror disconnects concurrently.
    private synchronized long acquire() {
        if (!surfaceActive || !basePinned) return 0;
        long id = ++nextPresentationId;
        tracker.applyFrameLease(consumer, id, renderBasePins);
        return id;
    }

    /// Presents a single sample and retires its lease independently of the commit version.
    private boolean render(Scene scene, long now, boolean tick) {
        if (!surfaceActive) return false;
        var pose = scratch.sample(scene.compositionTracks(), now);
        nextTickNanos = now + compositionIntervalNanos;
        ticking = pose.hasActiveAnimations();
        @Nullable DamageRegion damage = lastPresentedScene == null ? null
                : SceneDamage.computeDamageRegion(lastPresentedScene, lastPresentedPose, scene, pose);
        // New commits also deliver hit-test and mirror versions, even for unchanged pixels.
        if (tick && damage != null && damage.isEmpty()) return false;
        long pid = acquire();
        if (pid == 0) return false;
        boolean success = false;
        try {
            tracker.markFrameSubmitted(consumer, pid, queue, pid);
            synchronized (presenter) {
                success = presenter.present(surface, scene, pose, damage, pid);
            }
            return success;
        } finally {
            if (success) {
                lastPresentedScene = scene;
                lastPresentedPose = pose;
                var old = retained;
                retained = scratch;
                scratch = old;
                tracker.markFramePresented(consumer, pid);
                presented = scene.commitVersion();
                lastPresentationId = pid;
                presentedFrameCount++;
            } else {
                clearDamage();
                ticking = scene.hasCompositionTracks();
                tracker.markFrameAborted(consumer, pid);
            }
            tracker.signalQueueFence(queue, pid);
        }
    }

    /// Number of successful physical submissions.
    long presentationCount() {
        return presentedFrameCount;
    }

    /// Last successful submission identity, including gaps due to failed attempts.
    long lastPresentationId() {
        return lastPresentationId;
    }

    /// Drains published frames before mutating presenter state on its owning thread.
    synchronized void runBarrier(Runnable action) {
        checkFailure();
        if (stopping || barrier != null || Thread.holdsLock(presenter)) {
            throw new IllegalStateException("Presenter is busy or closed");
        }
        if (worker == null) {
            synchronized (presenter) {
                clearDamage();
                action.run();
            }
            return;
        }
        var task = new FutureTask<Void>(() -> {
            synchronized (presenter) {
                clearDamage();
                action.run();
            }
        }, null);
        @Nullable var reset = surface.queryCapability(PresentationSurfaceResetCapability.class);
        barrier = task;
        LockSupport.unpark(worker);
        boolean interrupted = false;
        while (barrier != null && failure == null) {
            try {
                if (reset != null) reset.servicePresentationRequests();
                wait(reset == null ? 0 : 2);
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        checkFailure();
        if (task.state() == java.util.concurrent.Future.State.FAILED) {
            Throwable cause = task.exceptionNow();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        }
    }

    /// Drains published work and trims resources on the presenter thread.
    void hibernate() {
        runBarrier(this::trim);
    }

    /// Forces the next submission to repaint the full surface rather than reusing prior damage.
    void invalidateDamage() {
        if (worker == null) clearDamage();
        else resetDamage = true;
    }

    /// Retains the delta base but forces full damage after reactivation.
    private void trim() {
        ticking = false;
        basePinned = false;
        replaceBasePins(Set.of());
        clearDamage();
        synchronized (presenter) {
            presenter.hibernate();
        }
    }

    /// Last confirmed visible version.
    long presented() {
        return presented;
    }

    /// Number of submissions replaced before the worker received them.
    long coalesced() {
        return channel == null ? 0 : channel.coalescedFrameCount();
    }

    /// Reports a worker failure without losing the originating exception.
    void checkFailure() {
        if (failure != null) throw new IllegalStateException("Render thread failed", failure);
    }

    /// Stops acceptance and waits for the final in-flight frame before revoking leases.
    @Override
    public void close() {
        if (worker != null) {
            stopping = true;
            LockSupport.unpark(worker);
            boolean interrupted = false;
            @Nullable var reset = surface.queryCapability(PresentationSurfaceResetCapability.class);
            while (worker.isAlive()) {
                try {
                    if (reset != null) reset.servicePresentationRequests();
                    worker.join(reset == null ? 0 : 2);
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            Objects.requireNonNull(channel).close();
        }
        clearDamage();
        base = null;
        basePinned = false;
        replaceBasePins(Set.of());
        checkFailure();
    }

    /// Called after the UI has released its mounts and their resource holds.
    synchronized void releasePins() {
        tracker.replaceScenePins(pins, Set.of());
        pins = Set.of();
        tracker.collectReclaimable();
    }
}
