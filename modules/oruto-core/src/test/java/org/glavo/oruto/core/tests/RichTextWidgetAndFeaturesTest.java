package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.*;
import java.lang.foreign.ValueLayout;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/// Exercises selection fragments, glyph projection and inline actions together.
@NotNullByDefault
final class RichTextWidgetAndFeaturesTest {
    /// Inherited glyphs and underlines follow the live foreground without recoloring explicit overrides.
    @Test void inheritedForegroundChanges() {
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var ui = new UIRuntime()) {
            fonts.registerFace("Fixture", TestFonts.face());
            var foreground = Signal.of(Color.BLACK);
            var accent = Color.srgb(1, 0, 0);
            var rich = RichTextWidget.of(TextSpan.builder("A").decoration(TextDecoration.UNDERLINE)
                    .children(TextSpan.builder("B").foreground(Color.BLACK).build(),
                            TextSpan.builder("A").decoration(TextDecoration.UNDERLINE.withColor(accent)).build())
                    .build());
            var root = BoxWidget.create().child(rich);
            root.style(s -> s.fontFamily("Fixture").bind(StyleKey.FOREGROUND, foreground::get));
            ui.configureViewport(new Size(100, 40), 1, Color.WHITE);
            ui.mount(root, Environment.empty().with(Environment.FONT_MANAGER, fonts));
            long frame = 0;
            for (var ink : List.of(Color.BLACK, Color.WHITE, Color.BLACK)) {
                foreground.set(ink);
                ui.commitFrame(frame++);
                var result = Objects.requireNonNull(rich.lastLayoutResult());
                var runs = result.positionedGlyphRuns();
                assertEquals(ink, runs.getFirst().color());
                assertEquals(Color.BLACK, runs.get(1).color());
                assertEquals(ink, runs.getLast().color());
                assertEquals(ink, result.decorations().getFirst().color());
                assertEquals(accent, result.decorations().getLast().color());
            }
        }
    }

    /// Asynchronous family registration must invalidate the shaped runs of an unchanged paragraph.
    @Test void lateFaceRegistration() {
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var ui = new UIRuntime()) {
            var initial = fonts.registerFace("Fallback", TestFonts.face());
            var rich = RichTextWidget.of(TextSpan.builder("A").fontFamily("Preferred", "Fallback").build());
            ui.configureViewport(new Size(100, 40), 1, Color.WHITE);
            ui.mount(rich, Environment.empty().with(Environment.FONT_MANAGER, fonts));
            ui.commitFrame(0);
            assertEquals(initial, Objects.requireNonNull(rich.lastLayoutResult()).glyphRuns().getFirst().fontId());

            var preferred = fonts.registerFace("Preferred", TestFonts.face());
            rich.markDirty(DirtyDomain.LAYOUT);
            ui.commitFrame(1);
            assertEquals(preferred, Objects.requireNonNull(rich.lastLayoutResult()).glyphRuns().getFirst().fontId());
        }
    }

    /// Clicks the second styled leaf and samples its background.
    @Test void link() {
        var size = new Size(100, 40);
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UIRuntime()) {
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
            var cpu = new CPUSurfacePresenter(new SceneRenderResources(fonts.imageResolver(), fonts.outlineResolver(), fonts.colorResolver()));
            assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), (Rect) null));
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
