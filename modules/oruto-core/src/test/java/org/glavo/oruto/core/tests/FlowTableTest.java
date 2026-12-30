package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlowTable;
import org.glavo.oruto.core.widgets.Text;

import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.FlowTableWidget;
import org.glavo.oruto.core.widgets.FlowTableCell;
import org.glavo.oruto.core.widgets.FlowTableRow;
import org.glavo.oruto.core.widgets.TableLayoutMode;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Comprehensive tests for Slice 107C auto-column document {@link FlowTableWidget} and {@link FlowTableSpec}.
@NotNullByDefault
final class FlowTableTest {
    private static final float EPS = 0.05f;

    private static Rect bounds(Widget child) {
        return Objects.requireNonNull(child.layoutGeometry()).logicalBounds();
    }

    private static void frame(UIRuntime ui, float width, float height) {
        ui.configureViewport(new Size(width, height), 1f, Color.WHITE);
        ui.commitFrame(ui.commitVersion() + 1);
    }

    @NotNullByDefault
    private static final class CountingLeaf extends Widget {
        private final float minW, maxW, h;
        int localMeasures;

        CountingLeaf(float minW, float maxW, float h) {
            this.minW = minW;
            this.maxW = maxW;
            this.h = h;
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            localMeasures++;
            return LayoutMetrics.of(
                    Math.clamp(maxW, constraints.minWidth(), constraints.maxWidth()),
                    Math.clamp(h, constraints.minHeight(), constraints.maxHeight())
            );
        }

        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            return switch (kind) {
                case MIN_INLINE -> minW;
                case MAX_INLINE -> maxW;
                case MIN_BLOCK, MAX_BLOCK -> h;
            };
        }
    }

    @Test
    void autoColumnSizingKeepsCompactColumnsNarrowAndExpandsProse() {
        var table = FlowTableWidget.of(
                FlowTableRow.header(Text.of("ID"), Text.of("Short"), Text.of("Description")),
                FlowTableRow.cells(
                        Text.of("1"),
                        Text.of("OK"),
                        Text.of("A long descriptive paragraph that wraps cleanly across multiple lines inside the auto column")
                )
        ).cellPadding(8f, 6f).borderWidth(1f);

        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            ui.mount(table, env);
            frame(ui, 400f, 300f);

            var children = table.children();
            float idX = bounds(children.get(0)).x();
            float shortX = bounds(children.get(1)).x();
            float descX = bounds(children.get(2)).x();
            float idColW = shortX - idX;
            float shortColW = descX - shortX;
            float descColW = 400f - descX;

            assertTrue(idColW < 60f, "Compact ID column should stay < 60dp, was " + idColW);
            assertTrue(descColW > idColW + shortColW, "Prose column should receive the majority of width");
        }
    }

    @Test
    void colSpanAndRowSpanAvoidOverlapAndCalculateHeight() {
        var table = FlowTableWidget.of(
                FlowTableRow.of(
                        FlowTableCell.header(Box.empty().size(120f, 24f)).columnSpan(2),
                        FlowTableCell.header(Box.empty().size(60f, 24f))
                ),
                FlowTableRow.of(
                        FlowTableCell.of(Box.empty().size(60f, 60f)).rowSpan(2),
                        FlowTableCell.of(Box.empty().size(60f, 20f)),
                        FlowTableCell.of(Box.empty().size(60f, 20f))
                ),
                FlowTableRow.of(
                        FlowTableCell.of(Box.empty().size(60f, 25f)),
                        FlowTableCell.of(Box.empty().size(60f, 25f))
                )
        ).cellPadding(4f, 4f).borderWidth(1f).stretchToWidth(false);

        try (var ui = new UIRuntime()) {
            ui.mount(table);
            frame(ui, 400f, 300f);

            var c = table.children();
            var headerSpan = bounds(c.get(0));
            var sideSpan = bounds(c.get(2));
            var cell11 = bounds(c.get(3));
            var cell21 = bounds(c.get(5));

            assertTrue(headerSpan.maxY() < cell11.y(), "Header must sit above body row 1");
            assertTrue(sideSpan.maxX() < cell11.x(), "Row-spanning column 0 must not overlap column 1");
            assertTrue(cell11.maxY() < cell21.y(), "Body row 1 must sit above body row 2");
            assertTrue(bounds(table).height() >= 24f + 8f + 60f + 8f + 4f,
                    "Total height must accommodate spanning cell height plus padding and borders");
        }
    }

    @Test
    void singleMeasureInvariantHoldsForEveryCell() {
        var l1 = new CountingLeaf(30f, 40f, 20f);
        var l2 = new CountingLeaf(60f, 120f, 20f);
        var l3 = new CountingLeaf(40f, 80f, 30f);
        var l4 = new CountingLeaf(50f, 100f, 25f);

        WidgetSpec spec = FlowTable.of(
                FlowTableRow.of(
                        FlowTableCell.of(WidgetSpec.fromFactory(() -> l1)).columnSpan(2),
                        FlowTableCell.of(WidgetSpec.fromFactory(() -> l2))
                ),
                FlowTableRow.of(
                        FlowTableCell.of(WidgetSpec.fromFactory(() -> l3)),
                        FlowTableCell.of(WidgetSpec.fromFactory(() -> l4)).columnSpan(2)
                )
        );
        try (var ui = new UIRuntime()) {
            ui.mount(spec.materialize());
            frame(ui, 320f, 200f);
            for (var leaf : List.of(l1, l2, l3, l4)) {
                assertEquals(1, leaf.localMeasures, "Each cell must be measured strictly once");
                assertEquals(1, leaf.measureCount(), "LayoutEngine must invoke measure strictly once");
            }
        }
    }

    @Test
    void rtlReversesColumnsAndFlowTableSpecIsReusable() {
        var reusable = FlowTable.of(
                FlowTableRow.header(Text.of("A"), Text.of("B"), Text.of("C")),
                FlowTableRow.cells(Text.of("1"), Text.of("2"), Text.of("3"))
        ).layoutMode(TableLayoutMode.FIXED)
                .headerBackground(Brush.solid(Color.srgb(0.92f, 0.94f, 0.97f)))
                .stripeBackground(Brush.solid(Color.srgb(0.97f, 0.98f, 0.99f)))
                .borderColor(Color.srgb(0.75f, 0.78f, 0.84f));

        try (var ui = new UIRuntime()) {
            var env = Environment.empty()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.TEXT_DIRECTION, TextDirection.RTL);
            var root = Flex.column(reusable, reusable).gap(12f).materialize();
            ui.mount(root, env);
            frame(ui, 300f, 240f);

            var t1 = (FlowTableWidget) root.children().get(0);
            var t2 = (FlowTableWidget) root.children().get(1);
            assertNotSame(t1, t2);
            assertNotSame(t1.children().get(0), t2.children().get(0));

            // In RTL, column 0 sits on the right and column 2 on the left.
            assertTrue(bounds(t1.children().get(0)).x() > bounds(t1.children().get(1)).x());
            assertTrue(bounds(t1.children().get(1)).x() > bounds(t1.children().get(2)).x());
        }
    }

    @Test
    void cpuRendererDrawsCollapsedBordersAndStripedBackgrounds() {
        var spec = FlowTable.of(
                FlowTableRow.header(Text.of("Name"), Text.of("Value")),
                FlowTableRow.cells(Text.of("Alpha"), Text.of("100")),
                FlowTableRow.cells(Text.of("Beta"), Text.of("200"))
        ).headerBackground(Brush.solid(Color.srgb(0.85f, 0.90f, 0.98f)))
                .stripeBackground(Brush.solid(Color.srgb(0.95f, 0.96f, 0.98f)))
                .borderWidth(1f)
                .borderColor(Color.srgb(0.2f, 0.25f, 0.3f));

        var renderer = new CPURenderer();
        var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES);
        try (var ui = new UIRuntime();
             var pixels = PixelBuffer.allocateHeap(240, 120, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            ui.configureViewport(new Size(240f, 120f), 1f, Color.WHITE);
            ui.mount(spec.materialize(), env);
            ui.commitFrame(0);
            var target = CPURenderTarget.of(pixels.segment(), 240, 120, pixels.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(Objects.requireNonNull(ui.lastScene()), target, resources);
            byte[] data = pixels.segment().toArray(ValueLayout.JAVA_BYTE);

            int nonWhite = 0;
            for (int i = 0; i < data.length; i += 4) {
                int r = data[i] & 0xFF, g = data[i + 1] & 0xFF, b = data[i + 2] & 0xFF;
                if (r < 250 || g < 250 || b < 250) nonWhite++;
            }
            assertTrue(nonWhite > 500, "Styled FlowTable should render visible header, stripe, and border pixels");
        }
    }
}
