package org.glavo.oruto.core.tests;

import org.glavo.oruto.core.component.ErrorBoundary;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.*;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Single-pass layout, writing axes and retained branch behavior.
@NotNullByDefault
class AdaptiveLayoutPrimitivesTest {
    /// Sizes the root at a physical logical extent.
    private static void frame(UIRuntime ui, float width, float height) {
        ui.configureViewport(new Size(width, height), 1, Color.TRANSPARENT);
        ui.commitFrame(ui.commitVersion() + 1);
    }

    /// Returns unsnapped physical bounds.
    private static Rect bounds(Widget child) { return Objects.requireNonNull(child.layoutGeometry()).logicalBounds(); }

    /// Supplies right-to-left block flow.
    private static Environment vertical() {
        return Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL);
    }

    /// Consumed edges never double-pad, while disabled edges remain available.
    @Test void safeArea() {
        try (var ui = new UIRuntime()) {
            var content = BoxWidget.create();
            var inner = SafeAreaWidget.of(content);
            var outer = SafeAreaWidget.of(inner).bottom(false).minimum(6);
            ui.mount(outer, Environment.empty().with(Environment.SAFE_INSETS, new Rect(4, 8, 12, 10)));
            frame(ui, 100, 90);
            assertEquals(new Rect(6, 8, 82, 76), bounds(inner));
            assertEquals(new Rect(6, 8, 82, 66), bounds(content));
            assertEquals(Rect.EMPTY, content.environment().get(Environment.SAFE_INSETS));
            outer.consumeInsets(false);
            frame(ui, 100, 90);
            assertEquals(new Rect(10, 16, 66, 58), bounds(content));
            ui.updateEnvironment(Environment.empty());
            frame(ui, 100, 90);
            assertEquals(new Rect(6, 6, 88, 78), bounds(content));
        }
    }

    /// Runs wrap independently and mirror in both writing orientations.
    @Test void wrap() {
        try (var ui = new UIRuntime()) {
            var a = BoxWidget.create().size(40, 20);
            var b = BoxWidget.create().size(40, 10);
            var c = BoxWidget.create().size(40, 10);
            var wrap = WrapWidget.of(a, b, c).mainAxisGap(5).crossAxisGap(7);
            ui.mount(wrap);
            frame(ui, 90, 60);
            assertEquals(45, bounds(b).x());
            assertEquals(27, bounds(c).y());
            assertEquals(1, b.measureCount());
            ui.updateEnvironment(Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            wrap.crossAxisAlignment(CrossAxisAlignment.STRETCH);
            frame(ui, 90, 60);
            assertEquals(new Rect(5, 0, 40, 20), bounds(b));
            assertEquals(50, bounds(c).x());
            ui.updateEnvironment(vertical());
            frame(ui, 110, 35);
            assertEquals(new Rect(70, 25, 40, 10), bounds(b));
            assertEquals(new Rect(23, 0, 40, 10), bounds(c));
        }
    }

    /// A host with one intrinsic query before final layout.
    @NotNullByDefault
    private static final class Probe extends ContainerWidget {
        /// Axis requested by the parent.
        IntrinsicKind kind = IntrinsicKind.MAX_INLINE;
        /// Last answer.
        float result;
        /// Queries one preferred extent.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            result = cx.intrinsic(children().getFirst(), kind, limits.maxWidth());
            return super.measure(cx, limits);
        }
    }

    /// A cross-axis probe accounts for wrapping without trial measurements.
    @Test void intrinsic() {
        try (var ui = new UIRuntime()) {
            var a = BoxWidget.create().size(40, 20);
            var probe = new Probe();
            ui.mount(probe.children(WrapWidget.of(a, BoxWidget.create().size(30, 12)).gap(5)));
            frame(ui, 100, 80);
            assertEquals(75, probe.result);
            probe.kind = IntrinsicKind.MAX_BLOCK;
            frame(ui, 60, 80);
            assertEquals(37, probe.result);
            assertTrue(a.measureCount() <= 1);
        }
    }

    /// Grid counts, uniform heights and vertical block progression.
    @Test void grid() {
        try (var ui = new UIRuntime()) {
            var a = BoxWidget.create().height(30);
            var b = BoxWidget.create().height(20);
            var grid = ResponsiveGridWidget.of(300, a, b, BoxWidget.create().height(40), BoxWidget.create().height(50)).gap(10);
            ui.mount(grid);
            frame(ui, 320, 400);
            assertEquals(40, bounds(b).y());
            frame(ui, 700, 400);
            assertEquals(new Rect(355, 0, 345, 30), bounds(b));
            for (var item : grid.children()) assertEquals(1, item.measureCount());
            frame(ui, 1200, 400);
            assertEquals(50, bounds(grid.children().get(3)).y());
            grid.maxColumns(2).minColumns(2).uniformRowHeight(false);
            ui.updateEnvironment(Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            frame(ui, 320, 400);
            assertEquals(new Rect(165, 0, 155, 30), bounds(a));
            assertEquals(20, bounds(b).height());
            ui.updateEnvironment(vertical());
            a.width(30);
            b.width(12);
            frame(ui, 300, 700);
            assertEquals(new Rect(270, 0, 30, 345), bounds(a));
            assertEquals(355, bounds(b).y());
        }
    }

    /// Both mounts survive changes to ordering, allocation and writing direction.
    @Test void pair() {
        try (var ui = new UIRuntime()) {
            var a = BoxWidget.create().height(30);
            var b = BoxWidget.create().height(18);
            var pair = AdaptivePairWidget.of(600, a, b).weights(1, 2).gap(10).stackedGap(6).reverseWhenStacked(true);
            ui.mount(pair);
            frame(ui, 910, 200);
            var id = a.mountId();
            assertEquals(300, bounds(a).width());
            assertEquals(310, bounds(b).x());
            frame(ui, 500, 200);
            assertEquals(24, bounds(a).y());
            assertEquals(id, a.mountId());
            pair.fixedFirstWidth(180);
            ui.updateEnvironment(Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            frame(ui, 900, 200);
            assertEquals(720, bounds(a).x());
            assertEquals(710, bounds(b).width());
            assertEquals(id, a.mountId());
        }
    }

    /// Reading margins adapt without clamping the vertical block axis.
    @Test void stage() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(80, 30);
            ui.mount(ReadableStageWidget.of(800, child));
            frame(ui, 1200, 600);
            assertEquals(new Rect(200, 22, 800, 30), bounds(child));
            frame(ui, 500, 600);
            assertEquals(new Rect(16, 14, 468, 30), bounds(child));
            ui.updateEnvironment(vertical());
            frame(ui, 1200, 600);
            assertEquals(new Rect(1098, 28, 80, 544), bounds(child));
        }
    }

    /// A full-window switch builds only its initial desktop branch.
    @Test void firstFrame() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1280, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var built = new ArrayList<WindowSizeClass>();
            var root = BreakpointSwitchWidget.ofSizeClass(key -> { built.add(key); return BoxWidget.create(); });
            session.mount(root);
            assertEquals(List.of(WindowSizeClass.LARGE), built);
            window.resize(new Size(450, 600), 1);
            session.commit();
            assertEquals(WindowSizeClass.COMPACT, root.activeKey().peek());
            assertEquals(List.of(WindowSizeClass.LARGE, WindowSizeClass.COMPACT), built);
        }
    }

    /// A local width can differ from the viewport. Detached pending switches are discarded.
    @Test void containerQuery() {
        try (var ui = new UIRuntime()) {
            var local = BreakpointSwitchWidget.ofCompact(600, _ -> BoxWidget.create());
            var row = RowWidget.create().children(BoxWidget.create().width(600), local);
            ui.mount(row);
            frame(ui, 1024, 100);
            assertTrue(local.activeKey().peek());
            frame(ui, 1400, 100);
            assertFalse(local.activeKey().peek());
        }
    }

    /// Fault isolation detaches the pending branch before the post-commit callback.
    @Test void retiredBranch() {
        try (var ui = new UIRuntime()) {
            var local = BreakpointSwitchWidget.of(false, _ -> true, _ -> BoxWidget.create());
            var broken = new ContainerWidget() {
                /// Requests a local switch before the boundary recovers.
                @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                    super.measure(cx, limits);
                    throw new IllegalArgumentException("Replace this subtree");
                }
            };
            ui.mount(new ErrorBoundary(broken.children(local), _ -> BoxWidget.create()));
            frame(ui, 1024, 100);
            assertFalse(local.isMounted());
            assertFalse(local.activeKey().peek());
        }
    }
}
