package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxDecorationBreak;
import org.glavo.oruto.core.widgets.InlineBoxStyle;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.core.widgets.TextSpan;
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
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Comprehensive tests for Slice 107C cross-line {@link InlineBoxStyle} rendering and layout padding.
@NotNullByDefault
final class InlineBoxStyleTest {
    private static final float EPS = 0.05f;

    @Test
    void inlineCodeReservesPaddingAndPreservesUtf16HitTesting() {
        var codeBg = Color.srgb(0.92f, 0.94f, 0.98f);
        var codeBorder = Color.srgb(0.65f, 0.70f, 0.80f);
        var boxStyle = InlineBoxStyle.code(codeBg, codeBorder, 4f).padding(6f, 2f);

        var plainSpans = List.of(
                TextSpan.of("Run "),
                TextSpan.of("gradlew check"),
                TextSpan.of(" now")
        );
        var boxedSpans = List.of(
                TextSpan.of("Run "),
                TextSpan.builder("gradlew check").boxStyle(boxStyle).build(),
                TextSpan.of(" now")
        );

        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            var plain = RichTextWidget.of(plainSpans);
            ui.configureViewport(new Size(600f, 80f), 1f, Color.WHITE);
            ui.mount(plain, env);
            ui.commitFrame(0);
            float plainWidth = Objects.requireNonNull(plain.lastLayoutResult()).lines().getFirst().bounds().width();

            var boxed = RichTextWidget.of(boxedSpans);
            ui.mount(boxed, env);
            ui.commitFrame(1);
            var layout = Objects.requireNonNull(boxed.lastLayoutResult());
            float boxedWidth = layout.lines().getFirst().bounds().width();

            // Must reserve at least 2 * 6dp = 12dp horizontal padding without injecting characters.
            assertTrue(boxedWidth >= plainWidth + 12f - EPS,
                    "Boxed width (" + boxedWidth + ") should exceed plain width (" + plainWidth + ") by >= 12dp");
            assertEquals("Run gradlew check now", boxed.text());

            assertEquals(1, boxed.spanBoxes().size());
            var spanBox = boxed.spanBoxes().getFirst();
            assertTrue(spanBox.drawLeftBorder());
            assertTrue(spanBox.drawRightBorder());
            assertEquals(CornerRadii.all(4f), spanBox.cornerRadii());

            // Hit-testing inside the boxed span maps accurately to the original UTF-16 offset.
            int codeStart = boxed.text().indexOf("gradlew");
            var sel = layout.selectionRects(codeStart, codeStart + "gradlew check".length()).getFirst();
            var pos = layout.hitTest(sel.x() + 0.5f, sel.y() + sel.height() * 0.5f);
            assertEquals(codeStart, pos.utf16Offset());
        }
    }

    @Test
    void wrappedInlineBoxSlicesOrClonesCornersAndBorders() {
        var bg = Brush.solid(Color.srgb(0.9f, 0.95f, 1f));
        var sliceStyle = new InlineBoxStyle(bg, Color.srgb(0.2f, 0.4f, 0.8f), 1f,
                CornerRadii.all(6f), 4f, 1f, BoxDecorationBreak.SLICE);
        var cloneStyle = sliceStyle.decorationBreak(BoxDecorationBreak.CLONE);

        String longCode = "alpha beta gamma delta epsilon zeta eta theta";
        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            ui.configureViewport(new Size(140f, 120f), 1f, Color.WHITE);

            var sliced = RichTextWidget.of(TextSpan.builder(longCode).boxStyle(sliceStyle).build());
            ui.mount(sliced, env);
            ui.commitFrame(0);
            var sliceBoxes = sliced.spanBoxes();
            assertTrue(sliceBoxes.size() >= 2, "Expected boxed span to wrap across multiple lines");

            var first = sliceBoxes.getFirst();
            var last = sliceBoxes.getLast();
            assertTrue(first.drawLeftBorder());
            assertFalse(first.drawRightBorder());
            assertEquals(6f, first.cornerRadii().topLeft(), EPS);
            assertEquals(0f, first.cornerRadii().topRight(), EPS);
            assertEquals(0f, first.cornerRadii().bottomRight(), EPS);
            assertEquals(6f, first.cornerRadii().bottomLeft(), EPS);

            assertFalse(last.drawLeftBorder());
            assertTrue(last.drawRightBorder());
            assertEquals(0f, last.cornerRadii().topLeft(), EPS);
            assertEquals(6f, last.cornerRadii().topRight(), EPS);
            assertEquals(6f, last.cornerRadii().bottomRight(), EPS);
            assertEquals(0f, last.cornerRadii().bottomLeft(), EPS);

            var cloned = RichTextWidget.of(TextSpan.builder(longCode).boxStyle(cloneStyle).build());
            ui.mount(cloned, env);
            ui.commitFrame(1);
            var cloneBoxes = cloned.spanBoxes();
            assertTrue(cloneBoxes.size() >= 2);
            for (var box : cloneBoxes) {
                assertTrue(box.drawLeftBorder());
                assertTrue(box.drawRightBorder());
                assertEquals(CornerRadii.all(6f), box.cornerRadii());
            }
        }
    }

    @Test
    void cpuRendererPaintsInlineBoxBackgroundAndBorderBehindGlyphs() {
        var boxStyle = InlineBoxStyle.code(Color.srgb(0.95f, 0.85f, 0.2f), Color.srgb(0.8f, 0.2f, 0.2f), 4f)
                .padding(6f, 2f);
        var renderer = new CPURenderer();
        var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES);

        byte[] plainBytes;
        byte[] boxedBytes;
        try (var ui = new UIRuntime();
             var pixels = PixelBuffer.allocateHeap(240, 60, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            ui.configureViewport(new Size(240f, 60f), 1f, Color.WHITE);
            ui.mount(RichTextWidget.of(TextSpan.of("Run "), TextSpan.of("code"), TextSpan.of(" now")), env);
            ui.commitFrame(0);
            var target = CPURenderTarget.of(pixels.segment(), 240, 60, pixels.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(Objects.requireNonNull(ui.lastScene()), target, resources);
            plainBytes = pixels.segment().toArray(ValueLayout.JAVA_BYTE);

            ui.mount(RichTextWidget.of(
                    TextSpan.of("Run "),
                    TextSpan.builder("code").boxStyle(boxStyle).build(),
                    TextSpan.of(" now")
            ), env);
            ui.commitFrame(1);
            renderer.render(Objects.requireNonNull(ui.lastScene()), target, resources);
            boxedBytes = pixels.segment().toArray(ValueLayout.JAVA_BYTE);
        }

        int changed = 0;
        for (int i = 0; i < plainBytes.length; i++) {
            if (plainBytes[i] != boxedBytes[i]) changed++;
        }
        assertTrue(changed > 200, "Inline box background and border should paint visibly distinct pixels");
    }
}
