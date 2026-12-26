package org.glavo.oruto.scene.sync;

import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.SyncDeliveryMode;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// An immutable visual update and the ordered control records that accompany it.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SceneDelta {
    /// Identity of the synchronized view.
    private final long viewGeneration;
    /// Required starting version for incremental delivery.
    private final long baseVersion;
    /// Commit produced by successful application.
    private final long targetVersion;
    /// Delivery strategy for the visual data.
    private final SyncDeliveryMode deliveryMode;
    /// Shared replacement scene for full recovery.
    private final @Nullable Scene fullSnapshot;
    /// Independent shallow edits.
    private final @Unmodifiable List<ScenePatchOp> operations;
    /// Non-droppable records in publication order.
    private final @Unmodifiable List<ReliableRecord> reliableRecords;
    /// Approximate incremental patch storage.
    private final long estimatedBytes;

    /// Freezes a generated patch or shared snapshot.
    SceneDelta(long viewGeneration, long baseVersion, long targetVersion, SyncDeliveryMode deliveryMode,
               @Nullable Scene fullSnapshot, List<ScenePatchOp> operations, List<ReliableRecord> reliableRecords) {
        this.viewGeneration = viewGeneration;
        this.baseVersion = baseVersion;
        this.targetVersion = targetVersion;
        this.deliveryMode = deliveryMode;
        this.fullSnapshot = fullSnapshot;
        this.operations = List.copyOf(operations);
        this.reliableRecords = List.copyOf(reliableRecords);
        long bytes = 0;
        for (var op : this.operations) {
            bytes += 64;
            if (op instanceof ScenePatchOp.EditNode edit) {
                bytes += estimate(edit.before()) + estimate(edit.after());
            } else if (op instanceof ScenePatchOp.UpdateCompositionTracks tracks) {
                bytes += 8L * (tracks.before().size() + tracks.after().size());
            }
        }
        estimatedBytes = bytes;
    }

    /// Counts descriptor storage including immediate child references.
    private static long estimate(ScenePatchOp.@Nullable NodeData data) {
        return switch (data) {
            case null -> 0;
            case ScenePatchOp.Group group -> 64L + 32L * group.children().size();
            default -> 64L;
        };
    }

    /// Attaches separately buffered control records at delivery.
    SceneDelta withReliableRecords(List<ReliableRecord> records) {
        return new SceneDelta(viewGeneration, baseVersion, targetVersion, deliveryMode, fullSnapshot, operations, records);
    }

    /// View to which all operations belong.
    public long viewGeneration() {
        return viewGeneration;
    }

    /// Starting commit version, informational for a full snapshot.
    public long baseVersion() {
        return baseVersion;
    }

    /// Commit version after applying this update.
    public long targetVersion() {
        return targetVersion;
    }

    /// How the visual update should be consumed.
    public SyncDeliveryMode deliveryMode() {
        return deliveryMode;
    }

    /// Replacement scene, present only for full snapshot delivery.
    public @Nullable Scene fullSnapshot() {
        return fullSnapshot;
    }

    /// Minimal net edits relative to the base.
    public @Unmodifiable List<ScenePatchOp> operations() {
        return operations;
    }

    /// Control messages in publication order, including skipped visual frames.
    public @Unmodifiable List<ReliableRecord> reliableRecords() {
        return reliableRecords;
    }

    /// Estimated bytes of disposable patch data, excluding shared scenes, immutable
    /// drawing payloads and the separately budgeted reliable stream.
    public long estimatedBytes() {
        return estimatedBytes;
    }
}
