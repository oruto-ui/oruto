package org.glavo.oruto.core.host;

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
    /// Last successful presentation, confined to the presenter thread.
    private @Nullable Scene previous;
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
        this.surface = surface;
        this.presenter = presenter;
        this.tracker = tracker;
        if (mode == RenderThreadingMode.INLINE) {
            channel = null;
            worker = null;
        } else {
            var mailbox = new SlowConsumerChannel(consumer, surface.surfaceGeneration(), 1 << 20, tracker);
            channel = mailbox;
            worker = Thread.ofPlatform().name((mirror ? "Oruto-Mirror-" : "Oruto-Render-") + consumer.value()).unstarted(() -> drain(mailbox));
            worker.start();
        }
    }

    /// Advances logical pins even while the surface is occluded.
    void publish(Scene scene, boolean active) {
        checkFailure();
        var next = new HashSet<ResourceKey>();
        for (var id : scene.imageDependencies()) next.add(ResourceKey.of(id));
        for (var id : scene.fontDependencies()) next.add(ResourceKey.of(id));
        @Unmodifiable Set<ResourceKey> currentPins;
        synchronized (this) {
            if (!pins.equals(next)) {
                tracker.replaceScenePins(pins, next);
                pins = Set.copyOf(next);
            }
            currentPins = pins;
            if (active && scene.commitVersion() > publishedVersion) {
                publishedVersion = scene.commitVersion();
            }
        }
        if (!active) return;
        if (channel == null) {
            tracker.applyFrameLease(consumer, scene.commitVersion(), currentPins);
            render(scene);
        } else {
            channel.publish(scene, List.of());
            LockSupport.unpark(worker);
        }
    }

    /// Re-presents the latest scene if nothing has been presented yet without duplicating channel versions.
    synchronized void republishIfUnpresented(Scene scene) {
        checkFailure();
        if (stopping || presented > 0) return;
        if (channel == null) {
            previous = null;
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
        trimming = true;
        releasePins();
        LockSupport.unpark(worker);
    }

    /// A negotiation change can require another full draw of the same commit.
    synchronized void mirror(Scene scene, boolean refresh) {
        if (scene.commitVersion() < enqueued) return;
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
    private synchronized boolean replay(SlowConsumerChannel mailbox, Scene scene) {
        if (!replay || mailbox.hasPending()) return false;
        replay = false;
        previous = null;
        tracker.applyFrameLease(consumer, scene.commitVersion(), pins);
        return true;
    }

    /// Parks between requests and drains pending work on shutdown.
    private void drain(SlowConsumerChannel mailbox) {
        try {
            @Nullable Scene base = null;
            while (true) {
                var delta = mailbox.poll();
                if (delta == null) {
                    if (replay && base != null && replay(mailbox, base)) {
                        render(base);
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
                    LockSupport.park(this);
                    continue;
                }
                base = base == null ? Objects.requireNonNull(delta.fullSnapshot()) : SceneDeltaEngine.apply(base, delta);
                if (replay || resetDamage) {
                    replay = false;
                    resetDamage = false;
                    previous = null;
                }
                render(base);
            }
        } catch (Throwable cause) {
            synchronized (this) {
                failure = cause;
                notifyAll();
            }
        }
    }

    /// The presenter returns only after the software buffer is no longer in use.
    private void render(Scene scene) {
        long version = scene.commitVersion();
        tracker.markFrameSubmitted(consumer, version, queue, version);
        boolean success = false;
        try {
            @Nullable DamageRegion damage = previous == null ? null : SceneDamage.computeDamageRegion(previous, scene);
            synchronized (presenter) {
                success = presenter.present(surface, scene, damage);
            }
        } finally {
            previous = success ? scene : null;
            if (success) {
                tracker.markFramePresented(consumer, version);
                presented = version;
            } else {
                tracker.markFrameAborted(consumer, version);
            }
            tracker.signalQueueFence(queue, version);
        }
    }

    /// Drains published frames before mutating presenter state on its owning thread.
    synchronized void runBarrier(Runnable action) {
        checkFailure();
        if (stopping || barrier != null || Thread.holdsLock(presenter)) {
            throw new IllegalStateException("Presenter is busy or closed");
        }
        if (worker == null) {
            synchronized (presenter) {
                previous = null;
                action.run();
            }
            return;
        }
        var task = new FutureTask<Void>(() -> {
            synchronized (presenter) {
                previous = null;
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
        runBarrier(presenter::hibernate);
    }

    /// Forces the next submission to repaint the full surface rather than reusing prior damage.
    void invalidateDamage() {
        if (worker == null) previous = null;
        else resetDamage = true;
    }

    /// Retains the delta base but forces full damage after reactivation.
    private void trim() {
        previous = null;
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
        previous = null;
        checkFailure();
    }

    /// Called after the UI has released its mounts and their resource holds.
    synchronized void releasePins() {
        tracker.replaceScenePins(pins, Set.of());
        pins = Set.of();
        tracker.collectReclaimable();
    }
}
