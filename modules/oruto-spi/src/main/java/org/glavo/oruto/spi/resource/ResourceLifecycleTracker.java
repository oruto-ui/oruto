package org.glavo.oruto.spi.resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thread-safe resource lifetimes shared by scene owners, frame consumers and device queues.
/// Registration starts without pins. Callers must pin or lease resources before allowing collection.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ResourceLifecycleTracker {
    /// One live registration, independent of earlier uses of the same key.
    @NotNullByDefault
    private static final class Resource {
        /// Cleanup obligation of this registration.
        final ResourceOwnership ownership;
        /// Owned deallocation or borrowed release notification.
        final Runnable release;
        /// Outstanding fence high-water marks by queue.
        final Map<QueueKey, Long> fences = new HashMap<>();
        /// Logical and cache holds.
        long pins;
        /// Applied and submitted frame holds.
        long leases;

        /// Starts an unpinned lifetime.
        Resource(ResourceOwnership ownership, Runnable release) {
            this.ownership = ownership;
            this.release = release;
        }

        /// Reports the first remaining barrier to collection.
        ResourceLivenessState state() {
            if (pins > 0) return ResourceLivenessState.ACTIVE;
            return leases == 0 && fences.isEmpty()
                    ? ResourceLivenessState.RECLAIMABLE : ResourceLivenessState.PENDING_RECLAMATION;
        }
    }

    /// Consumers may use the same commit number independently.
    @NotNullByDefault
    private record FrameId(ConsumerId consumer, long number) {
        /// Accepts nonnegative frame IDs.
        FrameId {
            Objects.requireNonNull(consumer);
            if (number < 0) throw new IllegalArgumentException("Negative frame ID");
        }
    }

    /// Live frame and the exact resource lifetimes leased at application.
    @NotNullByDefault
    private static final class Frame {
        /// A frame holds at most one lease per resource.
        final @Unmodifiable List<Resource> resources;
        /// Live until submission and presentation, supersession or abort.
        FrameExecutionState state = FrameExecutionState.APPLIED;

        /// Acquires all leases together after validation.
        Frame(List<Resource> held) {
            resources = List.copyOf(held);
            for (Resource resource : resources) resource.leases++;
        }
    }

    /// Terminal diagnostics never retain leases or payloads.
    private static final int HISTORY_LIMIT = 4096;
    /// Active registrations, including those awaiting collection.
    private final Map<ResourceKey, Resource> resources = new HashMap<>();
    /// Reclaimed keys retain only ownership for the last 4096 collections until reuse.
    private final LinkedHashMap<ResourceKey, ResourceOwnership> reclaimed = new LinkedHashMap<>();
    /// Frames still holding consumer leases.
    private final Map<FrameId, Frame> frames = new HashMap<>();
    /// Recent outcomes in completion order.
    private final LinkedHashMap<FrameId, FrameExecutionState> history = new LinkedHashMap<>();
    /// Monotonic device progress kept without boxing each signal.
    @NotNullByDefault
    private static final class Progress {
        /// Last completed submission.
        long value;
        /// Device generation was invalidated.
        boolean invalid;
        /// Some registered frames may still require this queue.
        boolean pending;
    }

    /// Unpinned internal allocations need only their final queue fence.
    @NotNullByDefault
    private record Retirement(Progress progress, long fence, Runnable release) {}

    /// Driver allocations awaiting their final use.
    private final List<Retirement> retired = new ArrayList<>();
    /// Changes that may have made a registration collectible.
    private boolean changed;
    /// Completion may arrive before a submission is reported.
    private final Map<QueueKey, Progress> completed = new HashMap<>();
    /// Generations that can never block reclamation again.
    private final Set<Long> invalid = new HashSet<>();
    /// Total lifetimes reclaimed, including reused keys.
    private long total;

    /// Optional catalog whose permanent pins outlive this tracker's scenes and frames.
    private volatile @Nullable ResourceLifecycleTracker catalog;

    /// Allows scene references to a disjoint namespace of externally pinned resources.
    /// Configure once before use. The owner must keep every shared pin until this tracker retires.
    public synchronized void borrowPinnedResourcesFrom(ResourceLifecycleTracker owner) {
        if (owner == this || catalog != null) throw new IllegalStateException("Invalid shared catalog");
        catalog = Objects.requireNonNull(owner);
    }

    /// Excludes permanent catalog pins without nesting independent tracker locks.
    private @Unmodifiable Set<ResourceKey> localPins(Set<ResourceKey> keys) {
        @Nullable var owner = catalog;
        if (owner == null || keys.isEmpty()) return Set.copyOf(keys);
        var local = new HashSet<ResourceKey>();
        synchronized (owner) {
            for (var key : keys) {
                @Nullable var resource = owner.resources.get(key);
                if (resource == null || resource.pins == 0) local.add(key);
            }
        }
        return Set.copyOf(local);
    }

    /// Starts with no registrations or outstanding work.
    public ResourceLifecycleTracker() {}

    /// Registers an allocation to be freed once all holds retire.
    public synchronized void registerOwned(ResourceKey key, Runnable freeAction) {
        register(key, ResourceOwnership.OWNED, freeAction);
    }

    /// Registers a notification only. The external allocation stays under its owner's control.
    public synchronized void registerBorrowed(ResourceKey key, Runnable releaseCallback) {
        register(key, ResourceOwnership.BORROWED, releaseCallback);
    }

    /// A new lifetime may replace only a reclaimed one.
    private void register(ResourceKey key, ResourceOwnership ownership, Runnable action) {
        Objects.requireNonNull(key);
        Objects.requireNonNull(action);
        if (resources.containsKey(key)) throw new IllegalStateException("Duplicate resource " + key);
        resources.put(key, new Resource(ownership, action));
        reclaimed.remove(key);
        changed = true;
    }

    /// Requires a live registration.
    private Resource live(ResourceKey key) {
        @Nullable Resource resource = resources.get(key);
        if (resource == null) throw new IllegalStateException("No live registration for " + key);
        return resource;
    }

    /// Adds a logical or cache hold.
    public synchronized void pin(ResourceKey key) {
        live(key).pins++;
    }

    /// Releases one existing pin.
    public synchronized void unpin(ResourceKey key) {
        Resource resource = live(key);
        if (resource.pins == 0) throw new IllegalStateException("No pin for " + key);
        resource.pins--;
        changed = true;
    }

    /// Atomically transfers one scene's pins. Invalid inputs leave all counts unchanged.
    public void replaceScenePins(Set<ResourceKey> previous, Set<ResourceKey> current) {
        @Unmodifiable Set<ResourceKey> before = localPins(previous);
        @Unmodifiable Set<ResourceKey> after = localPins(current);
        synchronized (this) {
            for (ResourceKey key : before) {
                if (live(key).pins == 0) throw new IllegalStateException("No pin for " + key);
            }
            for (ResourceKey key : after) live(key);
            for (ResourceKey key : after) live(key).pins++;
            for (ResourceKey key : before) live(key).pins--;
            changed = true;
        }
    }

    /// Leases the registered subset of the frame. A reclaimed key must first be re-registered.
    /// A frame ID must be unique among the consumer's outstanding frames.
    public void applyFrameLease(ConsumerId consumer, long frameId, Set<ResourceKey> keys) {
        FrameId id = new FrameId(consumer, frameId);
        @Unmodifiable Set<ResourceKey> snapshot = Set.copyOf(keys);
        synchronized (this) {
            if (frames.containsKey(id)) throw new IllegalStateException("Duplicate frame " + id);
            var held = new ArrayList<Resource>(snapshot.size());
            for (ResourceKey key : snapshot) {
                @Nullable Resource resource = resources.get(key);
                if (resource != null) held.add(resource);
                else if (reclaimed.containsKey(key)) throw new IllegalStateException("Reclaimed resource " + key);
            }
            frames.put(id, new Frame(held));
            history.remove(id);
        }
    }

    /// Requires a live frame, optionally at a particular transition point.
    private Frame requireFrame(FrameId id, @Nullable FrameExecutionState expected) {
        @Nullable Frame frame = frames.get(id);
        if (frame == null || expected != null && frame.state != expected) {
            throw new IllegalStateException("Invalid frame transition for " + id);
        }
        return frame;
    }

    /// Releases queue leases without affecting outstanding device fences.
    private void finish(FrameId id, Frame frame, FrameExecutionState outcome) {
        for (Resource resource : frame.resources) resource.leases--;
        history.put(id, outcome);
        changed = true;
        if (history.size() > HISTORY_LIMIT) history.pollFirstEntry();
    }

    /// Skips a frame before submission and releases its leases immediately.
    public synchronized void markFrameSuperseded(ConsumerId consumer, long frameId) {
        FrameId id = new FrameId(consumer, frameId);
        Frame frame = requireFrame(id, FrameExecutionState.APPLIED);
        frames.remove(id);
        finish(id, frame, FrameExecutionState.SUPERSEDED);
    }

    /// Adds a device hold independent of the consumer lease.
    public synchronized void markFrameSubmitted(ConsumerId consumer, long frameId, QueueKey queue, long fenceValue) {
        Objects.requireNonNull(queue);
        if (fenceValue < 0) throw new IllegalArgumentException("Negative fence");
        Frame frame = requireFrame(new FrameId(consumer, frameId), FrameExecutionState.APPLIED);
        Progress progress = progress(queue);
        if (!progress.invalid && fenceValue > progress.value) {
            progress.pending = true;
            for (Resource resource : frame.resources) resource.fences.merge(queue, fenceValue, Math::max);
        }
        frame.state = FrameExecutionState.SUBMITTED;
    }

    /// Ends a submitted frame's lease even when its device work remains outstanding.
    public synchronized void markFramePresented(ConsumerId consumer, long frameId) {
        FrameId id = new FrameId(consumer, frameId);
        Frame frame = requireFrame(id, FrameExecutionState.SUBMITTED);
        frames.remove(id);
        finish(id, frame, FrameExecutionState.PRESENTED);
    }

    /// Cancels an applied or submitted frame.
    public synchronized void markFrameAborted(ConsumerId consumer, long frameId) {
        FrameId id = new FrameId(consumer, frameId);
        Frame frame = requireFrame(id, null);
        frames.remove(id);
        finish(id, frame, FrameExecutionState.ABORTED);
    }

    /// Revokes all outstanding leases for one consumer.
    public synchronized void disconnectConsumer(ConsumerId consumer) {
        Objects.requireNonNull(consumer);
        var iterator = frames.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry.getKey().consumer().equals(consumer)) {
                finish(entry.getKey(), entry.getValue(), FrameExecutionState.ABORTED);
                iterator.remove();
            }
        }
    }

    /// Looks up a stable counter, including late signals from retired generations.
    private Progress progress(QueueKey queue) {
        @Nullable Progress result = completed.get(queue);
        if (result == null) {
            result = new Progress();
            result.invalid = invalid.contains(queue.deviceGeneration());
            completed.put(queue, result);
        }
        return result;
    }

    /// Transfers an internal allocation with no remaining pins or consumer leases to the collector.
    /// Cleanup runs exactly once after the last submission completes or its generation is invalidated.
    public synchronized void retireOwned(QueueKey queue, long lastFence, Runnable release) {
        if (lastFence < 0) throw new IllegalArgumentException("Negative fence");
        retired.add(new Retirement(progress(Objects.requireNonNull(queue)), lastFence, Objects.requireNonNull(release)));
    }

    /// Advances a queue monotonically. Late notifications for retired devices are ignored.
    public synchronized void signalQueueFence(QueueKey queue, long completedFence) {
        if (completedFence < 0) throw new IllegalArgumentException("Negative fence");
        Progress progress = progress(queue);
        if (progress.invalid || completedFence <= progress.value) return;
        progress.value = completedFence;
        if (!progress.pending) return;
        progress.pending = false;
        for (Resource resource : resources.values()) {
            @Nullable Long required = resource.fences.get(queue);
            if (required == null) continue;
            if (required > completedFence) progress.pending = true;
            else {
                resource.fences.remove(queue);
                changed = true;
            }
        }
    }

    /// Retires every queue of the lost or unloaded generation, preserving consumer holds.
    public synchronized void invalidateDevice(long deviceGeneration) {
        if (deviceGeneration <= 0) throw new IllegalArgumentException("Invalid device generation");
        if (!invalid.add(deviceGeneration)) return;
        completed.forEach((queue, progress) -> {
            if (queue.deviceGeneration() == deviceGeneration) progress.invalid = true;
        });
        changed = true;
        for (Resource resource : resources.values()) {
            resource.fences.keySet().removeIf(queue -> queue.deviceGeneration() == deviceGeneration);
        }
    }

    /// Claims eligible lifetimes atomically and runs cleanup outside the lock.
    /// Rethrows the first failure after attempting all callbacks. Failed callbacks are never retried.
    public int collectReclaimable() {
        @Nullable List<Runnable> actions = null;
        synchronized (this) {
            for (int i = retired.size() - 1; i >= 0; i--) {
                Retirement item = retired.get(i);
                if (!item.progress.invalid && item.progress.value < item.fence) continue;
                if (actions == null) actions = new ArrayList<>();
                actions.add(item.release);
                Retirement tail = retired.removeLast();
                if (i < retired.size()) retired.set(i, tail);
                total++;
            }
            if (changed) {
                changed = false;
                var iterator = resources.entrySet().iterator();
                while (iterator.hasNext()) {
                    var entry = iterator.next();
                    Resource resource = entry.getValue();
                    if (resource.state() == ResourceLivenessState.RECLAIMABLE) {
                        if (actions == null) actions = new ArrayList<>();
                        actions.add(resource.release);
                        reclaimed.put(entry.getKey(), resource.ownership);
                        if (reclaimed.size() > HISTORY_LIMIT) reclaimed.pollFirstEntry();
                        iterator.remove();
                        total++;
                    }
                }
            }
        }
        if (actions == null) return 0;
        @Nullable Throwable failure = null;
        for (Runnable action : actions) {
            try {
                action.run();
            } catch (RuntimeException | Error problem) {
                if (failure == null) failure = problem;
                else if (failure != problem) failure.addSuppressed(problem);
            }
        }
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
        return actions.size();
    }

    /// Reports the latest lifetime's cleanup obligation, including recent collections.
    public synchronized ResourceOwnership resourceOwnership(ResourceKey key) {
        @Nullable ResourceOwnership previous = reclaimed.get(key);
        return previous == null ? live(key).ownership : previous;
    }

    /// Reports eligibility for a registered key.
    public synchronized ResourceLivenessState resourceState(ResourceKey key) {
        return reclaimed.containsKey(key) ? ResourceLivenessState.RECLAIMED : live(key).state();
    }

    /// Reports a live frame or one of the last 4096 terminal states, otherwise null.
    public synchronized @Nullable FrameExecutionState frameState(ConsumerId consumer, long frameId) {
        FrameId id = new FrameId(consumer, frameId);
        @Nullable Frame frame = frames.get(id);
        return frame == null ? history.get(id) : frame.state;
    }

    /// Number of registrations not yet reclaimed.
    public synchronized int activeResourceCount() {
        return resources.size() + retired.size();
    }

    /// Number of unpinned resources blocked by consumers or device work.
    public synchronized int pendingReclamationCount() {
        int count = 0;
        for (Retirement item : retired) {
            if (!item.progress.invalid && item.progress.value < item.fence) count++;
        }
        for (Resource resource : resources.values()) {
            if (resource.state() == ResourceLivenessState.PENDING_RECLAMATION) count++;
        }
        return count;
    }

    /// Number of claimed lifetimes since construction.
    public synchronized long totalReclaimedCount() {
        return total;
    }
}
