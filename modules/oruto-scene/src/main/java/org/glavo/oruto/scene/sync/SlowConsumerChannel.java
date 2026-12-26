package org.glavo.oruto.scene.sync;

import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.resource.ConsumerId;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.SyncDeliveryMode;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-slot mailbox for one consumer. Publication never waits for presentation or a fence.
/// The budget covers queued patch data and reliable records, excluding the shared latest scene
/// and fixed mailbox overhead. Record overflow uses temporary storage until delivery or close.
/// Each polled frame keeps its lease until the consumer retires it using the target commit version.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SlowConsumerChannel implements AutoCloseable {
    /// Exclusive owner of this channel's frame leases.
    private final ConsumerId consumerId;
    /// Maximum retained queue charge.
    private final long maxBufferedBytes;
    /// Optional shared lifetime authority.
    private final @Nullable ResourceLifecycleTracker tracker;
    /// Current view incarnation.
    private long viewGeneration;
    /// Most recently published scene, including a possible unpolled frame.
    private @Nullable Scene latest;
    /// Pending visual changes relative to the last poll.
    private @Nullable SceneDelta pending;
    /// Independent ordered stream for the pending delivery.
    private ReliableBacklog records = new ReliableBacklog();
    /// Frames skipped before delivery.
    private long coalesced;
    /// Incremental deliveries replaced with scene references on overflow.
    private long fallbacks;
    /// A disconnected channel must be reset before it can publish again.
    private boolean disconnected;

    /// Accepts nonnegative generations and budgets. Zero permits only shared snapshots
    /// and control records backed by temporary storage.
    public SlowConsumerChannel(ConsumerId consumerId, long viewGeneration, long maxBufferedBytes,
                               @Nullable ResourceLifecycleTracker tracker) {
        if (viewGeneration < 0 || maxBufferedBytes < 0) throw new IllegalArgumentException("Negative generation or budget");
        this.consumerId = Objects.requireNonNull(consumerId);
        this.viewGeneration = viewGeneration;
        this.maxBufferedBytes = maxBufferedBytes;
        this.tracker = tracker;
    }

    /// Publishes a strictly newer frame. Records retain publication order across all visual skips.
    /// Failure to stage overflow or acquire the frame leaves the previous delivery intact.
    public synchronized void publish(Scene newScene, List<ReliableRecord> reliableRecords) {
        if (disconnected) throw new IllegalStateException("Disconnected consumer");
        Objects.requireNonNull(newScene);
        if (latest != null && newScene.commitVersion() <= latest.commitVersion()) {
            throw new IllegalArgumentException("Commit versions must increase within a view");
        }
        @Unmodifiable List<ReliableRecord> batch = List.copyOf(reliableRecords);
        long cost = ReliableBacklog.estimate(batch);
        SceneDelta next;
        if (latest == null || pending != null && pending.deliveryMode() == SyncDeliveryMode.FULL_SNAPSHOT) {
            // Never diff against a snapshot that hasn't left the mailbox.
            next = SceneDeltaEngine.snapshot(viewGeneration, pending == null ? 0 : pending.baseVersion(),
                    newScene, List.of());
        } else {
            next = SceneDeltaEngine.diff(viewGeneration, latest, newScene, List.of());
            if (pending != null) next = SceneDeltaEngine.coalesce(pending, next);
        }
        boolean overflow = next.deliveryMode() != SyncDeliveryMode.FULL_SNAPSHOT
                && next.estimatedBytes() > maxBufferedBytes - records.bytes() - cost;
        if (overflow) next = SceneDeltaEngine.snapshot(viewGeneration, next.baseVersion(), newScene, List.of());
        var accept = records.stage(batch, cost, maxBufferedBytes - next.estimatedBytes());
        if (tracker != null) {
            tracker.applyFrameLease(consumerId, newScene.commitVersion(), dependencies(newScene));
            if (pending != null) tracker.markFrameSuperseded(consumerId, pending.targetVersion());
        }
        accept.run();
        if (overflow) fallbacks++;
        if (pending != null) coalesced++;
        pending = next;
        latest = newScene;
    }

    /// Projects both resource namespaces into the lease set.
    private static Set<ResourceKey> dependencies(Scene scene) {
        var keys = new HashSet<ResourceKey>();
        for (var image : scene.imageDependencies()) keys.add(ResourceKey.of(image));
        for (var font : scene.fontDependencies()) keys.add(ResourceKey.of(font));
        return keys;
    }

    /// Takes the latest complete delivery, or returns null without waiting.
    public synchronized @Nullable SceneDelta poll() {
        if (pending == null) return null;
        var result = pending.withReliableRecords(records.records());
        records.close();
        records = new ReliableBacklog();
        pending = null;
        return result;
    }

    /// Revokes leases for the previous view. The next publication starts with a full snapshot
    /// and may restart frame numbering. Undelivered session records accompany that snapshot.
    public synchronized void resetViewGeneration(long newViewGeneration) {
        if (newViewGeneration < 0) throw new IllegalArgumentException("Negative generation");
        if (!disconnected) retireView();
        viewGeneration = newViewGeneration;
        disconnected = false;
    }

    /// Ends the visual stream while keeping session-level records.
    private void retireView() {
        if (tracker != null) tracker.disconnectConsumer(consumerId);
        pending = null;
        latest = null;
    }

    /// Ends the session and revokes all leases without bypassing outstanding device fences.
    public synchronized void disconnect() {
        if (disconnected) return;
        disconnected = true;
        retireView();
        var retired = records;
        records = new ReliableBacklog();
        retired.close();
    }

    /// Disconnects the consumer and closes any overflow storage.
    @Override
    public void close() {
        disconnect();
    }

    /// Retained queue charge in bytes, excluding the shared latest scene and file contents.
    public synchronized long bufferedBytes() {
        return records.bytes() + (pending == null ? 0 : pending.estimatedBytes());
    }

    /// Lifetime total of skipped intermediate publications.
    public synchronized long coalescedFrameCount() {
        return coalesced;
    }

    /// Lifetime total of budget-driven snapshot fallbacks.
    public synchronized long snapshotFallbackCount() {
        return fallbacks;
    }

    /// Whether a delivery is waiting for the receiver.
    public synchronized boolean hasPending() {
        return pending != null;
    }
}
