package org.glavo.oruto.core.host;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import java.util.function.LongSupplier;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import java.util.concurrent.FutureTask;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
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
    /// Scheduling policy borrowed for the lifetime of this surface.
    private final RenderExecutor executor;
    /// Whether a pool turn is queued or running, guarded by this monitor.
    private boolean poolScheduled;
    /// A signal arrived during a pool turn.
    private boolean poolWakeRequested;
    /// Current timer identity, invalidated even if its callback has already started.
    private @Nullable DelayedTick delayedTick;
    /// Queued deltas for asynchronous rendering.
    private final @Nullable SlowConsumerChannel channel;
    /// Dedicated consumer, if enabled.
    private final @Nullable Thread worker;
    /// Current logical holds, guarded by this monitor.
    private @Unmodifiable Set<ResourceKey> pins = Set.of();
    /// Last image dependency set corresponding to {@link #pins}, guarded by this monitor.
    private @Unmodifiable Set<ImageResourceId> pinnedImages = Set.of();
    /// Last font dependency set corresponding to {@link #pins}, guarded by this monitor.
    private @Unmodifiable Set<FontResourceId> pinnedFonts = Set.of();
    /// Highest commit version submitted to the channel or inline presenter, guarded by this monitor.
    private long publishedVersion = -1;
    /// Pending delta leases use commit versions in a separate namespace.
    private final ConsumerId pendingConsumer = new ConsumerId(NEXT_ID.incrementAndGet());
    /// Monotonic host time.
    private final LongSupplier clock;
    /// Mirror demand, checked independently of primary commits.
    private final BooleanSupplier demand;
    /// Live time between independent composition samples, in nanoseconds.
    private final LongSupplier compositionIntervalNanos;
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
    /// Published independently of the damage baseline, which may be discarded between frames.
    private volatile PresentedVisualPose visualPose = PresentedVisualPose.EMPTY;
    /// Propagated on the next UI commit or during shutdown.
    private volatile @Nullable Throwable failure;

    /// Starts an idle worker only for asynchronous sessions.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderThreadingMode mode) {
        this(surface, presenter, tracker, mode, false);
    }

    /// Mirror workers share the native consumer ID allocator.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderThreadingMode mode,
              boolean mirror) {
        this(surface, presenter, tracker, RenderExecutor.fromMode(mode), mirror, System::nanoTime,
                surface::compositionIntervalNanos, () -> true);
    }

    /// Configures host time, fixed pacing and optional viewer demand.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderThreadingMode mode,
              boolean mirror, LongSupplier clock, long intervalNanos, BooleanSupplier demand) {
        this(surface, presenter, tracker, RenderExecutor.fromMode(mode), mirror, clock, intervalNanos, demand);
    }

    /// Configures a borrowed scheduler with a fixed composition interval.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderExecutor executor,
              boolean mirror, LongSupplier clock, long intervalNanos, BooleanSupplier demand) {
        this(surface, presenter, tracker, executor, mirror, clock, positiveInterval(intervalNanos), demand);
    }

    /// Configures a borrowed scheduler and a live composition interval supplier.
    FramePump(Surface surface, SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderExecutor executor,
              boolean mirror, LongSupplier clock, LongSupplier intervalNanos, BooleanSupplier demand) {
        this.executor = executor;
        this.clock = clock;
        this.demand = demand;
        compositionIntervalNanos = Objects.requireNonNull(intervalNanos);
        this.surface = surface;
        this.presenter = presenter;
        this.tracker = tracker;
        if (executor.isInline()) {
            channel = null;
            worker = null;
        } else {
            var mailbox = new SlowConsumerChannel(pendingConsumer, surface.surfaceGeneration(), 1 << 20, tracker);
            channel = mailbox;
            if (executor.usesDedicatedThread()) {
                worker = Thread.ofPlatform().name((mirror ? "Oruto-Mirror-" : "Oruto-Render-") + consumer.value())
                        .unstarted(() -> drain(mailbox));
                worker.start();
            } else {
                worker = null;
            }
        }
    }

    /// Advances logical pins even while the surface is occluded.
    void publish(Scene scene, boolean active) {
        checkFailure();
        var images = scene.imageDependencies();
        var fonts = scene.fontDependencies();
        @Unmodifiable Set<ResourceKey> next;
        synchronized (this) {
            // Fast path avoids rebuilding HashSet/ResourceKey wrappers when scene resources are unchanged.
            if (pinnedImages.equals(images) && pinnedFonts.equals(fonts)) {
                next = pins;
            } else {
                next = dependencies(images, fonts);
                if (!pins.equals(next)) {
                    tracker.replaceScenePins(pins, next);
                    pins = next;
                }
                pinnedImages = images;
                pinnedFonts = fonts;
            }
            if (active && scene.commitVersion() > publishedVersion) publishedVersion = scene.commitVersion();
        }
        if (!active) return;
        if (channel == null) {
            install(scene, next);
            render(scene, clock.getAsLong(), false);
        } else {
            channel.publish(scene, List.of());
            signalWorker();
        }
    }

    /// Resolves both resource namespaces for a scene snapshot.
    private static @Unmodifiable Set<ResourceKey> dependencies(Scene scene) {
        return dependencies(scene.imageDependencies(), scene.fontDependencies());
    }

    /// Resolves both resource namespaces once per distinct dependency pair.
    private static @Unmodifiable Set<ResourceKey> dependencies(
            @Unmodifiable Set<ImageResourceId> images, @Unmodifiable Set<FontResourceId> fonts) {
        if (images.isEmpty() && fonts.isEmpty()) return Set.of();
        var next = new HashSet<ResourceKey>(images.size() + fonts.size());
        for (var id : images) next.add(ResourceKey.of(id));
        for (var id : fonts) next.add(ResourceKey.of(id));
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
    synchronized void setActive(boolean active) {
        if (surfaceActive == active) return;
        surfaceActive = active;
        if (!active) cancelTick();
        if (active || worker != null) signalWorker();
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
            signalWorker();
        }
    }

    /// Drops logical pins while in-flight frames retain their own leases.
    synchronized void suspendMirror() {
        cancelTick();
        replay = false;
        if (!surfaceActive) return;
        surfaceActive = false;
        basePinned = false;
        replaceBasePins(Set.of());
        trimming = true;
        releasePins();
        signalWorker();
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
            signalWorker();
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

    /// A stale timer cannot wake a paused surface or displace a newer timer.
    @NotNullByDefault
    private final class DelayedTick implements Runnable {
        /// Removes the scheduled task immediately.
        private final Runnable cancel;

        /// Arms a single composition deadline under the pump lock.
        DelayedTick(long delay) {
            cancel = executor.scheduleAfter(delay, this);
        }

        /// Resumes the actor only if this deadline still belongs to it.
        @Override
        public void run() {
            synchronized (FramePump.this) {
                if (delayedTick != this) return;
                delayedTick = null;
                signalWorker();
            }
        }
    }

    /// Invalidates the current deadline under the pump lock.
    private void cancelTick() {
        if (delayedTick != null) {
            delayedTick.cancel.run();
            delayedTick = null;
        }
    }

    /// Coalesces concurrent requests without losing a signal at the end of a turn.
    private synchronized void signalWorker() {
        if (worker != null) {
            LockSupport.unpark(worker);
        } else if (!executor.isInline() && !stopping && failure == null) {
            cancelTick();
            if (poolScheduled) poolWakeRequested = true;
            else submitTurn();
        }
    }

    /// Publishes the next turn while holding the scheduling lock.
    private void submitTurn() {
        poolScheduled = true;
        try {
            executor.execute(this::drainPooled);
        } catch (RuntimeException | Error cause) {
            fail(cause);
            throw cause;
        }
    }

    /// Yields to other surfaces after at most one presentation or control operation.
    private void drainPooled() {
        try {
            synchronized (this) {
                // Requests received while queued are covered by this turn.
                poolWakeRequested = false;
            }
            var mailbox = Objects.requireNonNull(channel);
            step(mailbox);
            long delay = tickDelay();
            synchronized (this) {
                boolean requested = poolWakeRequested;
                if (mailbox.hasPending() || barrier != null || trimming || replay && base != null
                        || !stopping && (requested || delay == 0)) {
                    submitTurn();
                } else {
                    poolScheduled = false;
                    if (!stopping && surfaceActive && !resetDamage && delay > 0) delayedTick = new DelayedTick(delay);
                }
                notifyAll();
            }
        } catch (Throwable cause) {
            fail(cause);
        }
    }

    /// Parks between requests and drains pending work on shutdown.
    private void drain(SlowConsumerChannel mailbox) {
        try {
            while (true) {
                if (step(mailbox)) continue;
                if (stopping) {
                    if (!mailbox.hasPending()) return;
                    continue;
                }
                long delay = tickDelay();
                if (delay < 0) LockSupport.park(this);
                else if (delay > 0) LockSupport.parkNanos(this, delay);
            }
        } catch (Throwable cause) {
            fail(cause);
        }
    }

    /// Releases platform waiters after a fatal presentation failure.
    private synchronized void fail(Throwable cause) {
        failure = cause;
        poolScheduled = false;
        notifyAll();
    }

    /// Returns the remaining animation delay, or a negative value for indefinite idle.
    private long tickDelay() {
        if (stopping || !surfaceActive || base == null || !ticking || resetDamage) return -1;
        if (!demand.getAsBoolean()) {
            suspendMirror();
            return -1;
        }
        return Math.max(0, nextTickNanos - clock.getAsLong());
    }

    /// Consumes one mailbox delta, control request or due composition tick.
    private boolean step(SlowConsumerChannel mailbox) {
        @Nullable var delta = mailbox.poll();
        if (delta != null) {
            Scene next = base == null ? Objects.requireNonNull(delta.fullSnapshot()) : SceneDeltaEngine.apply(base, delta);
            install(next, dependencies(next));
            tracker.markFrameSuperseded(pendingConsumer, delta.targetVersion());
            if (replay || resetDamage) {
                replay = false;
                resetDamage = false;
                clearDamage();
            }
            render(next, clock.getAsLong(), false);
        } else if (replay && base != null && replay(mailbox)) {
            render(base, clock.getAsLong(), false);
        } else if (barrier != null) {
            if (mailbox.hasPending()) return true;
            barrier.run();
            synchronized (this) {
                barrier = null;
                notifyAll();
            }
        } else if (trimming) {
            if (mailbox.hasPending()) return true;
            trim();
            synchronized (this) {
                trimming = false;
                notifyAll();
            }
        } else if (tickDelay() == 0 && !mailbox.hasPending() && !stopping && barrier == null && !trimming) {
            render(Objects.requireNonNull(base), clock.getAsLong(), true);
        } else {
            return false;
        }
        return true;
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
        if (!executor.isInline() || !hasActiveCompositionWork(nowNanos)) return false;
        return render(Objects.requireNonNull(base), nowNanos, true);
    }

    /// Leases resources while the base still holds them, even if a mirror disconnects concurrently.
    private synchronized long acquire() {
        if (!surfaceActive || !basePinned) return 0;
        long id = ++nextPresentationId;
        tracker.applyFrameLease(consumer, id, renderBasePins);
        return id;
    }

    /// Validates a fixed composition interval and adapts it to a supplier.
    private static LongSupplier positiveInterval(long intervalNanos) {
        if (intervalNanos <= 0) throw new IllegalArgumentException("Nonpositive composition interval");
        return () -> intervalNanos;
    }

    /// Presents a single sample and retires its lease independently of the commit version.
    private boolean render(Scene scene, long now, boolean tick) {
        if (!surfaceActive) return false;
        var pose = scratch.sample(scene, now);
        long interval = Math.max(1L, compositionIntervalNanos.getAsLong());
        nextTickNanos = now + interval;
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
                if (!pose.isEmpty()) {
                    visualPose = new PresentedVisualPose(scene.commitVersion(), pid, pose.copyImmutable());
                } else if (visualPose != PresentedVisualPose.EMPTY) {
                    visualPose = PresentedVisualPose.EMPTY;
                }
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
        if (executor.isInline()) {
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
        signalWorker();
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
        if (executor.isInline()) clearDamage();
        else synchronized (this) {
            resetDamage = true;
            cancelTick();
        }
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

    /// Returns a coherent commit, submission identity and pose for animated output.
    PresentedVisualPose presentedVisualPose() {
        return visualPose;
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
            signalWorker();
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
        } else if (channel != null) {
            stopPooled();
        }
        visualPose = PresentedVisualPose.EMPTY;
        if (channel != null) channel.close();
        clearDamage();
        base = null;
        basePinned = false;
        replaceBasePins(Set.of());
        checkFailure();
    }

    /// Disarms the timer and waits for the last queued or in-flight turn.
    private synchronized void stopPooled() {
        stopping = true;
        cancelTick();
        @Nullable var reset = surface.queryCapability(PresentationSurfaceResetCapability.class);
        boolean interrupted = false;
        while (poolScheduled) {
            try {
                if (reset != null) reset.servicePresentationRequests();
                wait(reset == null ? 0 : 2);
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    /// Called after the UI has released its mounts and their resource holds.
    synchronized void releasePins() {
        tracker.replaceScenePins(pins, Set.of());
        pins = Set.of();
        tracker.collectReclaimable();
    }
}
