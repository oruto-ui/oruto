package org.glavo.oruto.core.tests;

import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.DragDeltaEvent;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.interaction.DragInteraction;
import org.glavo.oruto.core.interaction.Interaction;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RotatedBoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ViewboxStretch;
import org.glavo.oruto.core.widgets.ViewboxStretchDirection;
import org.glavo.oruto.core.widgets.ViewboxWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests read-only post-route event observers, {@code StyleKey.TRANSFORM_ORIGIN},
/// {@link ViewboxWidget}, {@link RotatedBoxWidget}, and {@code WidgetDirectives.dragDelta}.
@NotNullByDefault
final class ObservedEventsAndPrimitivesTest {
    /// Fixed-size leaf recording how many times {@link #measure} was invoked.
    @NotNullByDefault
    private static final class CountingBox extends Widget {
        /// Desired width.
        private final float width;
        /// Desired height.
        private final float height;
        /// Number of {@link #measure} calls executed.
        int measureCount;

        /// Creates a counting box with the given natural dimensions.
        CountingBox(float width, float height) {
            this.width = width;
            this.height = height;
        }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            measureCount++;
            var sz = constraints.constrain(new Size(width, height));
            return LayoutMetrics.of(sz.width(), sz.height());
        }

        @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            return switch (kind) {
                case MIN_INLINE, MAX_INLINE -> width;
                case MIN_BLOCK, MAX_BLOCK -> height;
            };
        }
    }

    /// Reads an unsigned RGBA channel from a straight-alpha buffer.
    private static int channel(PixelBuffer pixels, int x, int y, int component) {
        return pixels.segment().get(ValueLayout.JAVA_BYTE, pixels.rowOffset(y) + 4L * x + component) & 255;
    }

    /// Observed pointer, key, and navigation listeners fire after stopPropagation and prohibit mutations.
    @Test void observedEventsFireAfterStopPropagationAndRejectMutations() {
        var child = BoxWidget.create().size(60f, 40f);
        child.focusable(true);
        child.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) {
                cx.stopPropagation();
                cx.preventDefault();
            }
        });
        child.onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == KeyAction.DOWN) {
                cx.stopPropagation();
                cx.preventDefault();
            }
        });
        child.onNavigation(EventPhase.AT_TARGET, cx -> {
            cx.stopPropagation();
            cx.preventDefault();
        });

        var bubbleSeen = new AtomicBoolean();
        var pointerObserved = new AtomicBoolean();
        var keyObserved = new AtomicBoolean();
        var navObserved = new AtomicBoolean();

        var root = BoxWidget.create().size(120f, 80f).child(child);
        root.onPointer(EventPhase.BUBBLING, _ -> bubbleSeen.set(true));
        root.onPointerObserved(cx -> {
            assertTrue(cx.isObserving());
            assertTrue(cx.isPropagationStopped());
            assertTrue(cx.isDefaultPrevented());
            assertThrows(IllegalStateException.class, cx::stopPropagation);
            assertThrows(IllegalStateException.class, cx::preventDefault);
            assertThrows(IllegalStateException.class, () -> cx.consumeScrollDelta(1, 0));
            pointerObserved.set(true);
        });
        root.onKeyObserved(cx -> {
            assertTrue(cx.isObserving());
            assertTrue(cx.isPropagationStopped());
            assertTrue(cx.isDefaultPrevented());
            assertThrows(IllegalStateException.class, cx::stopPropagation);
            assertThrows(IllegalStateException.class, cx::preventDefault);
            keyObserved.set(true);
        });
        root.onNavigationObserved(cx -> {
            assertTrue(cx.isObserving());
            assertTrue(cx.isPropagationStopped());
            assertTrue(cx.isDefaultPrevented());
            assertThrows(IllegalStateException.class, cx::stopPropagation);
            assertThrows(IllegalStateException.class, cx::preventDefault);
            navObserved.set(true);
        });

        try (var host = HeadlessTestPlatform.create(new Size(200f, 120f), 1f, Color.WHITE)) {
            host.mount(root);
            var ui = host.runtime();
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(child), FocusOrigin.KEYBOARD));

            var bounds = Objects.requireNonNull(ui.lastHitTestSnapshot().entry(child, null)).worldBounds();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    bounds.centerX(), bounds.centerY(), 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertFalse(bubbleSeen.get());
            assertTrue(pointerObserved.get());

            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.A,
                    LogicalKey.of('a'), null, false, "a", 0, 2_000_000L));
            assertTrue(keyObserved.get());

            ui.inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.CONFIRM, false, 1L, 3_000_000L));
            assertTrue(navObserved.get());
        }
    }

    /// StyleKey.TRANSFORM_ORIGIN anchors scaling at (0, 0) or (1, 1) in both visual bounds and hit testing.
    @Test void transformOriginAnchorsVisualBoundsAndHitTesting() {
        var topLeftClicks = new AtomicInteger();
        var topLeft = Button.of("TL", topLeftClicks::incrementAndGet);
        topLeft.style(s -> s.transformOrigin(0f, 0f).scale(2f));

        var bottomRight = BoxWidget.create().size(40f, 20f);
        bottomRight.style(s -> s.transformOrigin(1f, 1f).scale(2f));

        var root = ColumnWidget.create().gap(40f).children(
                BoxWidget.create().size(120f, 40f).child(topLeft),
                BoxWidget.create().size(120f, 40f).child(bottomRight));

        try (var host = HeadlessTestPlatform.create(new Size(320f, 240f), 1f, Color.WHITE)) {
            host.mount(root);
            var ui = host.runtime();
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var pose = ui.visualPose();

            Rect tlBase = Objects.requireNonNull(frame.entry(topLeft, null)).worldBounds();
            Rect tlVisual = Objects.requireNonNull(frame.visualBounds(topLeft, null, pose));
            assertEquals(tlBase.x(), tlVisual.x(), 0.05f);
            assertEquals(tlBase.y(), tlVisual.y(), 0.05f);
            assertEquals(tlBase.width() * 2f, tlVisual.width(), 0.05f);
            assertEquals(tlBase.height() * 2f, tlVisual.height(), 0.05f);

            // Click near the scaled bottom-right quadrant (outside untransformed bounds).
            float hitX = tlBase.x() + tlBase.width() * 1.75f;
            float hitY = tlBase.y() + tlBase.height() * 1.75f;
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    hitX, hitY, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    hitX, hitY, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, topLeftClicks.get());

            Rect brBase = Objects.requireNonNull(frame.entry(bottomRight, null)).worldBounds();
            Rect brVisual = Objects.requireNonNull(frame.visualBounds(bottomRight, null, pose));
            assertEquals(brBase.maxX(), brVisual.maxX(), 0.05f);
            assertEquals(brBase.maxY(), brVisual.maxY(), 0.05f);
            assertEquals(brBase.width() * 2f, brVisual.width(), 0.05f);
            assertEquals(brBase.height() * 2f, brVisual.height(), 0.05f);
        }
    }

    /// Viewbox scales in a single layout pass, handles zero-sized children safely, and routes hits accurately.
    @Test void viewboxModesSinglePassZeroSafeAndAccurateHitTesting() {
        var zero = new CountingBox(0f, 0f);
        var zeroBox = ViewboxWidget.create().stretch(ViewboxStretch.UNIFORM).child(zero);
        try (var host = HeadlessTestPlatform.create(new Size(200f, 100f), 1f, Color.WHITE)) {
            host.mount(zeroBox);
            assertEquals(1, zero.measureCount);
            var g = Objects.requireNonNull(zeroBox.layoutGeometry()).logicalBounds();
            assertTrue(Float.isFinite(g.width()) && Float.isFinite(g.height()));
        }

        // 100x50 button inside a 200x200 UNIFORM Viewbox scales 2x -> 200x100 centered at y=50..150.
        var clicks = new AtomicInteger();
        var button = Button.of("Go", clicks::incrementAndGet);
        button.fixedSize(100f, 50f);
        var viewbox = ViewboxWidget.create()
                .stretch(ViewboxStretch.UNIFORM)
                .stretchDirection(ViewboxStretchDirection.BOTH)
                .alignment(Alignment.CENTER)
                .child(button);
        try (var host = HeadlessTestPlatform.create(new Size(200f, 200f), 1f, Color.WHITE)) {
            host.mount(viewbox);
            var ui = host.runtime();
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            Rect visual = Objects.requireNonNull(frame.visualBounds(button, null, ui.visualPose()));
            assertEquals(0f, visual.x(), 0.1f);
            assertEquals(50f, visual.y(), 0.1f);
            assertEquals(200f, visual.width(), 0.1f);
            assertEquals(100f, visual.height(), 0.1f);

            // Hit right side (x=180, y=100), outside untransformed 0..100 x 0..50.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    180f, 100f, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    180f, 100f, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, clicks.get());

            // NONE keeps natural scale.
            viewbox.stretch(ViewboxStretch.NONE);
            host.commit();
            frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            visual = Objects.requireNonNull(frame.visualBounds(button, null, ui.visualPose()));
            assertEquals(100f, visual.width(), 0.1f);
            assertEquals(50f, visual.height(), 0.1f);

            // DOWN_ONLY refuses to scale 100x50 up to 200x200.
            viewbox.stretch(ViewboxStretch.UNIFORM).stretchDirection(ViewboxStretchDirection.DOWN_ONLY);
            host.commit();
            frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            visual = Objects.requireNonNull(frame.visualBounds(button, null, ui.visualPose()));
            assertEquals(100f, visual.width(), 0.1f);
            assertEquals(50f, visual.height(), 0.1f);

            // FILL stretches independently to 200x200.
            viewbox.stretch(ViewboxStretch.FILL).stretchDirection(ViewboxStretchDirection.BOTH);
            host.commit();
            frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            visual = Objects.requireNonNull(frame.visualBounds(button, null, ui.visualPose()));
            assertEquals(200f, visual.width(), 0.1f);
            assertEquals(200f, visual.height(), 0.1f);

            // UP_ONLY refuses to shrink a 200x200 viewbox target below natural 100x50.
            viewbox.stretch(ViewboxStretch.UNIFORM_TO_FILL).stretchDirection(ViewboxStretchDirection.UP_ONLY);
            host.commit();
            assertTrue(viewbox.clipsContent());
            frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            visual = Objects.requireNonNull(frame.visualBounds(button, null, ui.visualPose()));
            assertEquals(400f, visual.width(), 0.1f);
            assertEquals(200f, visual.height(), 0.1f);

            // Viewport resize must refresh the cached child TransformHost without mutating Viewbox properties.
            viewbox.stretch(ViewboxStretch.UNIFORM).stretchDirection(ViewboxStretchDirection.BOTH);
            ui.configureViewport(new Size(400f, 400f), 1f, Color.WHITE);
            host.commit();
            frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            visual = Objects.requireNonNull(frame.visualBounds(button, null, ui.visualPose()));
            assertEquals(400f, visual.width(), 0.1f);
            assertEquals(200f, visual.height(), 0.1f);
        }
    }

    /// RotatedBox transposes dimensions in one layout pass, rotates rendered pixels, and transforms pointer hits.
    @Test void rotatedBoxQuarterTurnsSinglePassRenderAndHitTest() {
        var leaf = new CountingBox(80f, 30f);
        var rotated = RotatedBoxWidget.create(1).child(leaf);
        try (var host = HeadlessTestPlatform.create(new Size(200f, 200f), 1f, Color.WHITE)) {
            host.mount(ColumnWidget.create().children(rotated));
            assertEquals(1, leaf.measureCount);
            var bounds = Objects.requireNonNull(rotated.layoutGeometry()).logicalBounds();
            assertEquals(30f, bounds.width(), 0.05f);
            assertEquals(80f, bounds.height(), 0.05f);

            // Quarter-turn 2 preserves natural 80x30 dimensions.
            rotated.quarterTurns(2);
            host.commit();
            bounds = Objects.requireNonNull(rotated.layoutGeometry()).logicalBounds();
            assertEquals(80f, bounds.width(), 0.05f);
            assertEquals(30f, bounds.height(), 0.05f);

            // Quarter-turn 3 (normalized from -1) swaps back to 30x80.
            rotated.quarterTurns(-1);
            assertEquals(3, rotated.quarterTurns());
            host.commit();
            bounds = Objects.requireNonNull(rotated.layoutGeometry()).logicalBounds();
            assertEquals(30f, bounds.width(), 0.05f);
            assertEquals(80f, bounds.height(), 0.05f);
        }

        // Verify 90° clockwise rotation of pixels: red left half, blue right half of 60x20 box
        // becomes red top half (y < 30), blue bottom half (y >= 30) in 20x60 rotated box.
        var redHalf = BoxWidget.create().size(30f, 20f).style(s -> s.background(Brush.solid(Color.srgb8(255, 0, 0, 255))));
        var blueHalf = BoxWidget.create().size(30f, 20f).style(s -> s.background(Brush.solid(Color.srgb8(0, 0, 255, 255))));
        var clicks = new AtomicInteger();
        var hitBlue = BoxWidget.create().size(30f, 20f).child(blueHalf);
        hitBlue.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) clicks.incrementAndGet();
        });
        var strip = RowWidget.create().children(redHalf, hitBlue);
        var box = RotatedBoxWidget.create(1).child(strip);

        try (var host = HeadlessTestPlatform.create(new Size(60f, 60f), 1f, Color.WHITE);
             var pixels = PixelBuffer.allocateHeap(60, 60, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            host.mount(ColumnWidget.create().children(box));
            var scene = Objects.requireNonNull(host.runtime().lastScene());
            new CPURenderer().render(scene, CPURenderTarget.of(pixels.segment(), pixels.width(), pixels.height(),
                    pixels.strideBytes(), ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB));

            // Top area (10, 10) must be red; bottom area (10, 45) must be blue.
            assertTrue(channel(pixels, 10, 10, 0) > 200 && channel(pixels, 10, 10, 2) < 50);
            assertTrue(channel(pixels, 10, 45, 2) > 200 && channel(pixels, 10, 45, 0) < 50);

            // Clicking bottom blue area hits hitBlue after inverse rotation.
            var ui = host.runtime();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    10f, 45f, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, clicks.get());
        }
    }

    /// WidgetDirectives.dragDelta tracks incremental and cumulative deltas and rolls back cleanly on Escape.
    @Test void dragDeltaTracksDisplacementsAndCancelsOnEscape() {
        var deltas = new ArrayList<DragDeltaEvent>();
        var ends = new ArrayList<DragDeltaEvent>();
        var interactions = new ArrayList<Interaction>();
        var source = MutableInteractionSource.create();

        var handle = BoxWidget.create().size(40f, 40f);
        handle.use(WidgetDirectives.dragDelta(deltas::add, null, ends::add, null, source));

        try (var host = HeadlessTestPlatform.create(new Size(200f, 120f), 1f, Color.WHITE)) {
            host.mount(handle);
            source.subscribe(handle.activeScope(), interactions::add);
            var ui = host.runtime();

            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    20f, 20f, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    35f, 25f, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    50f, 40f, 3_000_000L, ui.surfaceGeneration(), ui.commitVersion()));

            assertEquals(2, deltas.size());
            assertEquals(15f, deltas.get(0).deltaX(), 0.01f);
            assertEquals(15f, deltas.get(1).deltaX(), 0.01f);
            assertEquals(30f, deltas.get(1).totalDeltaX(), 0.01f);
            assertEquals(20f, deltas.get(1).totalDeltaY(), 0.01f);
            assertFalse(deltas.get(1).cancelled());

            assertTrue(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE,
                    LogicalKey.named(PhysicalKey.ESCAPE), null, false, null, 0, 4_000_000L)));
            assertEquals(1, ends.size());
            assertTrue(ends.getFirst().cancelled());
            assertEquals(30f, ends.getFirst().totalDeltaX(), 0.01f);
            assertEquals(20f, ends.getFirst().totalDeltaY(), 0.01f);
            assertEquals(2, interactions.size());
            assertInstanceOf(DragInteraction.Start.class, interactions.get(0));
            assertInstanceOf(DragInteraction.Cancel.class, interactions.get(1));
        }
    }
}
