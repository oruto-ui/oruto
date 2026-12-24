package cloud.oruto.core.tests;
import cloud.oruto.text.WritingMode;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.font.FontManager;
import cloud.oruto.core.host.VirtualOutputHost;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.render.cpu.CpuSurfacePresenter;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.spi.font.SystemFontCatalog;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.text.TextDecoration;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.text.TextOverflow;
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
             var host = new VirtualOutputHost(); var ui = new UiRuntime()) {
            var font = fonts.registerFace("Fixture", TestFonts.face());
            var window = host.createWindow(new WindowDescriptor("Text", size, false, false));
            var cpu = new CpuSurfacePresenter(new RenderResources(fonts.imageResolver(), fonts.outlineResolver(),
                    fonts.colorResolver()));
            var label = TextWidget.of(text).fontFamily("Fixture").maxLines(1).overflow(overflow)
                    .decoration(decoration);
            label.style(s -> s.fontSize(20).foreground(Color.BLACK));
            ui.configureViewport(size, 1, Color.WHITE);
            ui.mount(label, Environment.empty().with(Environment.FONT_MANAGER, fonts).with(Environment.WRITING_MODE, mode));
            ui.commitFrame(0);
            var layout = Objects.requireNonNull(label.lastLayoutResult());
            assertEquals(font, layout.glyphRuns().getFirst().fontId());
            assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), null));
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

}
