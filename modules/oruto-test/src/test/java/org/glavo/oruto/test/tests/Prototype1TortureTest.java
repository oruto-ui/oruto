package org.glavo.oruto.test.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.KeyedEachWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.CallerRole;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticNode;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.GoldenAssert;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.test.tests.RenderFixtures.Outline;
import org.glavo.oruto.test.tests.RenderFixtures.Spinner;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the whole prototype with an active clock and a bounded live working set.
@NotNullByDefault
final class Prototype1TortureTest {
    /// Stable row identity with a replaceable payload.
    @NotNullByDefault
    private record Item(int key, int height) {}

    /// Each old listener would add an extra observation on the next pulse.
    @NotNullByDefault
    private static final class Observers {
        /// External event source shared across all mounts.
        private final IntSignal pulse = Signal.ofInt(0);
        /// Effect executions including initial delivery.
        private int observations;
        /// Mounted scopes.
        private int live;
        /// Most recent action payload.
        private int selected = -1;

        /// Builds an independently tracked leaf that reads the latest item on activation.
        Widget leaf(ReadableSignal<Item> item, ReadableIntSignal index) {
            /// One independently disposable subscription per list item.
            @NotNullByDefault
            final class Leaf extends Component {
                /// Releases subscriptions with the mount.
                @Override
                protected Widget build(BuildContext cx) {
                    live++;
                    cx.scope().onDispose(() -> live--);
                    cx.scope().effect(() -> {
                        index.get();
                        item.get();
                        pulse.get();
                        observations++;
                    });
                    Item initial = item.peek();
                    return Button.of("Row " + initial.key(), () -> selected = item.peek().height())
                            .testTag("row-" + initial.key()).fixedSize(260, initial.height());
                }
            }
            return new Leaf();
        }

        /// Requires exactly one effect per active mount.
        void verify(HeadlessTestPlatform host, int count) {
            assertEquals(count, live);
            int before = observations;
            pulse.inc();
            host.commit();
            assertEquals(count, observations - before);
        }
    }

    /// Finds a thumb without deriving any coordinates from the skin.
    private static SemanticNode thumb(HeadlessTestPlatform host, PartId id) {
        var nodes = host.findAll(node -> node.partId() == id && node.role() == SemanticRole.SLIDER);
        assertEquals(1, nodes.size());
        return nodes.getFirst();
    }

