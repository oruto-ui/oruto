package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItemWidget;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Physical layout, flex allocation and baseline-sensitive cache invalidation.
@NotNullByDefault
final class LayoutEngineTest {
    /// Configures a headless logical viewport.
    private static UIRuntime viewport(float width, float height) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(width, height), 1, Color.TRANSPARENT);
        return ui;
    }

    /// Reads the last completed measurement.
    private static LayoutGeometry geometry(Widget widget) {
        return Objects.requireNonNull(widget.layoutGeometry());
    }

    /// Logical positions before device quantization.
    private static Rect bounds(Widget widget) {
        return geometry(widget).logicalBounds();
    }

    /// Gaps and fixed items consume space before proportional grow allocation.
    @Test
    void rowGrowthAndStretch() {
        try (var ui = viewport(100, 40)) {
            var a = BoxWidget.create().size(10, 8);
            var b = FlexItemWidget.grow(1).applyTo(BoxWidget.create().height(10));
            var c = new FlexItemWidget(3, 0, CrossAxisAlignment.STRETCH).applyTo(BoxWidget.create());
            var row = RowWidget.create().gap(5).crossAxisAlignment(CrossAxisAlignment.CENTER).children(a, b, c);
            ui.mount(row);
            ui.commitFrame(0);
            assertEquals(new Rect(0, 16, 10, 8), bounds(a));
            assertEquals(new Rect(15, 15, 20, 10), bounds(b));
            assertEquals(new Rect(40, 0, 60, 40), bounds(c));
            assertEquals(1, c.measureCount());
            FlexItemWidget.grow(1).applyTo(c);
            ui.commitFrame(1);
            assertEquals(40, bounds(b).width());
        }
    }

    /// A saturated child stops shrinking at zero and the others absorb the remaining deficit.
    @Test
    void weightedShrink() {
        try (var ui = viewport(100, 40)) {
            var a = new FlexItemWidget(0, 1, null).applyTo(BoxWidget.create().size(80, 10));
            var b = new FlexItemWidget(0, 3, null).applyTo(BoxWidget.create().size(80, 10));
            ui.mount(RowWidget.create().children(a, b));
            ui.commitFrame(0);
            assertEquals(65, bounds(a).width());
            assertEquals(35, bounds(b).width());
            assertEquals(1, a.measureCount());
            assertEquals(1, b.measureCount());
            ui.configureViewport(new Size(30, 40), 1, Color.TRANSPARENT);
            ui.commitFrame(1);
            assertEquals(30, bounds(a).width(), 0.001f);
            assertEquals(0, bounds(b).width());
        }
    }

    /// A tight shrink allocation does not erase the parent's separate intrinsic dependency.
    @Test
    void changedShrinkBasis() {
        try (var ui = viewport(100, 30)) {
            var a = new FlexItemWidget(0, 1, CrossAxisAlignment.STRETCH).applyTo(BoxWidget.create().width(30));
            var b = FlexItemWidget.grow(1).applyTo(BoxWidget.create().height(10));
            var row = RowWidget.create().children(a, b);
            ui.mount(row);
            ui.commitFrame(0);
            assertTrue(geometry(a).relayoutBoundary());
            assertEquals(70, bounds(b).width());
            a.width(50);
            ui.commitFrame(1);
            assertEquals(1, row.measureCount());
            assertEquals(50, bounds(b).width());
        }
    }

    /// Exhausted shrink probes fall back to the external space budget without losing children.
    @Test
    void shrinkBudget() {
        try (var ui = viewport(100, 30)) {
            ui.layoutEngine().setMaxIntrinsicSteps(0);
            var a = new FlexItemWidget(0, 1, null).applyTo(BoxWidget.create().size(200, 10));
            var b = new FlexItemWidget(0, 1, null).applyTo(BoxWidget.create().size(200, 10));
            ui.mount(RowWidget.create().children(a, b));
            ui.commitFrame(0);
            assertEquals(50, bounds(a).width());
            assertEquals(50, bounds(b).width());
            assertEquals(2, ui.layoutEngine().intrinsicFallbackCount());
            assertEquals(1, a.measureCount());
            assertEquals(1, b.measureCount());
        }
    }

    /// The styled gap remains a minimum under all spacing policies.
    @Test
    void columnDistribution() {
        for (var alignment : MainAxisAlignment.values()) {
            try (var ui = viewport(60, 90)) {
                var a = BoxWidget.create().size(30, 10);
                var b = BoxWidget.create().size(20, 10);
                ui.mount(ColumnWidget.create().mainAxisAlignment(alignment).crossAxisAlignment(CrossAxisAlignment.END)
                        .style(s -> s.gap(10)).children(a, b));
                ui.commitFrame(0);
                float start = switch (alignment) {
                    case START, SPACE_BETWEEN -> 0;
                    case CENTER -> 30;
                    case END -> 60;
                    case SPACE_EVENLY -> 20;
                    case SPACE_AROUND -> 15;
                };
                float second = switch (alignment) {
                    case START -> 20;
                    case CENTER -> 50;
                    case END, SPACE_BETWEEN -> 80;
                    case SPACE_EVENLY -> 60;
                    case SPACE_AROUND -> 65;
                };
                assertEquals(new Rect(30, start, 30, 10), bounds(a));
                assertEquals(new Rect(40, second, 20, 10), bounds(b));
            }
        }
    }

    /// Physical stack offsets follow alignment and padding reserves space inside explicit sizes.
    @Test
    void stackAndDecoration() {
        try (var ui = viewport(100, 80)) {
            var content = BoxWidget.create();
            var box = BoxWidget.create().size(60, 40).borderWidth(BorderWidth.dp(2))
                    .style(s -> s.paddingInline(3).paddingBlock(4)).child(content);
            var badge = StackWidget.offset(BoxWidget.create().size(10, 10), -3, 2);
            var stack = StackWidget.create().alignment(Alignment.BOTTOM_RIGHT).children(box, badge);
            ui.mount(stack);
            ui.commitFrame(0);
            assertEquals(new Rect(40, 40, 60, 40), bounds(box));
            assertEquals(new Rect(45, 46, 50, 28), bounds(content));
            assertEquals(new Rect(87, 72, 10, 10), bounds(badge));
            stack.alignment(Alignment.CENTER);
            ui.commitFrame(1);
            assertEquals(new Rect(25, 26, 50, 28), bounds(content));
            assertEquals(0, content.measureCount());
            assertEquals(new Rect(42, 37, 10, 10), bounds(badge));
        }
    }

    /// A fixed text rectangle isolates layout only when no parent consumes its moving baseline.
    @Test
    void tightTextBaselineInvalidation() {
        for (var align : List.of(CrossAxisAlignment.START, CrossAxisAlignment.BASELINE)) {
            try (var ui = viewport(180, 60)) {
                var text = TextWidget.of("AB").fonts(TestFonts.chain());
                text.fixedSize(100, 40).style(s -> s.fontSize(10));
                var sibling = BoxWidget.create().size(10, 4);
                var row = RowWidget.create().crossAxisAlignment(align).children(text, sibling);
                ui.mount(row);
                ui.commitFrame(0);
                boolean baseline = align == CrossAxisAlignment.BASELINE;
                assertEquals(!baseline, geometry(text).relayoutBoundary());
                float oldY = bounds(sibling).y();
                float oldBaseline = geometry(text).metrics().alphabeticBaseline();
                text.style(s -> s.fontSize(24));
                ui.commitFrame(1);
                assertEquals(1, text.measureCount());
                assertEquals(baseline ? 1 : 0, row.measureCount());
                float next = geometry(text).metrics().alphabeticBaseline();
                assertTrue(next > oldBaseline);
                if (baseline) {
                    assertEquals(next - oldBaseline, bounds(sibling).y() - oldY, 0.001f);
                } else {
                    assertEquals(0, sibling.measureCount());
                    assertEquals(oldY, bounds(sibling).y());
                }
            }
        }
    }

    /// Invalid inputs fail before altering retained geometry.
    @Test
    void invalidSizes() {
        assertThrows(IllegalArgumentException.class, () -> new BoxConstraints(1, 0, 1, 2));
        assertThrows(IllegalArgumentException.class, () -> new BoxConstraints(0, Float.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new FlexItemWidget(-1, 0, null));
        assertThrows(IllegalArgumentException.class, () -> BoxWidget.create().width(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> RowWidget.create().gap(-1));
        assertThrows(IllegalArgumentException.class, () -> BoxWidget.create().children(BoxWidget.create(), BoxWidget.create()));
    }

    /// A wide shrinkable child must never crush a trailing non-flexible sibling to zero.
    @Test
    void flexTrailingNonFlexNotCrushedByWideShrinkableChild() {
        var wide = new FlexItemWidget(0, 1, null).applyTo(BoxWidget.create().size(400, 20));
        var trailing = BoxWidget.create().size(80, 20);
        var row = RowWidget.create().children(wide, trailing);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 40), 1, Color.WHITE);
            ui.mount(row);
            ui.commitFrame(0);
            assertEquals(80f, bounds(trailing).width(), 0.5f);
            assertEquals(120f, bounds(wide).width(), 0.5f);
        }
    }
}
