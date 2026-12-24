package cloud.oruto.core.tests;

import cloud.oruto.core.host.VirtualOutputHost;
import org.jetbrains.annotations.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.font.FontManager;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.render.cpu.CpuSurfacePresenter;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.spi.font.SystemFontCatalog;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.text.FontSlant;
import cloud.oruto.text.FontSynthesis;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Synthetic style projection on a test glyph whose left edge is vertical.
@NotNullByDefault
final class FauxObliquePolarityTest {
    /// Width leaves room for the overhang at the ascender.
    private static final int WIDTH = 80;

    /// Finds the first opaque pixel of the given scanline.
    private static int edge(MemorySegment pixels, int row) {
        for (int x = 0; x < WIDTH; x++) {
            if (pixels.get(ValueLayout.JAVA_BYTE, 4L * (row * WIDTH + x) + 3) == -1) return x;
        }
        return fail("Missing glyph ink at row " + row);
    }

    /// The sign of the shear must account for the flipped screen-space Y axis.
    @Test void topLeansRightAndBaselineStaysFixed() {
        var size = new Size(WIDTH, 64);
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UiRuntime()) {
            fonts.registerFace("Rectangle", TestFonts.face());
            var window = host.createWindow(new WindowDescriptor("Slant", size, false, false));
            var cpu = new CpuSurfacePresenter(new RenderResources(fonts.imageResolver(), fonts.outlineResolver()));
            var label = TextWidget.of("I");
            var root = Box.create().child(label);
            root.style(s -> s.fontFamily("Rectangle").fontSize(50).fontSlant(FontSlant.ITALIC)
                    .fontWeight(700).fontSynthesis(FontSynthesis.ALL));
            ui.configureViewport(size, 1, Color.TRANSPARENT);
            ui.mount(root, Environment.empty().with(Environment.FONT_MANAGER, fonts));
            ui.commitFrame(0);
            var layout = Objects.requireNonNull(label.lastLayoutResult());
            var run = layout.glyphRuns().getFirst();
            assertTrue(run.syntheticBold());
            assertEquals(.21255656f, run.syntheticObliqueSkew(), .0001f);
            assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), null));
            var pixels = window.lastPresentedPixels();
            int baseline = Math.round(layout.firstBaseline());
            int bottom = edge(pixels, baseline - 2);
            assertTrue(bottom <= 1);
            assertEquals(6, edge(pixels, baseline - 31) - bottom, 1);
        }
    }
}
