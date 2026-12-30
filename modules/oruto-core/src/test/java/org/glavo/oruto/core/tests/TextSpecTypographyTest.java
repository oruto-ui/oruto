package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.ValueLayout;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.RichText;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.text.TextAutospace;
import org.glavo.oruto.text.TextSpacingTrim;
import org.glavo.oruto.text.TextWrapMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Integration tests verifying Slice 107B typography specs and CPU rendering output.
@NotNullByDefault
final class TextSpecTypographyTest {
    private static byte[] renderPixels(WidgetSpec spec, int width, int height) {
        var renderer = new CPURenderer();
        var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES);
        try (var ui = new UIRuntime();
             var pixels = PixelBuffer.allocateHeap(width, height, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            ui.configureViewport(new Size(width, height), 1f, Color.WHITE);
            ui.mount(spec.materialize(), env);
            ui.commitFrame(0);
            var scene = ui.lastScene();
            assertNotNull(scene);
            var target = CPURenderTarget.of(pixels.segment(), pixels.width(), pixels.height(), pixels.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(scene, target, resources);
            return pixels.segment().toArray(ValueLayout.JAVA_BYTE);
        }
    }

    @Test
    void textSpecAndRichTextSpecApplyTypographyAndRenderDistinctly() {
        String sample = "「Oruto25引擎测试」 Welcome to Oruto Desktop Framework";
        var defaultSpec = Text.of(sample).fontSize(18f).color(Color.BLACK);
        var enhancedSpec = Text.of(sample)
                .fontSize(18f)
                .color(Color.BLACK)
                .wrapMode(TextWrapMode.BALANCE)
                .autospace(TextAutospace.IDEOGRAPH_ALPHA_NUMERIC)
                .spacingTrim(TextSpacingTrim.TRIM_START)
                .firstLineIndent(16f)
                .wordSpacing(2f)
                .hangingPunctuation(true)
                .tabStops(TabStops.ofInterval(64f));

        byte[] defaultPixels = renderPixels(defaultSpec, 260, 120);
        byte[] enhancedPixels = renderPixels(enhancedSpec, 260, 120);

        int diffCount = 0;
        for (int i = 0; i < defaultPixels.length; i++) {
            if (defaultPixels[i] != enhancedPixels[i]) diffCount++;
        }
        assertTrue(diffCount > 0, "Typography-enhanced TextSpec should render visibly distinct pixels");

        var richSpec = RichText.of(List.of(TextSpan.of("「Oruto25引擎测试」")))
                .wrapMode(TextWrapMode.PRETTY)
                .autospace(TextAutospace.IDEOGRAPH_ALPHA_NUMERIC)
                .spacingTrim(TextSpacingTrim.TRIM_START)
                .firstLineIndent(16f)
                .wordSpacing(1f)
                .hangingPunctuation(true)
                .tabStops(TabStops.ofInterval(48f));
        try (var ui = new UIRuntime()) {
            var env = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
            ui.configureViewport(new Size(260, 120), 1f, Color.WHITE);
            var widget = (RichTextWidget) richSpec.materialize();
            ui.mount(widget, env);
            ui.commitFrame(0);
            assertNotNull(widget.lastLayoutResult());
            assertFalse(widget.lastLayoutResult().lines().isEmpty());
        }
    }
}
