package cloud.oruto.core.tests;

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
final class UnderlineSkipInkRenderTest {
    /// Six advances of the test face at twenty logical units.
    private static final int WIDTH = 72;
    /// Space for ascenders, descenders and waves.
    private static final int HEIGHT = 32;

    /// Borrows the rendered RGBA pixels while the surface and its font are live.
    private static void render(String text, TextOverflow overflow, TextDecoration decoration,
                               BiConsumer<TextLayoutResult, MemorySegment> check) {
        var size = new Size(WIDTH, HEIGHT);
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UiRuntime()) {
            var font = fonts.registerFace("Fixture", new TestFonts(true).build());
            var window = host.createWindow(new WindowDescriptor("Text", size, false, false));
            var cpu = new CpuSurfacePresenter(new RenderResources(fonts.imageResolver(), fonts.outlineResolver(),
                    fonts.colorResolver()));
            var label = TextWidget.of(text).fontFamily("Fixture").maxLines(1).overflow(overflow)
                    .decoration(decoration);
            label.style(s -> s.fontSize(20).foreground(Color.BLACK));
            ui.configureViewport(size, 1, Color.WHITE);
            ui.mount(label, Environment.empty().with(Environment.FONT_MANAGER, fonts));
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


    /// Red coverage distinguishes underline pixels from black stem ink.
    @Test void descenders() {
        for (boolean skip : new boolean[]{true, false}) {
            var underline = TextDecoration.UNDERLINE.withSkipInk(skip).withColor(Color.srgb(1, 0, 0)).withThicknessScale(2);
            render("gpy", TextOverflow.CLIP, underline, (layout, pixels) -> {
                var stroke = layout.decorations().getFirst();
                int y = Math.round(stroke.y());
                for (int x = 4; x < 36; x += 12) {
                    assertEquals(skip, channel(pixels, x, y, 0) == 0);
                    assertTrue(channel(pixels, x + 5, y, 1) < 255);
                }
            });
        }
    }
}
