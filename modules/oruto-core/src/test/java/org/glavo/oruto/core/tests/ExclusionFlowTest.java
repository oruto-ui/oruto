package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.ExclusionFlow;
import org.glavo.oruto.core.widgets.RichText;
import org.glavo.oruto.core.widgets.Text;

import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.ExclusionFlowWidget;
import org.glavo.oruto.core.widgets.FloatingItem;
import org.glavo.oruto.core.widgets.RichTextWidget;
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

/// Comprehensive tests for Slice 107D declarative {@link ExclusionFlowWidget} and RTL float wrapping.
@NotNullByDefault
final class ExclusionFlowTest {
    private static final float EPS = 0.05f;

    private static Rect bounds(org.glavo.oruto.core.component.Widget w) {
        return Objects.requireNonNull(w.layoutGeometry()).logicalBounds();
    }

    @Test
    void leadingFloatWrapsRichTextSinglePassAndHonorsMinHeight() {
        String prose = "Oruto delivers magazine-grade editorial text wrapping around floating drop-caps and thumbnails without CSS float-clearing quirks. Once prose clears the floating obstacle height, lines expand naturally back to full container width.";
        var floatSpec = Box.empty().size(100f, 60f).background(Color.srgb(0.2f, 0.45f, 0.85f));
        var flowSpec = ExclusionFlow.of(
                RichText.of(List.of(TextSpan.of(prose))),
                FloatingItem.start(floatSpec, 12f, 8f)
        );

        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            var flow = (ExclusionFlowWidget) flowSpec.materialize();
            ui.configureViewport(new Size(320f, 300f), 1f, Color.WHITE);
            ui.mount(flow, env);
            ui.commitFrame(0);

            var floatWidget = flow.children().get(0);
            var bodyWidget = (RichTextWidget) flow.children().get(1);

            assertEquals(1, floatWidget.measureCount(), "Floating item must be measured strictly once");
            assertEquals(1, bodyWidget.measureCount(), "Body text must be measured strictly once");

            assertEquals(0f, bounds(floatWidget).x(), EPS);
            assertEquals(0f, bounds(floatWidget).y(), EPS);

            var layout = Objects.requireNonNull(bodyWidget.lastLayoutResult());
            assertTrue(layout.lines().getFirst().bounds().x() >= 112f - EPS,
                    "Top lines should clear 100dp float + 12dp inline margin");
            assertEquals(0f, layout.lines().getLast().bounds().x(), EPS,
                    "Bottom lines should expand back to full width");
        }

        // Short text shorter than float still yields total height >= float bottom.
        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            var shortFlow = (ExclusionFlowWidget) ExclusionFlow.of(
                    Text.of("Hi"),
                    FloatingItem.start(Box.empty().size(80f, 90f), 10f, 6f)
            ).materialize();
            ui.configureViewport(new Size(300f, 200f), 1f, Color.WHITE);
            ui.mount(shortFlow, env);
            ui.commitFrame(0);
            assertTrue(bounds(shortFlow).height() >= 90f - EPS,
                    "ExclusionFlow height must be at least float bottom height");
        }
    }

    @Test
    void rtlPlacesStartFloatOnRightAndRendersWithoutOverlap() {
        String prose = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma";
        var flowSpec = ExclusionFlow.of(
                Text.of(prose).fontSize(14f).color(Color.BLACK),
                FloatingItem.start(Box.empty().size(100f, 50f).background(Color.srgb(0.9f, 0.25f, 0.2f)), 10f, 6f)
        );

        var renderer = new CPURenderer();
        var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES);
        try (var ui = new UIRuntime();
             var pixels = PixelBuffer.allocateHeap(300, 140, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            var env = Environment.empty()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.TEXT_DIRECTION, TextDirection.RTL);
            var flow = (ExclusionFlowWidget) flowSpec.materialize();
            ui.configureViewport(new Size(300f, 140f), 1f, Color.WHITE);
            ui.mount(flow, env);
            ui.commitFrame(0);

            var floatWidget = flow.children().get(0);
            var bodyWidget = (TextWidget) flow.children().get(1);
            // Under RTL, FloatEdge.START sits at the right edge (x = 300 - 100 = 200).
            assertEquals(200f, bounds(floatWidget).x(), EPS);

            var firstLine = Objects.requireNonNull(bodyWidget.lastLayoutResult()).lines().getFirst().bounds();
            assertTrue(firstLine.maxX() <= 190f + EPS,
                    "RTL first line should stay left of float - margin (<= 190dp), was " + firstLine.maxX());

            var target = CPURenderTarget.of(pixels.segment(), 300, 140, pixels.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(Objects.requireNonNull(ui.lastScene()), target, resources);
            byte[] data = pixels.segment().toArray(ValueLayout.JAVA_BYTE);

            int nonWhite = 0;
            for (int i = 0; i < data.length; i += 4) {
                if ((data[i] & 0xFF) < 250 || (data[i + 1] & 0xFF) < 250 || (data[i + 2] & 0xFF) < 250) {
                    nonWhite++;
                }
            }
            assertTrue(nonWhite > 2000, "Expected visible float box and wrapped text pixels");
        }
    }
}
