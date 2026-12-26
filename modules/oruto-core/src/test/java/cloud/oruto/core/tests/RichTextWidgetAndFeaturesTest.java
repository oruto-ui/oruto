package cloud.oruto.core.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.font.FontManager;
import cloud.oruto.core.host.VirtualOutputHost;
import cloud.oruto.core.input.*;
import cloud.oruto.core.widgets.*;
import cloud.oruto.render.cpu.*;
import cloud.oruto.spi.font.SystemFontCatalog;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.text.*;
import java.lang.foreign.ValueLayout;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/// Exercises selection fragments, glyph projection and inline actions together.
@NotNullByDefault
final class RichTextWidgetAndFeaturesTest {
    /// Clicks the second styled leaf and samples its background.
    @Test void link() {
        var size = new Size(100, 40);
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UiRuntime()) {
            fonts.registerFace("Fixture", TestFonts.face());
            var clicks = new AtomicInteger();
            var rich = RichTextWidget.of(TextSpan.builder("A").fontSize(20).children(
                    TextSpan.builder("B").foreground(Color.srgb(1, 0, 0)).background(Color.srgb(0, 1, 0))
                            .decoration(TextDecoration.UNDERLINE).onClick(clicks::incrementAndGet).build()).build());
            rich.style(s -> s.fontFamily("Fixture").fontFeature("tnum", 1).fontFeature("liga", 0));
            ui.configureViewport(size, 1, Color.WHITE);
            ui.mount(rich, Environment.empty().with(Environment.FONT_MANAGER, fonts));
            ui.commitFrame(0);
            var result = Objects.requireNonNull(rich.lastLayoutResult());
            assertEquals("AB", rich.semanticName());
            assertEquals(2, result.glyphRuns().size());
            assertEquals(2, result.positionedGlyphRuns().getLast().style().features().size());
            assertEquals(1, result.decorations().size());
            var window = host.createWindow(new WindowDescriptor("Text", size, false, false));
            var cpu = new CpuSurfacePresenter(new RenderResources(fonts.imageResolver(), fonts.outlineResolver(), fonts.colorResolver()));
            assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), null));
            var pixels = window.lastPresentedPixels();
            assertEquals(255, pixels.get(ValueLayout.JAVA_BYTE, 4 * (100 * 10 + 15)) & 255);
            assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 4 * (100 * 10 + 15) + 1) & 255);
            assertEquals(255, pixels.get(ValueLayout.JAVA_BYTE, 4 * (100 * 2 + 15) + 1) & 255);
            for (var action : List.of(PointerAction.MOVE, PointerAction.DOWN, PointerAction.UP)) {
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action,
                        16, 10, 1, ui.surfaceGeneration(), ui.commitVersion()));
            }
            assertEquals(CursorShape.POINTER, rich.cursorShape(false, false));
            assertEquals(1, clicks.get());
            var beforeHyphens = rich.lastLayoutResult();
            rich.hyphens(Hyphens.AUTO);
            ui.commitFrame(1);
            assertNotSame(beforeHyphens, rich.lastLayoutResult());
            ui.unmount();
            ui.commitFrame(2);
            assertNull(rich.lastLayoutResult());
        }
    }
}
