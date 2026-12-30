package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Grid;
import org.glavo.oruto.core.widgets.Text;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BaselineKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.GridWidget;
import org.glavo.oruto.core.widgets.GridAutoFlow;
import org.glavo.oruto.core.widgets.GridCellAlign;
import org.glavo.oruto.core.widgets.GridPlacement;
import org.glavo.oruto.core.widgets.GridTrack;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Comprehensive tests for Slice 107A general-purpose 2D {@link GridWidget} layout container and {@link GridSpec}.
@NotNullByDefault
final class GridLayoutTest {
    private static final float EPS = 0.01f;

    /// Commits a frame at the supplied viewport dimensions.
    private static void frame(UIRuntime ui, float width, float height) {
        ui.configureViewport(new Size(width, height), 1f, Color.TRANSPARENT);
        ui.commitFrame(ui.commitVersion() + 1);
    }

    /// Reads the final unsnapped logical bounds of a laid-out widget.
    private static Rect bounds(Widget child) {
        return Objects.requireNonNull(child.layoutGeometry()).logicalBounds();
    }

    /// Test leaf widget with fixed preferred size and optional alphabetic baseline that counts measure invocations.
    @NotNullByDefault
    private static final class CountingBox extends Widget {
        private final float prefWidth;
        private final float prefHeight;
        private final float baseline;
        int localMeasureCount;

        CountingBox(float prefWidth, float prefHeight) {
            this(prefWidth, prefHeight, Float.NaN);
        }

        CountingBox(float prefWidth, float prefHeight, float baseline) {
            this.prefWidth = prefWidth;
            this.prefHeight = prefHeight;
            this.baseline = baseline;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            localMeasureCount++;
            Size size = constraints.constrain(new Size(prefWidth, prefHeight));
            return new LayoutMetrics(size.width(), size.height(), baseline, Float.NaN);
        }

        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            return switch (kind) {
                case MIN_INLINE, MAX_INLINE -> prefWidth;
                case MIN_BLOCK, MAX_BLOCK -> prefHeight;
            };
        }

