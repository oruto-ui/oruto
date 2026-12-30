package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BaselineKind;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Logical constraint transposition, baseline direction and shared absolute edges.
@NotNullByDefault
final class WritingModeAndSnappingTest {
    /// Verifies physical limits at the actual orthogonal handoff.
    @NotNullByDefault
    private static final class VerticalPane extends ContainerWidget {
        /// Expects inline flow down the short side of the pane.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            assertEquals(80, constraints.maxInline(cx.writingMode()));
            assertEquals(300, constraints.maxBlock(cx.writingMode()));
            return super.measure(cx, constraints);
        }
    }

    /// Last retained geometry.
    private static LayoutGeometry geometry(Widget widget) {
        return Objects.requireNonNull(widget.layoutGeometry());
    }

    /// The physical viewport stays fixed at an orthogonal writing-mode boundary.
    @Test
    void logicalConstraints() {
        var physical = BoxConstraints.tightFor(300, 80);
        for (var mode : List.of(WritingMode.VERTICAL_LR, WritingMode.VERTICAL_RL)) {
            assertEquals(80, physical.maxInline(mode));
            assertEquals(300, physical.maxBlock(mode));
            assertEquals(physical, BoxConstraints.fromLogical(mode, 80, 80, 300, 300));
            assertEquals(BaselineKind.CENTRAL, BaselineKind.defaultFor(mode));
        }
        assertEquals(300, physical.maxInline(WritingMode.HORIZONTAL_TB));
        assertEquals(BaselineKind.ALPHABETIC, BaselineKind.defaultFor(WritingMode.HORIZONTAL_TB));
    }

    /// The vertical text baselines share one X coordinate. Subsequent blocks follow column progression.
    @Test
    void verticalColumns() {
        for (var mode : List.of(WritingMode.VERTICAL_LR, WritingMode.VERTICAL_RL)) {
            try (var ui = new UIRuntime()) {
                ui.configureViewport(new Size(300, 80), 1, Color.TRANSPARENT);
                var first = TextWidget.of("A").fonts(TestFonts.chain());
                var second = TextWidget.of("B").fonts(TestFonts.chain());
                first.style(s -> s.fontSize(12));
                second.style(s -> s.fontSize(24));
                var line = FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.BASELINE)
                        .children(first, second);
                var next = BoxWidget.create().size(20, 40);
                var columns = FlexWidget.create(FlexDirection.BLOCK).children(line, next);
                var writing = Environment.empty().with(Environment.WRITING_MODE, mode);
                ui.mount(BoxWidget.create().child(new EnvironmentProvider(writing, new VerticalPane().children(columns))));
                ui.commitFrame(0);
                assertEquals(WritingMode.HORIZONTAL_TB, Objects.requireNonNull(ui.root()).environment()
                        .get(Environment.WRITING_MODE));
                var a = geometry(first);
                var b = geometry(second);
                assertEquals(mode, Objects.requireNonNull(first.lastLayoutResult()).writingMode());
                assertEquals(Objects.requireNonNull(first.lastLayoutResult()).firstBaseline(),
                        a.metrics().centralBaseline());
                assertTrue(a.metrics().hasBaseline(BaselineKind.CENTRAL));
                assertTrue(b.metrics().hasBaseline(BaselineKind.CENTRAL));
                assertEquals(a.logicalBounds().x() + a.metrics().centralBaseline(),
                        b.logicalBounds().x() + b.metrics().centralBaseline(), 0.0001f);
                assertTrue(b.logicalBounds().y() > a.logicalBounds().y());
                assertEquals(mode == WritingMode.VERTICAL_LR,
                        geometry(next).logicalBounds().x() > geometry(line).logicalBounds().x());
            }
        }
    }

    /// A logical RTL line follows the horizontal reading order.
    @Test
    void horizontalRtl() {
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(60, 20), 1, Color.TRANSPARENT);
            var a = BoxWidget.create().size(10, 10);
            var b = BoxWidget.create().size(20, 10);
            ui.mount(FlexWidget.create(FlexDirection.INLINE).children(a, b),
                    Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            ui.commitFrame(0);
            assertEquals(50, geometry(a).logicalBounds().x());
            assertEquals(30, geometry(b).logicalBounds().x());
        }
    }

    /// Each pair of neighbors shares one rounded device edge, including the final trailing edge.
    @Test
    void adjacentDeviceEdges() {
        for (int count : List.of(2, 3, 5)) {
            try (var ui = new UIRuntime()) {
                ui.configureViewport(new Size(10 * count, 10), 1.25f, Color.TRANSPARENT);
                Widget[] items = new Widget[count];
                for (int i = 0; i < count; i++) items[i] = BoxWidget.create().size(10, 10);
                ui.mount(RowWidget.create().children(items));
                ui.commitFrame(0);
                int edge = 0;
                for (int i = 0; i < count; i++) {
                    var geometry = geometry(items[i]);
                    var bounds = geometry.devicePixelBounds();
                    assertEquals(edge, bounds.x());
                    assertEquals(i % 2 == 0 ? 13 : 12, bounds.width());
                    assertEquals(edge / 1.25f, geometry.snappedLogicalBounds().x());
                    edge = bounds.right();
                }
                assertEquals(Math.round(12.5f * count), edge);
            }
        }
    }

    /// A physical hairline remains exactly one device pixel, unlike a dp-scaled border.
    @Test
    void hairline() {
        for (float scale : List.of(1.25f, 2f)) {
            var width = BorderWidth.physicalPixels(1);
            assertEquals(1, width.toDevicePixels(scale));
            assertEquals(1, width.toLogical(scale) * scale);
            assertEquals(scale, BorderWidth.dp(1).toDevicePixels(scale));
            try (var ui = new UIRuntime()) {
                ui.configureViewport(new Size(40, 40), scale, Color.TRANSPARENT);
                var child = BoxWidget.create();
                ui.mount(BoxWidget.create().borderWidth(width).child(child));
                ui.commitFrame(0);
                assertEquals(1, geometry(child).devicePixelBounds().x());
                assertEquals(1, geometry(child).devicePixelBounds().y());
            }
        }
    }

    /// Vertical-RL horizontal scroll views preserve the reading offset from the right edge.
    @Test
    void verticalRlScrollPreservesReadingPosition() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(300, 80);
            var scroll = ScrollViewWidget.of(child).fitHeight(true);
            ui.configureViewport(new Size(100, 80), 1, Color.TRANSPARENT);
            ui.mount(scroll, Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL));
            ui.commitFrame(0);
            assertEquals(200, scroll.scrollX());
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.SCROLL, 20, 20, 0, 0, 30, false, 0, 0, 0, 1,
                    ui.surfaceGeneration(), ui.commitVersion()));
            ui.commitFrame(1);
            assertEquals(170, scroll.scrollX());
            child.size(400, 80);
            ui.commitFrame(2);
            assertEquals(270, scroll.scrollX());
            scroll.scrollToStart();
            assertEquals(300, scroll.scrollX());
        }
    }
}
