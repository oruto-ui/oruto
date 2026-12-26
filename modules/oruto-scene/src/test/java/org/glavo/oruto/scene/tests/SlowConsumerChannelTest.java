package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.sync.SceneDeltaEngine;
import org.glavo.oruto.scene.sync.SlowConsumerChannel;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.spi.resource.ConsumerId;
import org.glavo.oruto.spi.resource.FrameExecutionState;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.ReliableRecordKind;
import org.glavo.oruto.spi.session.SyncDeliveryMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Budget, delivery and failure boundaries of one slow session.
@NotNullByDefault
final class SlowConsumerChannelTest {
    /// Consumer with a dedicated lease namespace.
    private static final ConsumerId ID = new ConsumerId(4);

    /// The first n nodes survive the next insertion.
    private static Scene scene(int n) {
        var children = new ArrayList<SceneNode>();
        for (int i = 1; i <= n; i++) {
            var image = new ImageResourceId(i);
            var tape = DisplayList.record(c -> c.drawImage(image, new Rect(0, 0, 4, 4)));
            children.add(new DisplayListNode(i, new Point(i, 0), tape));
        }
        return Scene.of(n, new Size(256, 64), 1, Color.WHITE, new GroupNode(0, children));
    }

    /// A growing patch exceeds the bound even when every individual insertion fits.
    @Test
    void compactOnOverflow() {
        var initial = scene(0);
        try (var channel = new SlowConsumerChannel(ID, 2, 1024, null)) {
            assertNull(channel.poll());
            channel.publish(initial, List.of());
            assertSame(initial, Objects.requireNonNull(channel.poll()).fullSnapshot());
            channel.publish(scene(1), List.of());
            assertTrue(channel.bufferedBytes() > 0 && channel.bufferedBytes() < 1024);
            assertEquals(0, channel.snapshotFallbackCount());
            Scene target = initial;
            for (int i = 2; i <= 100; i++) {
                target = scene(i);
                channel.publish(target, List.of());
                assertTrue(channel.bufferedBytes() <= 1024);
            }
            assertTrue(channel.hasPending());
            assertEquals(99, channel.coalescedFrameCount());
            assertEquals(1, channel.snapshotFallbackCount());
            var recovery = Objects.requireNonNull(channel.poll());
            assertEquals(SyncDeliveryMode.FULL_SNAPSHOT, recovery.deliveryMode());
            assertSame(target, SceneDeltaEngine.apply(initial, recovery));
            assertFalse(channel.hasPending());
            assertEquals(0, channel.bufferedBytes());
            assertNull(channel.poll());
        }
    }

    /// A failed lease acquisition cannot expose staged record bytes or retire the previous frame.
    @Test
    void reliableOverflowAndRetry() {
        var tracker = new ResourceLifecycleTracker();
        var key = ResourceKey.of(new ImageResourceId(2));
        tracker.registerBorrowed(key, () -> {});
        assertEquals(1, tracker.collectReclaimable());
        var a = new ReliableRecord(1, ReliableRecordKind.IME_ACK, 1, null, null);
        var b = new ReliableRecord(2, ReliableRecordKind.RESOURCE_RELEASE, 2, key, "x".repeat(80_000));
        var c = new ReliableRecord(3, ReliableRecordKind.SESSION_CONTROL, 3, null, "\uD800\u0000");
        try (var channel = new SlowConsumerChannel(ID, 3, 256, tracker)) {
            channel.publish(scene(1), List.of(a));
            assertTrue(channel.bufferedBytes() > 0);
            assertThrows(IllegalStateException.class, () -> channel.publish(scene(2), List.of(b, b)));
            assertEquals(FrameExecutionState.APPLIED, tracker.frameState(ID, 1));
            tracker.registerOwned(key, () -> {});
            channel.publish(scene(2), List.of(b));
            channel.publish(scene(3), List.of(c));
            assertTrue(channel.bufferedBytes() <= 256);
            assertEquals(0, tracker.collectReclaimable());
            var delivery = Objects.requireNonNull(channel.poll());
            assertEquals(List.of(a, b, c), delivery.reliableRecords());
            assertEquals(3, delivery.targetVersion());
            assertThrows(IllegalArgumentException.class, () -> channel.publish(scene(3), List.of(c)));
            assertNull(channel.poll());
        }
        assertEquals(1, tracker.collectReclaimable());
    }

    /// Both in-flight and queued leases end at the view boundary.
    @Test
    void resetAndDisconnect() {
        var tracker = new ResourceLifecycleTracker();
        try (var channel = new SlowConsumerChannel(ID, 4, 4096, tracker)) {
            channel.publish(scene(1), List.of());
            assertNotNull(channel.poll());
            var release = new ReliableRecord(8, ReliableRecordKind.RESOURCE_RELEASE, 2,
                    ResourceKey.of(new ImageResourceId(2)), null);
            channel.publish(scene(2), List.of(release));
            channel.resetViewGeneration(5);
            assertNull(channel.poll());
            assertEquals(FrameExecutionState.ABORTED, tracker.frameState(ID, 1));
            assertEquals(FrameExecutionState.ABORTED, tracker.frameState(ID, 2));
            channel.publish(scene(1), List.of());
            var first = Objects.requireNonNull(channel.poll());
            assertEquals(5, first.viewGeneration());
            assertEquals(List.of(release), first.reliableRecords());
            assertEquals(SyncDeliveryMode.FULL_SNAPSHOT, first.deliveryMode());
            channel.disconnect();
            assertEquals(FrameExecutionState.ABORTED, tracker.frameState(ID, 1));
            assertThrows(IllegalStateException.class, () -> channel.publish(scene(2), List.of()));
        }
    }
}
