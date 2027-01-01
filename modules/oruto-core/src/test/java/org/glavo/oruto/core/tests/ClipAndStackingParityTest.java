package org.glavo.oruto.core.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Regression checks for unified content clipping, true overlay priority ordering, and stacking boundary parity.
@NotNullByDefault
final class ClipAndStackingParityTest {
    /// Minimal no-op behavior for test controls.
    @NotNullByDefault
    private static final class NoOpBehavior implements ControlBehavior<RoundedHostControl> {}

    /// Minimal no-op skin for test controls.
    @NotNullByDefault
    private static final class NoOpSkin implements ControlSkin<RoundedHostControl> {
        /// Measures the hosted child at the given constraints.
        @Override
        public LayoutMetrics measure(RoundedHostControl control, LayoutContext cx, BoxConstraints constraints) {
            if (control.children().isEmpty()) return LayoutMetrics.of(100f, 100f);
            var child = control.children().getFirst();
            var m = cx.layout(child, constraints, false);
            cx.place(child, 0f, 0f);
            return m;
        }

        /// No chrome painted by this minimal test skin.
        @Override
        public void paint(RoundedHostControl control, Canvas canvas, Rect bounds, float scale) {}
    }

    /// Hybrid control applying a rounded-rect clip to its content child.
    @NotNullByDefault
    private static final class RoundedHostControl extends Control<RoundedHostControl, NoOpBehavior> {
        /// Clip radius applied to hosted children.
        private final float radius;

        /// Creates a control clipping its hosted child to {@code radius}.
        RoundedHostControl(float radius, Widget child) {
            super(new NoOpBehavior(), new NoOpSkin());
            this.radius = radius;
            setControlChildren(child);
        }

        /// Returns a rounded-rect clip shape matching this control's bounds.
        @Override
        public @Nullable ClipShape contentClipShape(Rect bounds, float scale) {
            return new RoundedRectClip(RoundedRect.of(bounds, CornerRadii.all(radius)));
        }
    }

    /// Overlay container with configurable stacking priority and optional modal barrier policy.
    @NotNullByDefault
    private static final class PriorityOverlay extends ContainerWidget {
        /// Configured overlay priority.
        private final int priority;

        /// Creates an overlay container with the supplied priority.
        PriorityOverlay(int priority, boolean modal) {
            this.priority = priority;
            hitTestPolicy(modal ? HitTestPolicy.MODAL_BARRIER : HitTestPolicy.OPAQUE);
        }

        /// Always elevates as an overlay.
        @Override
        public boolean isOverlay() {
            return true;
        }

        /// Returns the configured overlay priority.
        @Override
        public int overlayPriority() {
            return priority;
        }

        /// Fills the available space so hit tests overlap reliably.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            return LayoutMetrics.of(100f, 100f);
        }
    }

    /// Hybrid controls overriding contentClipShape reject pointer hits outside rounded corners.
    @Test
    void hybridControlRoundedClipEnforcedInHitTest() {
        var child = BoxWidget.create().size(100f, 100f).hitTestPolicy(HitTestPolicy.OPAQUE);
        var host = new RoundedHostControl(30f, child);
        host.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120f, 120f), 1f, Color.WHITE);
            ui.mount(host);
            ui.commitFrame(1L);
            var snapshot = Objects.requireNonNull(ui.lastHitTestSnapshot());

            // (2, 2) lies inside the bounding box [0, 100)x[0, 100) but outside the 30dp rounded corner.
            assertNull(snapshot.hitTest(2f, 2f, PointerKind.MOUSE));
            // (20, 20) and (50, 50) lie inside the rounded silhouette.
            assertSame(child, Objects.requireNonNull(snapshot.hitTest(20f, 20f, PointerKind.MOUSE)).widget());
            assertSame(child, Objects.requireNonNull(snapshot.hitTest(50f, 50f, PointerKind.MOUSE)).widget());
        }
    }

    /// Distinct positive overlayPriority values preserve exact stacking order below MODAL_BARRIER.
    @Test
    void overlayPriorityPreservesExactOrderBelowModalBarrier() {
        var p20 = new PriorityOverlay(20, false);
        var p10 = new PriorityOverlay(10, false);
        var root = StackWidget.create().children(p20, p10);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1L);
            var snapshot = Objects.requireNonNull(ui.lastHitTestSnapshot());
            // Priority 20 must hit-test above priority 10 even though p10 appears later in document order.
            assertSame(p20, Objects.requireNonNull(snapshot.hitTest(50f, 50f, PointerKind.MOUSE)).widget());
            var scene = Objects.requireNonNull(ui.lastScene());
            assertTrue(indexOfNode(scene.root(), p20.nodeId()) > indexOfNode(scene.root(), p10.nodeId()));

            var modal = new PriorityOverlay(0, true);
            var p100 = new PriorityOverlay(100, false);
            var root2 = StackWidget.create().children(modal, p100);
            ui.mount(root2);
            ui.commitFrame(2L);
            var snapshot2 = Objects.requireNonNull(ui.lastHitTestSnapshot());
            // MODAL_BARRIER stays strictly above any finite overlayPriority.
            assertSame(modal, Objects.requireNonNull(snapshot2.hitTest(50f, 50f, PointerKind.MOUSE)).widget());
        }
    }

    /// A container with STATIC_SUBTREE raster cache acts as a stacking boundary in both SceneProjector and HitTestSnapshot.
    @Test
    void rasterCacheContainerFormsMatchingStackingBoundary() {
        var trapped = new PriorityOverlay(10, false);
        var cachedParent = new ContainerWidget().children(trapped).cacheStaticRaster(true);
        var laterSibling = BoxWidget.create().size(100f, 100f).hitTestPolicy(HitTestPolicy.OPAQUE);
        var root = StackWidget.create().children(cachedParent, laterSibling);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1L);
            var snapshot = Objects.requireNonNull(ui.lastHitTestSnapshot());
            // The trapped overlay flushed inside cachedParent, so laterSibling wins hit testing.
            assertSame(laterSibling, Objects.requireNonNull(snapshot.hitTest(50f, 50f, PointerKind.MOUSE)).widget());
            var scene = Objects.requireNonNull(ui.lastScene());
            assertTrue(indexOfNode(scene.root(), laterSibling.nodeId())
                    > indexOfNode(scene.root(), trapped.nodeId()));
        }
    }

    /// Returns the pre-order DFS visit index of the first node whose id matches {@code targetId}, or -1.
    private static int indexOfNode(SceneNode root, long targetId) {
        int[] idx = {0};
        return findIndex(root, targetId, idx);
    }

    /// Recursive helper computing pre-order DFS position across scene node types.
    private static int findIndex(SceneNode node, long targetId, int[] idx) {
        int current = idx[0]++;
        if (node.nodeId() == targetId) return current;
        return switch (node) {
            case GroupNode g -> {
                for (var child : g.children()) {
                    int found = findIndex(child, targetId, idx);
                    if (found >= 0) yield found;
                }
                yield -1;
            }
            case ClipNode c -> findIndex(c.child(), targetId, idx);
            case LayerNode l -> findIndex(l.child(), targetId, idx);
            case TransformNode t -> findIndex(t.child(), targetId, idx);
            case ScrollNode s -> findIndex(s.child(), targetId, idx);
            default -> -1;
        };
    }
}
