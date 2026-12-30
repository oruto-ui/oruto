package org.glavo.oruto.test.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.sync.SceneDelta;
import org.glavo.oruto.scene.sync.SceneDeltaEngine;
import org.glavo.oruto.scene.sync.SlowConsumerChannel;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.resource.*;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.ReliableRecordKind;
import org.glavo.oruto.spi.session.SyncDeliveryMode;
import org.glavo.oruto.test.GoldenAssert;
import org.glavo.oruto.test.HeadlessTestPlatform;
import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Simulates independent presentation and logical clocks without wall-clock waits.
@NotNullByDefault
final class Prototype3SimulatorTest {
    /// Immediate local renderer.
    private static final ConsumerId LOCAL = new ConsumerId(1);
    /// Deferred local renderer.
    private static final ConsumerId DEFERRED = new ConsumerId(2);
    /// Bandwidth-constrained viewer.
    private static final ConsumerId REMOTE = new ConsumerId(3);
    /// Primary queue before device loss.
    private static final QueueKey GPU = new QueueKey(1, 0);
    /// Shared test viewport.
    private static final Size SIZE = new Size(160, 160);

    /// Requires a published scene.
    private static Scene scene(HeadlessTestPlatform host) {
        return Objects.requireNonNull(host.runtime().lastScene());
    }

    /// Requires a pending delivery.
    private static SceneDelta take(SlowConsumerChannel channel) {
        return Objects.requireNonNull(channel.poll());
    }

