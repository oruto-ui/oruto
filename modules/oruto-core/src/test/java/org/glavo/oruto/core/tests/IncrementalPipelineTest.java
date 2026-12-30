package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.MovableContent;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.Brush;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Deterministic work bounds and fresh-tree parity for incremental publication.
@NotNullByDefault
final class IncrementalPipelineTest {
    /// Builds ten-way branches with a distinguished last leaf.
    private static Widget tree(int levels, Widget last) {
        var children = new Widget[10];
        for (int i = 0; i < children.length; i++) {
            Widget leaf = i == 9 ? last : BoxWidget.create().size(1, 1);
            children[i] = levels == 1 ? leaf : tree(levels - 1, leaf);
        }
        return StackWidget.create().children(children);
    }

    /// Publishes the reference viewport.
    private static void mount(UIRuntime ui, Widget root) {
        ui.configureViewport(new Size(256, 64), 1, Color.WHITE);
        ui.mount(root);
        ui.commitFrame(1);
    }

    /// Renders the accepted scene into a fresh RGBA surface.
    private static byte[] pixels(UIRuntime ui) {
        var bytes = new byte[256 * 64 * 4];
        var target = CPURenderTarget.of(MemorySegment.ofArray(bytes), 256, 64, 1024,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        new CPURenderer().render(Objects.requireNonNull(ui.lastScene()), target);
        return bytes;
    }

    /// Checks both the work bound and the visible result.
    private static void checkPaint(UIRuntime ui, Color expected) {
        var work = ui.lastCommitMetrics();
        assertEquals(0, work.layoutVisitedNodes());
        assertEquals(0, work.layoutMeasuredNodes());
        assertEquals(0, work.layoutPlacedNodes());
        assertTrue(work.styleResolvedNodes() <= 4);
        assertTrue(work.recordedDisplayLists() <= 2);
        assertTrue(work.projectedNodes() <= 60);
        assertFalse(work.hitTestRebuilt());
        try (var fresh = new UIRuntime()) {
            mount(fresh, tree(4, Button.of("").style(s -> s.background(expected))));
            assertArrayEquals(pixels(fresh), pixels(ui));
        }
    }

    /// Both reactive and direct overrides reuse input and layout.
    @Test
    void tenThousandNodeButtonColorChange() {
        try (var ui = new UIRuntime()) {
            var color = Signal.of(Color.BLACK);
            var button = Button.of("").style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(color.get())));
            mount(ui, tree(4, button));
            color.set(Color.WHITE);
            ui.commitFrame(2);
            checkPaint(ui, Color.WHITE);
            button.style(s -> s.background(Color.BLACK));
            ui.commitFrame(3);
            checkPaint(ui, Color.BLACK);
        }
    }

    /// Includes absolute placement, snapping and both baselines.
    private static void compareGeometry(Widget expected, Widget actual) {
        assertEquals(expected.layoutGeometry(), actual.layoutGeometry());
        assertEquals(expected.children().size(), actual.children().size());
        for (int i = 0; i < expected.children().size(); i++) {
            compareGeometry(expected.children().get(i), actual.children().get(i));
        }
    }

    /// Keeps the paragraph in an independently sized slot.
    private static Widget textTree(Signal<String> value) {
        var label = TextWidget.bind(value::get).fonts(TestFonts.chain());
        return tree(4, BoxWidget.create().child(label).fixedSize(200, 40));
    }

    /// A new paragraph does not force sibling measurements.
    @Test
    void tenThousandNodeFixedContainerTextRelayout() {
        try (var ui = new UIRuntime(); var fresh = new UIRuntime()) {
            var value = Signal.of("A");
            var root = textTree(value);
            mount(ui, root);
            value.set("AB");
            ui.commitFrame(2);
            var work = ui.lastCommitMetrics();
            assertTrue(work.layoutMeasuredNodes() <= 4);
            assertTrue(work.layoutVisitedNodes() <= 10);
            assertTrue(work.layoutPlacedNodes() <= 10);
            assertTrue(work.recordedDisplayLists() <= 2);
            assertFalse(work.hitTestRebuilt());
            var reference = textTree(value);
            mount(fresh, reference);
            compareGeometry(reference, root);
        }
    }

    /// Consumes a natural extent independently of tight final constraints.
    @NotNullByDefault
    private static final class Probe extends ContainerWidget {
        /// Last measured preferred width.
        float width;

        /// Probes before final measurement.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            width = cx.intrinsic(children().getFirst(), IntrinsicKind.MAX_INLINE, constraints.maxHeight());
            return super.measure(cx, constraints);
        }
    }

    /// Intrinsic invalidation passes through a tight branch.
    @Test
    void intrinsicConsumerPenetratesRelayoutBoundary() {
        try (var ui = new UIRuntime(); var fresh = new UIRuntime()) {
            var leaf = BoxWidget.create().width(10);
            var parent = new Probe();
            mount(ui, parent.children(BoxWidget.create().child(leaf)));
            leaf.width(24);
            ui.commitFrame(2);
            assertEquals(1, parent.measureCount());
            assertEquals(24, parent.width);
            var reference = new Probe();
            mount(fresh, reference.children(BoxWidget.create().child(BoxWidget.create().width(24))));
            compareGeometry(reference, parent);
        }
    }

    /// A local winner shields its descendants.
    @Test
    void inheritedStylePropagatesOnlyToAffectedBranch() {
        try (var ui = new UIRuntime()) {
            var root = tree(4, BoxWidget.create());
            var branch = root.children().getFirst().children().getFirst();
            var shield = branch.children().getFirst();
            shield.style(s -> s.foreground(Color.BLACK));
            branch.style(s -> s.foreground(Color.BLACK));
            mount(ui, root);
            branch.style(s -> s.foreground(Color.WHITE));
            ui.commitFrame(2);
            assertEquals(Color.WHITE, branch.children().getLast().children().getFirst().presented(StyleKey.FOREGROUND));
            assertEquals(Color.BLACK, shield.children().getFirst().presented(StyleKey.FOREGROUND));
            assertEquals(101, ui.lastCommitMetrics().styleResolvedNodes());
        }
    }

    /// Elevation and disabled state can change without layout.
    @NotNullByDefault
    private static final class Popup extends ContainerWidget {
        /// Reactive interaction state.
        final Signal<Boolean> disabled = Signal.of(false);
        /// Current stacking mode.
        boolean open;

        /// Tracks model changes for input.
        @Override protected void onMount() { watchPseudoState(PseudoState.DISABLED, disabled::get); }

        /// Elevates this branch while open.
        @Override public boolean isOverlay() { return open; }
    }

    /// Clip, policy, elevation and disabled state invalidate the input projection.
    @Test
    void hitGeometryInvalidatesOnClipDisabledPolicyAndOverlay() {
        try (var ui = new UIRuntime()) {
            var popup = new Popup();
            var box = BoxWidget.create().size(32, 32).child(BoxWidget.create()).style(s -> s.background(Color.WHITE));
            popup.children(box);
            var other = BoxWidget.create().size(32, 32).style(s -> s.background(Color.BLACK));
            mount(ui, StackWidget.create().children(popup, other));
            box.style(s -> s.background(Color.srgb(1, 0, 0)));
            ui.commitFrame(2);
            assertFalse(ui.lastCommitMetrics().hitTestRebuilt());
            box.clipContent(true);
            ui.commitFrame(3);
            assertTrue(ui.lastCommitMetrics().hitTestRebuilt());
            var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertEquals(32, Objects.requireNonNull(hits.entry(box.children().getFirst(), null)).clipBounds().width());
            box.disabled(true);
            ui.commitFrame(4);
            assertTrue(ui.lastCommitMetrics().hitTestRebuilt());
            popup.disabled.set(true);
            ui.commitFrame(5);
            assertTrue(ui.lastCommitMetrics().hitTestRebuilt());
            other.hitTestPolicy(HitTestPolicy.OPAQUE);
            ui.commitFrame(6);
            assertTrue(ui.lastCommitMetrics().hitTestRebuilt());
            assertEquals(0, pixels(ui)[0]);
            popup.open = true;
            popup.markDirty(DirtyDomain.PAINT);
            ui.commitFrame(7);
            assertTrue(ui.lastCommitMetrics().hitTestRebuilt());
            assertSame(popup, Objects.requireNonNull(ui.lastHitTestSnapshot()).overlays().getFirst());
            assertEquals(255, Byte.toUnsignedInt(pixels(ui)[0]));
            popup.open = false;
            popup.markDirty(DirtyDomain.PAINT);
            ui.commitFrame(8);
            assertTrue(Objects.requireNonNull(ui.lastHitTestSnapshot()).overlays().isEmpty());
            assertEquals(0, pixels(ui)[0]);
        }
    }

    /// Disabling one thumb changes only its captured entry, preserving the previous snapshot.
    @Test
    void disabledPartSnapshot() {
        try (var ui = new UIRuntime()) {
            var slider = RangeSlider.of(0, 100, 1, 25, 75);
            mount(ui, slider);
            var previous = Objects.requireNonNull(ui.lastHitTestSnapshot());
            slider.setPartPseudoState(RangeSlider.UPPER_THUMB, PseudoState.DISABLED, true);
            ui.commitFrame(2);
            var current = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertTrue(ui.lastCommitMetrics().hitTestRebuilt());
            assertFalse(Objects.requireNonNull(previous.entry(slider, RangeSlider.UPPER_THUMB)).disabled());
            assertTrue(Objects.requireNonNull(current.entry(slider, RangeSlider.UPPER_THUMB)).disabled());
            assertFalse(Objects.requireNonNull(current.entry(slider, RangeSlider.LOWER_THUMB)).disabled());
        }
    }

    /// Moving live content rebinds inheritance and depth.
    @Test
    void movableContent() {
        try (var ui = new UIRuntime()) {
            var leaf = BoxWidget.create().size(12, 12);
            var live = new MovableContent(leaf);
            var from = StackWidget.create().children(live).style(s -> s.foreground(Color.BLACK));
            var to = StackWidget.create().style(s -> s.foreground(Color.WHITE));
            mount(ui, StackWidget.create().children(from, StackWidget.offset(StackWidget.create().children(to), 20, 0)));
            assertEquals(3, leaf.depth());
            live.moveTo(to);
            ui.commitFrame(2);
            assertEquals(4, leaf.depth());
            assertEquals(Color.WHITE, leaf.presented(StyleKey.FOREGROUND));
            assertEquals(20, Objects.requireNonNull(leaf.layoutGeometry()).logicalBounds().x());
        }
    }

    /// Only the animated resolver participates in subsequent frames.
    @Test
    void animatingStyleTransitionTicksAndQuiesces() {
        try (var ui = new UIRuntime()) {
            var color = Signal.of(Color.BLACK);
            var box = BoxWidget.create().style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(color.get()))
                    .transition(StyleKey.BACKGROUND, new TweenTransition(100, Easing.LINEAR)));
            mount(ui, tree(3, box));
            color.set(Color.WHITE);
            ui.commitFrame(2);
            assertTrue(ui.hasPendingWork());
            for (long now : new long[]{52, 102}) {
                ui.commitFrame(now);
                assertEquals(1, ui.lastCommitMetrics().styleResolvedNodes());
                assertEquals(0, ui.lastCommitMetrics().layoutVisitedNodes());
            }
            assertFalse(ui.hasPendingWork());
        }
    }

    /// A stable inner constraint survives resize but scale changes resnap the entire tree.
    @Test
    void windowResizeRelayoutsAndReusesUnchangedFixedSubtrees() {
        try (var ui = new UIRuntime()) {
            var leaf = BoxWidget.create().fixedSize(20, 20);
            var root = StackWidget.create().children(BoxWidget.create().child(leaf).fixedSize(20, 20));
            mount(ui, root);
            ui.configureViewport(new Size(300, 80), 1, Color.WHITE);
            ui.commitFrame(2);
            assertEquals(1, root.measureCount());
            assertEquals(300, Objects.requireNonNull(root.layoutGeometry()).logicalBounds().width());
            assertEquals(0, leaf.measureCount());
            ui.configureViewport(new Size(300, 80), 2, Color.WHITE);
            ui.commitFrame(3);
            assertEquals(1, leaf.measureCount());
        }
    }
}