    /// Verifies simultaneous semantic interaction, virtualization, and animation.
    @Test
    void prototype() {
        var keyed = new Observers();
        var rows = new Observers();
        try (var host = HeadlessTestPlatform.create(new Size(400, 440), 1.25f, Color.TRANSPARENT)) {
            var spinner = new Spinner(host.runtime());
            IntSignal clicks = Signal.ofInt(0);
            var input = TextInput.of("");
            var password = TextInput.of("").passwordMode(true);
            var data = Signal.of(List.of(new Item(-1, 25)));
            var items = Signal.of(IntStream.range(0, 100_000).mapToObj(i -> new Item(i, 28 + i % 5)).toList());
            var list = new VirtualListWidget<>(items, Item::key, rows::leaf, 30, 32, 32, AnchorGravity.START);
            var root = ColumnWidget.create().gap(4).children(spinner.button,
                    Button.of("Run", clicks::inc).testTag("run"),
                    RangeSlider.of(0, 100, 1, 20, 80).testTag("range"),
                    input.testTag("input"), password.testTag("password"),
                    KeyedEachWidget.of(data, Item::key, keyed::leaf), list.testTag("list").fixedSize(300, 160));
            host.mount(root, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            host.runtime().addTicker(spinner.button.mountScope(), spinner);
            long version = host.runtime().commitVersion() + 1;
            var frame = host.awaitCommit(version, Duration.ofMillis(100));
            assertEquals(version, frame.commitVersion());
            assertSame(frame, host.awaitCommit(version, Duration.ZERO));
            assertEquals(1, spinner.ticks);
            assertEquals(16_000_000L, host.nowNanos());
            assertTrue(host.runtime().hasPendingWork());

            assertEquals(host.requireByTestTag("run"), host.findByRoleAndName(SemanticRole.BUTTON, "Run"));
            host.click(host.requireByTestTag("run"));
            assertEquals(1, clicks.get());
            assertEquals(ActionDispatchStatus.DENIED_PERMISSION, host.performAction(host.requireByTestTag("run"),
                    SemanticAction.CLICK, null, CallerRole.READ_ONLY_VIEWER));
            host.performAction(thumb(host, RangeSlider.LOWER_THUMB), SemanticAction.INCREMENT);
            host.performAction(thumb(host, RangeSlider.UPPER_THUMB), SemanticAction.SET_VALUE, 67);
            assertEquals(21.0, thumb(host, RangeSlider.LOWER_THUMB).valueNow());
            assertEquals(67.0, thumb(host, RangeSlider.UPPER_THUMB).valueNow());
            Rect lower = thumb(host, RangeSlider.LOWER_THUMB).bounds();
            Rect upper = thumb(host, RangeSlider.UPPER_THUMB).bounds();
            host.movePointer(lower.centerX(), lower.centerY(), PointerKind.PEN);
            host.drag(lower.centerX(), lower.centerY(), upper.centerX(), upper.centerY(), 5, PointerKind.TOUCH);
            assertEquals(67.0, thumb(host, RangeSlider.LOWER_THUMB).valueNow());
            host.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals(66.0, thumb(host, RangeSlider.LOWER_THUMB).valueNow());
            host.click(host.requireByTestTag("input"));
            assertEquals(EditApplyResult.APPLIED, host.applyTextEdit(input,
                    new TextEditTransaction(input.sessionId(), input.editRevision(), 1, 0, 0, "hello", "", 5, 5)));
            assertEquals("hello", host.requireByTestTag("input").value());
            host.performAction(host.requireByTestTag("password"), SemanticAction.SET_TEXT, "secret");
            assertEquals("secret", password.text());
            var masked = host.requireByTestTag("password");
            assertTrue(masked.hasFlag(SemanticFlag.PASSWORD));
            assertNull(masked.value());
            assertTrue(host.findAll(node -> node.toString().contains("secret")).isEmpty());

            var first = host.requireByTestTag("row--1");
            data.set(List.of(new Item(-1, 30)));
            host.commit();
            assertEquals(first.mountId(), host.requireByTestTag("row--1").mountId());
            host.performAction(first, SemanticAction.CLICK);
            assertEquals(30, keyed.selected);
            keyed.verify(host, 1);
            data.set(List.of());
            host.commit();
            keyed.verify(host, 0);

            var old = host.requireByTestTag("row-0");
            assertEquals(ActionDispatchStatus.EXECUTED,
                    host.performAction(host.requireByTestTag("list"), SemanticAction.REALIZE_ITEM, 50_000));
            host.click(host.requireByTestTag("row-50000"));
            assertEquals(28, rows.selected);
            assertEquals(ActionDispatchStatus.REJECTED_STALE_TARGET, host.performAction(old, SemanticAction.CLICK));
            assertTrue(list.children().size() < 30);
            rows.verify(host, list.children().size());
            host.advanceTime(Duration.ofMillis(64));
            golden(host);
        }
        assertEquals(0, rows.live);
        assertEquals(0, keyed.live);
    }

    /// Compares the CPU frame to its lossless interchange representation.
    private static void golden(HeadlessTestPlatform host) {
        var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, (id, glyph, size, sink) ->
                TestFonts.face().emitOutline(glyph, size, true, new Outline(sink)));
        try (var pixels = host.renderPixels(resources);
             var decoded = ImageCodecRegistry.createDefault().decode(MemorySegment.ofArray(host.renderPNG(resources)))) {
            GoldenAssert.assertPixelBufferEquals(pixels, decoded, 0);
            long painted = 0;
            for (int y = 0; y < pixels.height(); y++) {
                for (int x = 0; x < pixels.width(); x++) {
                    if (pixels.segment().get(ValueLayout.JAVA_BYTE, pixels.rowOffset(y) + 4L * x + 3) != 0) painted++;
                }
            }
            assertTrue(painted > 1000 && painted < (long) pixels.width() * pixels.height());
        }
    }

    /// Compares channels across row strides, padding, native byte order, and allocation kinds.
    @Test
    void goldenTolerance() {
        for (var format : PixelFormat.values()) {
            int stride = format.bytesPerPixel() + 3;
            try (var a = PixelBuffer.allocateHeap(1, 2, format, AlphaMode.OPAQUE, ColorSpace.SRGB);
                 var b = PixelBuffer.allocateOffHeap(1, 2, stride, format, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
                b.segment().set(ValueLayout.JAVA_BYTE, stride - 1, (byte) 123);
                GoldenAssert.assertPixelBufferEquals(a, b, 0);
                if (format.bytesPerPixel() > 4) {
                    a.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, a.rowOffset(1), (short) 255);
                    b.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, b.rowOffset(1), (short) 256);
                } else {
                    b.segment().set(ValueLayout.JAVA_BYTE, b.rowOffset(1), (byte) 1);
                }
                GoldenAssert.assertPixelBufferEquals(a, b, 1);
                assertThrows(AssertionError.class, () -> GoldenAssert.assertPixelBufferEquals(a, b, 0));
            }
        }
        try (var a = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA16_FLOAT, AlphaMode.OPAQUE, ColorSpace.SRGB);
             var b = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA16_FLOAT, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            a.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, 0, (short) 0x7e00);
            b.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, 0, (short) 0x7e00);
            assertThrows(AssertionError.class, () -> GoldenAssert.assertPixelBufferEquals(a, b, 0));
            b.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, 0, (short) 0x7c00);
            assertThrows(AssertionError.class, () -> GoldenAssert.assertPixelBufferEquals(a, b, 1));
        }
    }

    /// A stalled publication exposes the writer state at the virtual deadline.
    @Test
    void idleTimeout() {
        try (var host = HeadlessTestPlatform.create(new Size(10, 10), 1, Color.BLACK)) {
            host.mount(BoxWidget.create());
            var failure = assertThrows(AssertionError.class,
                    () -> host.awaitCommit(host.runtime().commitVersion() + 1, Duration.ofMillis(64)));
            assertEquals(64_000_000L, host.nowNanos());
            for (var field : List.of("currentCommitVersion", "pendingDirtyMask", "activeTickers", "lastFailure")) {
                assertTrue(failure.getMessage().contains(field));
            }
        }
    }
}
