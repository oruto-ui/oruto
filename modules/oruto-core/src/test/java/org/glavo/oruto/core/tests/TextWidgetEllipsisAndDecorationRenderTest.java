package org.glavo.oruto.core.tests;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.text.WritingMode;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.text.TextDecoration;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the complete path from widget styling through CPU presentation.
@NotNullByDefault
final class TextWidgetEllipsisAndDecorationRenderTest {
    /// Six advances of the test face at twenty logical units.
    private static final int WIDTH = 72;
    /// Space for ascenders, descenders and waves.
    private static final int HEIGHT = 32;

    /// Borrows the rendered RGBA pixels while the surface and its font are live.
    private static void render(String text, TextOverflow overflow, TextDecoration decoration,
                               BiConsumer<TextLayoutResult, MemorySegment> check) {
        render(text, overflow, decoration, WritingMode.HORIZONTAL_TB, check);
    }

    /// Renders one line in the requested writing mode.
    private static void render(String text, TextOverflow overflow, TextDecoration decoration, WritingMode mode,
                               BiConsumer<TextLayoutResult, MemorySegment> check) {
        var size = new Size(WIDTH, HEIGHT);
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UIRuntime()) {
            var font = fonts.registerFace("Fixture", TestFonts.face());
            var window = host.createWindow(new WindowDescriptor("Text", size, false, false));
            var cpu = new CPUSurfacePresenter(new SceneRenderResources(fonts.imageResolver(), fonts.outlineResolver(),
                    fonts.colorResolver()));
            var label = TextWidget.of(text).fontFamily("Fixture").maxLines(1).overflow(overflow)
                    .decoration(decoration);
            label.style(s -> s.fontSize(20).foreground(Color.BLACK));
            ui.configureViewport(size, 1, Color.WHITE);
            ui.mount(label, Environment.empty().with(Environment.FONT_MANAGER, fonts).with(Environment.WRITING_MODE, mode));
            ui.commitFrame(0);
            var layout = Objects.requireNonNull(label.lastLayoutResult());
            assertEquals(font, layout.glyphRuns().getFirst().fontId());
            assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), (Rect) null));
            check.accept(layout, window.lastPresentedPixels());
        }
    }

    /// Reads an unsigned channel from the virtual surface.
    private static int channel(MemorySegment pixels, int x, int y, int component) {
        return Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, 4L * (y * WIDTH + x) + component));
    }

    /// A marker replaces blank hanging spaces in an otherwise empty part of the row.
    @Test void ellipsis() {
        for (var overflow : TextOverflow.values()) {
            render("A     ABCDEFG", overflow, TextDecoration.NONE, (layout, pixels) -> {
                assertTrue(layout.truncated());
                assertEquals(1, layout.lines().size());
                int inkY = Math.round(layout.firstBaseline()) - 5;
                assertEquals(0, channel(pixels, 4, inkY, 0));
                for (int x = 16; x < 48; x += 12) {
                    assertEquals(overflow == TextOverflow.ELLIPSIS ? 0 : 255, channel(pixels, x, inkY, 0));
                }
            });
        }
    }

    /// Red ink through the blank region isolates decorations from glyph coverage.
    @Test void decorationPixels() {
        for (var preset : List.of(TextDecoration.UNDERLINE, TextDecoration.STRIKETHROUGH,
                TextDecoration.WAVY_UNDERLINE)) {
            var red = preset.withColor(Color.srgb(1, 0, 0)).withThicknessScale(1.5f);
            render("A  A", TextOverflow.CLIP, red, (layout, pixels) -> {
                var segment = layout.decorations().getFirst();
                assertEquals(preset.style(), segment.style());
                assertEquals(preset == TextDecoration.STRIKETHROUGH, segment.y() < layout.firstBaseline());
                int count = 0, minY = HEIGHT, maxY = -1;
                for (int y = 0; y < HEIGHT; y++) {
                    for (int x = 12; x < 36; x++) {
                        if (channel(pixels, x, y, 0) - channel(pixels, x, y, 1) < 25) continue;
                        count++;
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
                assertTrue(count >= 20, preset.toString());
                assertEquals(segment.y(), (minY + maxY + 1) / 2f, 1.5f);
                if (preset == TextDecoration.WAVY_UNDERLINE) assertTrue(maxY - minY >= 3);
            });
        }
    }

    /// A colored decoration follows the column rather than crossing it horizontally.
    @Test void verticalDecorationPixels() {
        for (var mode : List.of(WritingMode.VERTICAL_LR, WritingMode.VERTICAL_RL)) {
            for (var preset : List.of(TextDecoration.UNDERLINE, TextDecoration.STRIKETHROUGH,
                    TextDecoration.WAVY_UNDERLINE)) {
                var red = preset.withColor(Color.srgb(1, 0, 0)).withThicknessScale(1.5f);
                render("AA", TextOverflow.CLIP, red, mode, (layout, pixels) -> {
                    var mark = layout.decorations().getFirst();
                    int rows = 0;
                    for (int y = 0; y < HEIGHT; y++) {
                        for (int x = 0; x < WIDTH; x++) {
                            if (channel(pixels, x, y, 0) - channel(pixels, x, y, 1) < 25) continue;
                            assertEquals(mark.x(), x + .5f, 2 * mark.thickness() + 1);
                            rows++;
                            break;
                        }
                    }
                    assertTrue(rows >= 12, mode + " " + preset);
                });
            }
        }
    }

    /// Finds the first opaque pixel of the given scanline in a canvas of the given width.
    private static int firstOpaque(MemorySegment pixels, int width, int row) {
        for (int x = 0; x < width; x++) {
            if (pixels.get(ValueLayout.JAVA_BYTE, 4L * (row * width + x) + 3) == -1) return x;
        }
        return fail("Missing glyph ink at row " + row);
    }

    /// Synthetic oblique shear must lean the ascender right while keeping the baseline fixed.
    @Test void fauxObliqueTopLeansRightAndBaselineStaysFixed() {
        int width = 80;
        var size = new Size(width, 64);
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UIRuntime()) {
            fonts.registerFace("Rectangle", TestFonts.face());
            var window = host.createWindow(new WindowDescriptor("Slant", size, false, false));
            var cpu = new CPUSurfacePresenter(new SceneRenderResources(fonts.imageResolver(), fonts.outlineResolver()));
            var label = TextWidget.of("I");
            var root = BoxWidget.create().child(label);
            root.style(s -> s.fontFamily("Rectangle").fontSize(50).fontSlant(FontSlant.ITALIC)
                    .fontWeight(700).fontSynthesis(FontSynthesis.ALL));
            ui.configureViewport(size, 1, Color.TRANSPARENT);
            ui.mount(root, Environment.empty().with(Environment.FONT_MANAGER, fonts));
            ui.commitFrame(0);
            var layout = Objects.requireNonNull(label.lastLayoutResult());
            var run = layout.glyphRuns().getFirst();
            assertTrue(run.syntheticBold());
            assertEquals(.21255656f, run.syntheticObliqueSkew(), .0001f);
            assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), (Rect) null));
            var pixels = window.lastPresentedPixels();
            int baseline = Math.round(layout.firstBaseline());
            int bottom = firstOpaque(pixels, width, baseline - 2);
            assertTrue(bottom <= 1);
            assertEquals(6, firstOpaque(pixels, width, baseline - 31) - bottom, 1);
        }
    }

    /// Red coverage distinguishes underline pixels from black descender stem ink.
    @Test void underlineSkipInkDescenders() {
        for (boolean skip : new boolean[]{true, false}) {
            var underline = TextDecoration.UNDERLINE.withSkipInk(skip).withColor(Color.srgb(1, 0, 0)).withThicknessScale(2);
            var size = new Size(WIDTH, HEIGHT);
            try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
                 var host = new VirtualOutputHost(); var ui = new UIRuntime()) {
                var font = fonts.registerFace("Fixture", new TestFonts(true).build());
                var window = host.createWindow(new WindowDescriptor("Text", size, false, false));
                var cpu = new CPUSurfacePresenter(new SceneRenderResources(fonts.imageResolver(), fonts.outlineResolver(),
                        fonts.colorResolver()));
                var label = TextWidget.of("gpy").fontFamily("Fixture").maxLines(1).overflow(TextOverflow.CLIP)
                        .decoration(underline);
                label.style(s -> s.fontSize(20).foreground(Color.BLACK));
                ui.configureViewport(size, 1, Color.WHITE);
                ui.mount(label, Environment.empty().with(Environment.FONT_MANAGER, fonts));
                ui.commitFrame(0);
                var layout = Objects.requireNonNull(label.lastLayoutResult());
                assertEquals(font, layout.glyphRuns().getFirst().fontId());
                assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), (Rect) null));
                var pixels = window.lastPresentedPixels();
                var stroke = layout.decorations().getFirst();
                int y = Math.round(stroke.y());
                for (int x = 4; x < 36; x += 12) {
                    assertEquals(skip, channel(pixels, x, y, 0) == 0);
                    assertTrue(channel(pixels, x + 5, y, 1) < 255);
                }
            }
        }
    }

}
