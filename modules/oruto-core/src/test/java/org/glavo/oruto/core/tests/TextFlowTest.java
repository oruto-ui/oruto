package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.TextFlow;

import java.lang.foreign.ValueLayout;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.InlineAlignment;
import org.glavo.oruto.core.widgets.InlineItem;
import org.glavo.oruto.core.widgets.TextFlowWidget;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 109B {@link TextFlowWidget}, single-measure invariant, baseline alignment,
/// hit testing, truncation hiding, clipboard copyText, RTL, and repeat materialization.
@NotNullByDefault
final class TextFlowTest {
    private static Environment env(TextDirection dir) {
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.TEXT_DIRECTION, dir);
    }

    /// Counting inline leaf widget with configurable size, baseline, and pointer click handler.
    private static final class InlineChip extends Widget {
        final float w;
        final float h;
        final float baseline;
        final AtomicInteger measures = new AtomicInteger();
        final AtomicInteger clicks = new AtomicInteger();

        InlineChip(float w, float h, float baseline) {
            this.w = w;
            this.h = h;
            this.baseline = baseline;
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN) {
                    clicks.incrementAndGet();
                    cx.preventDefault();
                }
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            measures.incrementAndGet();
            var s = constraints.constrain(new Size(w, h));
            return new LayoutMetrics(s.width(), s.height(), baseline, Float.NaN);
        }
    }

    @Test
    void wrappingBaselineAlignmentSingleMeasureCopyTextAndClick() {
        var chip1 = new InlineChip(56f, 22f, 16f);
        var chip2 = new InlineChip(64f, 24f, 18f);
        var linkClicks = new AtomicInteger();

        var linkSpan = TextSpan.builder(" updated by ").onClick(linkClicks::incrementAndGet).build();
        var flow = TextFlowWidget.of(
                InlineItem.text("Status: "),
                InlineItem.embed(WidgetSpec.fromFactory(() -> chip1), InlineAlignment.BASELINE, "[LIVE]"),
                InlineItem.text(linkSpan),
                InlineItem.embed(WidgetSpec.fromFactory(() -> chip2), InlineAlignment.BASELINE, "@glavo"),
                InlineItem.text(" just now")
        );

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(180f, 300f), 1f, Color.WHITE);
            ui.mount(flow, env(TextDirection.LTR));
            ui.commitFrame(1L);

            // Strict single-measure invariant per embedded child widget.
            assertEquals(1, chip1.measures.get(), "Embedded chip1 must be measured strictly once");
            assertEquals(1, chip2.measures.get(), "Embedded chip2 must be measured strictly once");

            // Mixed wrapping places content across >= 2 lines.
            var layout = assertDoesNotThrow(() -> java.util.Objects.requireNonNull(flow.lastLayoutResult()));
            assertTrue(layout.lines().size() >= 2, "Expected narrow TextFlow to wrap onto multiple lines");
            assertEquals(2, layout.inlineEmbeds().size());

            // Baseline alignment: placed embed's top + chip.baseline == line.baseline within 0.5dp.
            var placed1 = layout.inlineEmbeds().get(0);
            var line1 = layout.lines().get(placed1.lineIndex());
            assertEquals(line1.baseline(), placed1.bounds().y() + chip1.baseline, 0.5f,
                    "BASELINE alignment must align child alphabeticBaseline to text line baseline");

            var placed2 = layout.inlineEmbeds().get(1);
            var line2 = layout.lines().get(placed2.lineIndex());
            assertEquals(line2.baseline(), placed2.bounds().y() + chip2.baseline, 0.5f,
                    "BASELINE alignment must align second child alphabeticBaseline to text line baseline");

            // Clipboard copy text substitutes every U+FFFC with declarative copyText.
            String copied = flow.copyText();
            assertEquals("Status: [LIVE] updated by @glavo just now", copied);
            assertFalse(copied.contains("\uFFFC"), "copyText must never leak U+FFFC");

            // Clicking directly inside chip1 hits the widget, not the paragraph link.
            float cx = placed1.bounds().x() + placed1.bounds().width() * 0.5f;
            float cy = placed1.bounds().y() + placed1.bounds().height() * 0.5f;
            ui.inputDispatcher().dispatch(new PointerEvent(
                    1, PointerKind.MOUSE, PointerAction.DOWN, cx, cy, 2L,
                    ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, chip1.clicks.get());
            assertEquals(0, linkClicks.get());

            // Smoke test CPU rendering produces non-empty output.
            var scene = java.util.Objects.requireNonNull(ui.lastScene());
            try (var pixels = PixelBuffer.allocateHeap(180, 300, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
                var target = CPURenderTarget.of(pixels.segment(), pixels.width(), pixels.height(), pixels.strideBytes(),
                        ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
                var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES);
                new CPURenderer().render(scene, target, resources);
                byte[] bytes = pixels.segment().toArray(ValueLayout.JAVA_BYTE);
                boolean nonWhite = false;
                for (int i = 0; i < bytes.length; i += 4) {
                    if ((bytes[i] & 0xFF) != 255 || (bytes[i + 1] & 0xFF) != 255 || (bytes[i + 2] & 0xFF) != 255) {
                        nonWhite = true;
                        break;
                    }
                }
                assertTrue(nonWhite, "CPU render of TextFlow must draw visible prose/widget pixels");
            }
        }
    }

    @Test
    void maxLinesHidesTruncatedEmbedsFromActiveChildren() {
        var first = new InlineChip(50f, 18f, 14f);
        var second = new InlineChip(50f, 18f, 14f);
        var flow = TextFlowWidget.of(
                InlineItem.text("First "),
                InlineItem.embed(WidgetSpec.fromFactory(() -> first), InlineAlignment.BASELINE, "[1]"),
                InlineItem.text(" plenty of filler prose forcing a second wrapped line "),
                InlineItem.embed(WidgetSpec.fromFactory(() -> second), InlineAlignment.BASELINE, "[2]")
        ).maxLines(1);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(160f, 200f), 1f, Color.WHITE);
            ui.mount(flow, env(TextDirection.LTR));
            ui.commitFrame(1L);

            var active = flow.activeChildren();
            assertTrue(active.contains(first), "Visible embed on line 0 must remain active");
            assertFalse(active.contains(second), "Truncated embed past maxLines must be excluded from activeChildren");
        }
    }

    @Test
    void rtlPlacementAndSpecRepeatMaterialization() {
        var spec = TextFlow.of(
                TextFlow.inlineText("Prefix "),
                TextFlow.inlineEmbed(Box.empty().size(30, 16), InlineAlignment.CENTER, "[ICON]"),
                TextFlow.inlineText(" Suffix")
        );

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 120f), 1f, Color.WHITE);
            var root = Flex.column(spec, spec).materialize();
            ui.mount(root, env(TextDirection.RTL));
            ui.commitFrame(1L);

            assertEquals(2, root.children().size());
            var f1 = assertInstanceOf(TextFlowWidget.class, root.children().get(0));
            var f2 = assertInstanceOf(TextFlowWidget.class, root.children().get(1));
            assertNotSame(f1, f2);
            assertNotSame(f1.activeChildren().get(1), f2.activeChildren().get(1));
            assertEquals("Prefix [ICON] Suffix", f1.copyText());
            var layout = java.util.Objects.requireNonNull(f1.lastLayoutResult());
            assertEquals(TextDirection.RTL, layout.resolvedBaseDirection());
            assertEquals(1, layout.inlineEmbeds().size());
        }
    }
}