    /// A solid, resource-dependent texel, scaled by the image widget.
    private static SceneImageView image(ImageResourceId id) {
        byte[] texel = {(byte) id.value(), 60, (byte) 232, -1};
        return new SceneImageView(MemorySegment.ofArray(texel), 1, 1, 4, ScenePixelFormat.RGBA8_UNORM,
                SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
    }

    /// Renders reconstructed snapshots through the CPU backend using in-memory font data.
    private static PixelBuffer draw(Scene scene, SceneRenderResources resources) {
        var pixels = PixelBuffer.allocateHeap(160, 160, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        var target = CPURenderTarget.of(pixels.segment(), 160, 160, pixels.strideBytes(),
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        new CPURenderer().render(scene, target, resources);
        return pixels;
    }

    /// Publishes and consumes a common starting version before the stall.
    private static void start(SlowConsumerChannel channel, ConsumerId id, Scene initial,
                              ResourceLifecycleTracker tracker) {
        channel.publish(initial, List.of());
        var first = take(channel);
        assertEquals(SyncDeliveryMode.FULL_SNAPSHOT, first.deliveryMode());
        assertSame(initial, first.fullSnapshot());
        tracker.markFrameAborted(id, initial.commitVersion());
    }

    /// Sixty changing publications in exactly half a second must converge pixel for pixel.
    @Test
    void stalledConsumersConverge() {
        var tracker = new ResourceLifecycleTracker();
        int[] releases = new int[62];
        try (var host = HeadlessTestPlatform.create(SIZE, 1, Color.TRANSPARENT);
             var fast = new SlowConsumerChannel(LOCAL, 1, 1 << 20, tracker);
             var slow = new SlowConsumerChannel(DEFERRED, 1, 1 << 20, tracker);
             var small = new SlowConsumerChannel(REMOTE, 1, 64, tracker)) {
            var frame = Signal.ofInt(0);
            var icon = Signal.of(new ImageResourceId(1));
            var card = BoxWidget.create().size(110, 28).clipContent(true)
                    .style(s -> s.rounded(5).bind(StyleKey.BACKGROUND,
                            () -> Brush.solid(Color.srgb8(frame.get() * 4, 30, 90, 255))))
                    .child(TextWidget.bind(() -> "Frame " + frame.get()));
            var list = new VirtualListWidget<>(Signal.of(IntStream.range(0, 300).boxed().toList()), i -> i,
                    (row, index) -> TextWidget.bind(() -> "Row " + row.get()).fixedSize(120, 20),
                    20, 10, 10, AnchorGravity.START);
            var root = ColumnWidget.create().children(card,
                    ShowWidget.when(() -> frame.get() % 3 == 0,
                            () -> BoxWidget.create().size(100, 12).style(s -> s.bg(Color.WHITE))),
                    SwitchWidget.of(icon, id -> ImageWidget.of(id, new Size(16, 16))),
                    list.fixedSize(120, 80));
            host.mount(root, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            Scene initial = scene(host);
            assertEquals(1, initial.fontDependencies().size());
            tracker.registerBorrowed(ResourceKey.of(initial.fontDependencies().iterator().next()), () -> releases[0]++);
            tracker.registerOwned(ResourceKey.of(icon.get()), () -> releases[1]++);
            start(fast, LOCAL, initial, tracker);
            start(slow, DEFERRED, initial, tracker);
            start(small, REMOTE, initial, tracker);
            Scene immediate = initial;
            var log = new ArrayList<ReliableRecord>();
            for (int i = 1; i <= 60; i++) {
                int sample = i;
                var image = new ImageResourceId(i + 1);
                tracker.registerOwned(ResourceKey.of(image), () -> releases[sample + 1]++);
                frame.set(i);
                icon.set(image);
                list.scrollTo(i * 5.25);
                host.advanceTime(Duration.ofNanos(i * 500_000_000L / 60 - host.nowNanos()));
                var current = scene(host);
                long version = current.commitVersion();
                assertEquals(initial.commitVersion() + i, version);
                assertEquals(Set.of(image), current.imageDependencies());
                var batch = List.of(new ReliableRecord(2L * i, ReliableRecordKind.IME_ACK, version, null, "edit"),
                        new ReliableRecord(2L * i + 1, ReliableRecordKind.SEMANTIC_ANNOUNCEMENT, version,
                                ResourceKey.of(image), "Frame " + i));
                log.addAll(batch);
                fast.publish(current, batch);
                slow.publish(current, batch);
                small.publish(current, batch);
                var delta = take(fast);
                assertEquals(SyncDeliveryMode.INCREMENTAL_DELTA, delta.deliveryMode());
                assertEquals(batch, delta.reliableRecords());
                immediate = SceneDeltaEngine.apply(immediate, delta);
                assertEquals(current.root(), immediate.root());
                tracker.markFrameSubmitted(LOCAL, version, GPU, version);
                tracker.markFramePresented(LOCAL, version);
                tracker.signalQueueFence(GPU, version);
                assertTrue(small.bufferedBytes() <= 64);
                assertEquals(1, tracker.collectReclaimable());
                assertEquals(1, releases[i]);
                assertEquals(0, releases[i + 1]);
                assertEquals(0, releases[0]);
                if (i > 1) {
                    assertEquals(FrameExecutionState.SUPERSEDED, tracker.frameState(DEFERRED, version - 1));
                    assertEquals(FrameExecutionState.SUPERSEDED, tracker.frameState(REMOTE, version - 1));
                }
            }
            assertEquals(500_000_000L, host.nowNanos());
            assertEquals(59, slow.coalescedFrameCount());
            assertEquals(1, small.snapshotFallbackCount());
            var merged = take(slow);
            var replacement = take(small);
            assertEquals(SyncDeliveryMode.COALESCED_DELTA, merged.deliveryMode());
            assertEquals(SyncDeliveryMode.FULL_SNAPSHOT, replacement.deliveryMode());
            assertEquals(log, merged.reliableRecords());
            assertEquals(log, replacement.reliableRecords());
            var resources = new SceneRenderResources(Prototype3SimulatorTest::image, (id, glyph, size, sink) ->
                    TestFonts.face().emitOutline(glyph, size, true, new RenderFixtures.Outline(sink)));
            try (var expected = host.renderPixels(resources);
                 var a = draw(immediate, resources);
                 var b = draw(SceneDeltaEngine.apply(initial, merged), resources);
                 var c = draw(SceneDeltaEngine.apply(initial, replacement), resources)) {
                assertTrue(expected.segment().mismatch(MemorySegment.ofArray(new byte[160 * 160 * 4])) >= 0);
                GoldenAssert.assertPixelBufferEquals(expected, a, 0);
                GoldenAssert.assertPixelBufferEquals(a, b, 0);
                GoldenAssert.assertPixelBufferEquals(a, c, 0);
            }
        }
        assertEquals(2, tracker.collectReclaimable());
        assertEquals(0, tracker.collectReclaimable());
        for (int released : releases) assertEquals(1, released);
    }

    /// Retires real projected images and a shared font across a disconnect and device rebuild.
    @Test
    void deviceLossDuringRemoteDisconnect() {
        var tracker = new ResourceLifecycleTracker();
        var nextDevice = new QueueKey(2, 0);
        var counts = new HashMap<ResourceKey, Integer>();
        try (var host = HeadlessTestPlatform.create(SIZE, 1, Color.WHITE);
             var local = new SlowConsumerChannel(LOCAL, 1, 4096, tracker);
             var viewer = new SlowConsumerChannel(REMOTE, 1, 4096, tracker)) {
            var image = Signal.of(new ImageResourceId(1));
            host.mount(ColumnWidget.create().children(TextWidget.of("Video"),
                    SwitchWidget.of(image, id -> ImageWidget.of(id, new Size(8, 8)))),
                    Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            Set<ResourceKey> pinned = Set.of();
            for (int i = 1; i <= 12; i++) {
                image.set(new ImageResourceId(i));
                host.commit();
                var current = scene(host);
                var keys = new HashSet<ResourceKey>();
                current.imageDependencies().forEach(id -> keys.add(ResourceKey.of(id)));
                current.fontDependencies().forEach(id -> keys.add(ResourceKey.of(id)));
                assertEquals(2, keys.size());
                for (var key : keys) {
                    if (counts.putIfAbsent(key, 0) != null) continue;
                    Runnable release = () -> counts.merge(key, 1, Integer::sum);
                    if (key.kind() == ResourceKind.FONT) tracker.registerBorrowed(key, release);
                    else tracker.registerOwned(key, release);
                }
                tracker.replaceScenePins(pinned, keys);
                pinned = keys;
                local.publish(current, List.of());
                long version = take(local).targetVersion();
                tracker.markFrameSubmitted(LOCAL, version, i <= 6 ? GPU : nextDevice, i);
                tracker.markFramePresented(LOCAL, version);
                if (i <= 6) {
                    viewer.publish(current, List.of());
                    take(viewer);
                }
                assertEquals(0, tracker.collectReclaimable());
                if (i == 7) {
                    tracker.invalidateDevice(1);
                    assertEquals(0, tracker.collectReclaimable());
                    viewer.disconnect();
                    assertEquals(6, tracker.collectReclaimable());
                    assertEquals(2, tracker.activeResourceCount());
                }
            }
            tracker.replaceScenePins(pinned, Set.of());
            tracker.signalQueueFence(GPU, 100);
            assertEquals(0, tracker.collectReclaimable());
            tracker.signalQueueFence(nextDevice, 11);
            assertEquals(5, tracker.collectReclaimable());
            assertEquals(2, tracker.pendingReclamationCount());
            tracker.signalQueueFence(nextDevice, 12);
            assertEquals(2, tracker.collectReclaimable());
        }
        assertEquals(0, tracker.activeResourceCount());
        assertEquals(13, tracker.totalReclaimedCount());
        assertEquals(0, tracker.collectReclaimable());
        assertTrue(counts.values().stream().allMatch(n -> n == 1));
    }

    /// Reuses the same visible coordinate across two scroll epochs and two live mounts.
    @Test
    void predictedScrollCannotActivateReplacement() {
        try (var host = HeadlessTestPlatform.create(new Size(120, 80), 1, Color.WHITE)) {
            var clicks = Signal.ofInt(0);
            var scroll = ScrollViewWidget.of(ColumnWidget.create().children(
                    Button.of("A", clicks::inc).testTag("a").fixedSize(120, 40),
                    Button.of("B", clicks::inc).testTag("b").fixedSize(120, 40),
                    Button.of("C", clicks::inc).testTag("c").fixedSize(120, 40)));
            host.mount(scroll);
            scroll.scrollTo(0, 40);
            host.commit();
            var ui = host.runtime();
            var before = host.requireByTestTag("b").bounds();
            long epoch = ui.scrollEpoch();
            assertTrue(epoch > 0);
            var down = new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN, before.centerX(), before.centerY(),
                    host.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()).withPredictedScrollEpoch(epoch);
            var up = new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP, before.centerX(), before.centerY(),
                    host.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()).withPredictedScrollEpoch(epoch);
            scroll.scrollBy(0, 40);
            host.commit();
            assertEquals(epoch + 1, ui.scrollEpoch());
            assertEquals(before, host.requireByTestTag("c").bounds());
            assertFalse(ui.inputDispatcher().dispatch(down));
            assertFalse(ui.inputDispatcher().dispatch(up));
            assertEquals(0, clicks.get());
            host.click(host.requireByTestTag("c"));
            assertEquals(1, clicks.get());
        }
    }

    /// An unconsumed mailbox and a perpetually active animation cannot gate action completion.
    @Test
    void awaitCommitWithoutPresentation() {
        try (var host = HeadlessTestPlatform.create(SIZE, 1, Color.WHITE);
             var channel = new SlowConsumerChannel(REMOTE, 1, 1 << 20, null)) {
            var spinner = new RenderFixtures.Spinner(host.runtime());
            var count = Signal.ofInt(0);
            host.mount(ColumnWidget.create().children(spinner.button,
                    Button.of("Click", count::inc).testTag("action"),
                    TextWidget.bind(() -> "Clicks " + count.get())),
                    Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            var ui = host.runtime();
            ui.addTicker(spinner.button.mountScope(), spinner);
            channel.publish(scene(host), List.of());
            take(channel);
            for (int i = 1; i <= 60; i++) {
                host.advanceTime(Duration.ofNanos(i * 500_000_000L / 60 - host.nowNanos()));
                channel.publish(scene(host), List.of());
            }
            assertEquals(59, channel.coalescedFrameCount());
            assertEquals(60, spinner.ticks);
            long before = ui.commitVersion();
            var bounds = host.requireByTestTag("action").bounds();
            ui.runEventBatch(() -> {
                for (var action : List.of(PointerAction.DOWN, PointerAction.UP)) {
                    assertTrue(ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action,
                            bounds.centerX(), bounds.centerY(), host.nowNanos(), ui.surfaceGeneration(), before)));
                }
            });
            assertEquals(1, count.get());
            assertEquals(500_000_000L, host.nowNanos());
            var clicked = host.awaitCommit(before + 1, Duration.ofSeconds(1));
            assertEquals(before + 1, clicked.commitVersion());
            assertEquals(516_000_000L, host.nowNanos());
            assertEquals(61, spinner.ticks);
            channel.publish(scene(host), List.of());
            assertSame(clicked, host.awaitCommit(clicked.commitVersion(), Duration.ZERO));
            assertTrue(ui.hasPendingWork());
            assertTrue(channel.hasPending());
        }
    }
}