        @Override
        public boolean exportsDynamicBaseline() {
            return !Float.isNaN(baseline);
        }
    }

    @Test
    void mixedTrackSizingAutoFrFixedWithGap() {
        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            var label = TextWidget.of("Label");
            label.style(s -> s.set(StyleKey.FONT_SIZE, 14f));
            var flex = BoxWidget.create();
            var fixed = BoxWidget.create();
            var grid = GridWidget.of(GridTrack.auto(), GridTrack.fr(1f), GridTrack.px(80f))
                    .columnGap(10f)
                    .children(label, flex, fixed);

            ui.mount(grid, env);
            frame(ui, 400f, 100f);

            var labelBounds = bounds(label);
            var flexBounds = bounds(flex);
            var fixedBounds = bounds(fixed);

            float autoWidth = labelBounds.width();
            assertTrue(autoWidth > 0f, "Auto label column should fit text width");
            assertEquals(80f, fixedBounds.width(), EPS);
            float expectedFr = 400f - autoWidth - 80f - 20f;
            assertEquals(expectedFr, flexBounds.width(), EPS);
            assertEquals(0f, labelBounds.x(), EPS);
            assertEquals(autoWidth + 10f, flexBounds.x(), EPS);
            assertEquals(autoWidth + 10f + expectedFr + 10f, fixedBounds.x(), EPS);
        }
    }

    @Test
    void spanningAndDenseBackfillAvoidOverlap() {
        try (var ui = new UIRuntime()) {
            var header = BoxWidget.create();
            var sidebar = BoxWidget.create();
            var topRight = BoxWidget.create();
            var backfilled = BoxWidget.create();
            var trailing = BoxWidget.create();

            var grid = GridWidget.of(GridTrack.repeat(3, GridTrack.px(100f)))
                    .rows(GridTrack.px(40f), GridTrack.px(50f), GridTrack.px(60f))
                    .autoFlow(GridAutoFlow.ROW_DENSE)
                    .child(header, GridPlacement.at(0, 0).columnSpan(2))
                    .child(sidebar, GridPlacement.at(0, 1).rowSpan(2))
                    .child(topRight, GridPlacement.auto())
                    .child(backfilled, GridPlacement.auto())
                    .child(trailing, GridPlacement.auto());

            ui.mount(grid);
            frame(ui, 300f, 150f);

            assertEquals(new Rect(0f, 0f, 200f, 40f), bounds(header));
            assertEquals(new Rect(0f, 40f, 100f, 110f), bounds(sidebar));
            assertEquals(new Rect(200f, 0f, 100f, 40f), bounds(topRight));
            assertEquals(new Rect(100f, 40f, 100f, 50f), bounds(backfilled));
            assertEquals(new Rect(200f, 40f, 100f, 50f), bounds(trailing));
        }
    }

    @Test
    void sparseRowFlowAdvancesCursorWithoutBackfilling() {
        try (var ui = new UIRuntime()) {
            var pinned = BoxWidget.create();
            var a = BoxWidget.create();
            var b = BoxWidget.create();

            var grid = GridWidget.of(GridTrack.px(100f), GridTrack.px(100f))
                    .rows(GridTrack.px(30f), GridTrack.px(30f))
                    .autoFlow(GridAutoFlow.ROW)
                    .child(pinned, GridPlacement.at(1, 0))
                    .child(a, GridPlacement.auto())
                    .child(b, GridPlacement.auto());

            ui.mount(grid);
            frame(ui, 200f, 90f);

            // Auto cursor starts at (0,0) which is free, then skips occupied (1,0) to (0,1).
            assertEquals(new Rect(100f, 0f, 100f, 30f), bounds(pinned));
            assertEquals(new Rect(0f, 0f, 100f, 30f), bounds(a));
            assertEquals(new Rect(0f, 30f, 100f, 30f), bounds(b));
        }
    }

    @Test
    void columnDenseFlowFillsColumnFirst() {
        try (var ui = new UIRuntime()) {
            var a = BoxWidget.create();
            var b = BoxWidget.create();
            var c = BoxWidget.create();
            var grid = GridWidget.of(GridTrack.px(50f), GridTrack.px(50f))
                    .rows(GridTrack.px(20f), GridTrack.px(20f))
                    .autoFlow(GridAutoFlow.COLUMN_DENSE)
                    .children(a, b, c);

            ui.mount(grid);
            frame(ui, 100f, 40f);

            assertEquals(new Rect(0f, 0f, 50f, 20f), bounds(a));
            assertEquals(new Rect(0f, 20f, 50f, 20f), bounds(b));
            assertEquals(new Rect(50f, 0f, 50f, 20f), bounds(c));
        }
    }

    @Test
    void minMaxFrClampsFloorAndRedistributesRemainingSpace() {
        try (var ui = new UIRuntime()) {
            var first = BoxWidget.create();
            var second = BoxWidget.create();
            var grid = GridWidget.of(GridTrack.minmaxFr(150f, 1f), GridTrack.fr(1f))
                    .rows(GridTrack.px(40f))
                    .children(first, second);

            ui.mount(grid);
            frame(ui, 240f, 40f);

            assertEquals(new Rect(0f, 0f, 150f, 40f), bounds(first));
            assertEquals(new Rect(150f, 0f, 90f, 40f), bounds(second));
        }
    }

    @Test
    void singleMeasureInvariantHoldsAcrossMixedAndSpanningTracks() {
        try (var ui = new UIRuntime()) {
            var header = new CountingBox(120f, 28f);
            var side = new CountingBox(60f, 90f);
            var a = new CountingBox(70f, 25f);
            var b = new CountingBox(80f, 35f);
            var c = new CountingBox(40f, 20f);

            var grid = GridWidget.of(GridTrack.px(70f), GridTrack.auto(), GridTrack.fr(1f))
                    .rows(GridTrack.auto(), GridTrack.fr(1f), GridTrack.px(40f))
                    .gap(8f)
                    .child(header, GridPlacement.at(0, 0).columnSpan(2))
                    .child(side, GridPlacement.at(0, 1).rowSpan(2))
                    .child(a, GridPlacement.auto())
                    .child(b, GridPlacement.auto())
                    .child(c, GridPlacement.auto());

            ui.mount(grid);
            frame(ui, 360f, 200f);

            for (var child : List.of(header, side, a, b, c)) {
                assertEquals(1, child.localMeasureCount, "Each child must be measured strictly once");
                assertEquals(1, child.measureCount(), "LayoutEngine must invoke measure strictly once");
            }
        }
    }

    @Test
    void baselineAlignmentAlignsDifferentTextSizesInSameRow() {
        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            var large = TextWidget.of("Big");
            large.style(s -> s.set(StyleKey.FONT_SIZE, 28f));
            var small = TextWidget.of("Small");
            small.style(s -> s.set(StyleKey.FONT_SIZE, 12f));

            var grid = GridWidget.of(GridTrack.auto(), GridTrack.auto())
                    .defaultHorizontalAlign(GridCellAlign.START)
                    .defaultVerticalAlign(GridCellAlign.BASELINE)
                    .columnGap(12f)
                    .children(large, small);

            ui.mount(grid, env);
            frame(ui, 300f, 100f);

            float largeBaseY = bounds(large).y()
                    + Objects.requireNonNull(large.layoutGeometry()).metrics().baseline(BaselineKind.ALPHABETIC);
            float smallBaseY = bounds(small).y()
                    + Objects.requireNonNull(small.layoutGeometry()).metrics().baseline(BaselineKind.ALPHABETIC);

            assertEquals(largeBaseY, smallBaseY, EPS);
            assertTrue(bounds(small).y() > bounds(large).y(), "Smaller text should shift downward to match large baseline");
        }
    }

    @Test
    void rtlMirroringReversesColumnOrder() {
        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL);
            var c0 = BoxWidget.create();
            var c1 = BoxWidget.create();
            var c2 = BoxWidget.create();

            var grid = GridWidget.of(GridTrack.px(60f), GridTrack.px(100f), GridTrack.px(80f))
                    .rows(GridTrack.px(30f))
                    .columnGap(10f)
                    .children(c0, c1, c2);

            ui.mount(grid, env);
            frame(ui, 260f, 30f);

            // Total width = 60 + 10 + 100 + 10 + 80 = 260
            assertEquals(new Rect(200f, 0f, 60f, 30f), bounds(c0));
            assertEquals(new Rect(90f, 0f, 100f, 30f), bounds(c1));
            assertEquals(new Rect(0f, 0f, 80f, 30f), bounds(c2));
        }
    }

    @Test
    void gridSpecIsReusableAndSupportsCoreUIFactories() {
        var reusable = Grid.of(GridTrack.px(80f), GridTrack.fr(1f))
                .rows(GridTrack.px(30f))
                .gap(4f)
                .cells(
                        Grid.cell(Text.of("Key"), GridPlacement.at(0, 0)),
                        Grid.cell(Text.of("Value"), GridPlacement.at(1, 0))
                );

        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            var root = Flex.column(reusable, reusable).gap(8f).materialize();
            ui.mount(root, env);
            frame(ui, 300f, 120f);

            assertEquals(2, root.children().size());
            var g1 = (GridWidget) root.children().get(0);
            var g2 = (GridWidget) root.children().get(1);
            assertNotSame(g1, g2);
            assertNotSame(g1.children().get(0), g2.children().get(0));
            assertEquals(80f, bounds(g1.children().get(0)).width(), EPS);
            assertEquals(216f, bounds(g1.children().get(1)).width(), EPS);
            assertEquals(80f, bounds(g2.children().get(0)).width(), EPS);
            assertEquals(216f, bounds(g2.children().get(1)).width(), EPS);
        }
    }

    @Test
    void unboundedIntrinsicAndTrackValidation() {
        try (var ui = new UIRuntime()) {
            var nested = Grid.of(GridTrack.px(50f), GridTrack.fr(1f))
                    .columnGap(10f)
                    .rows(GridTrack.auto())
                    .cells(Box.empty().size(50f, 20f), Box.empty().size(90f, 30f));
            var wrapped = Flex.column(nested).materialize();
            ui.mount(wrapped);
            frame(ui, 400f, 200f);
            assertEquals(30f, bounds(wrapped.children().get(0)).height(), EPS);
        }

        try (var ui = new UIRuntime()) {
            var g = GridWidget.of(GridTrack.px(50f), GridTrack.fr(1f))
                    .columnGap(10f)
                    .children(new CountingBox(50f, 20f), new CountingBox(90f, 30f));
            var unbounded = new org.glavo.oruto.core.component.ContainerWidget() {
                @Override
                public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
                    var m = cx.layout(g, new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, constraints.maxHeight()));
                    cx.place(g, 0f, 0f);
                    Size s = constraints.constrain(new Size(m.width(), m.height()));
                    return LayoutMetrics.of(s.width(), s.height());
                }
            }.children(g);
            ui.mount(unbounded);
            frame(ui, 400f, 200f);
            assertEquals(150f, bounds(g).width(), EPS);
            assertEquals(30f, bounds(g).height(), EPS);
        }

        // Verify Row with bounded 400dp width expands Fr column to fill remaining space (400 - 50 - 10 = 340).
        try (var ui = new UIRuntime()) {
            var g = GridWidget.of(GridTrack.px(50f), GridTrack.fr(1f))
                    .columnGap(10f)
                    .children(new CountingBox(50f, 20f), new CountingBox(90f, 30f));
            var outer = org.glavo.oruto.core.widgets.RowWidget.create().children(g);
            ui.mount(outer);
            frame(ui, 400f, 200f);
            assertEquals(400f, bounds(g).width(), EPS);
            assertEquals(340f, bounds(g.children().get(1)).width(), EPS);
        }

        // Verify post-mount setter updates cleanly and triggers relayout.
        try (var ui = new UIRuntime()) {
            var g = GridWidget.of(GridTrack.px(50f), GridTrack.fr(1f))
                    .children(BoxWidget.create(), BoxWidget.create());
            ui.mount(g);
            frame(ui, 200f, 100f);
            g.columnGap(12f);
            frame(ui, 200f, 100f);
            assertEquals(62f, bounds(g.children().get(1)).x(), EPS);
        }

        assertThrows(IllegalArgumentException.class, () -> GridTrack.px(-1f));
        assertThrows(IllegalArgumentException.class, () -> GridTrack.fr(0f));
        assertThrows(IllegalArgumentException.class, () -> GridTrack.minmax(50f, 10f));
        assertThrows(IllegalArgumentException.class, () -> GridTrack.minmaxFr(10f, 0f));
        assertThrows(IllegalArgumentException.class, () -> GridTrack.repeat(0, GridTrack.fr(1f)));
        assertThrows(IllegalArgumentException.class, () -> GridPlacement.at(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> GridPlacement.span(0, 1));
    }
}
