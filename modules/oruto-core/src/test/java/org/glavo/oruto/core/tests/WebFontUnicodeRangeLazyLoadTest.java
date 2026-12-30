package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.*;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.text.*;
import java.lang.foreign.*;
import java.util.*;

/// Each fixture covers both characters. CSS ranges alone determine which supplier may run.
@NotNullByDefault
final class WebFontUnicodeRangeLazyLoadTest {
    @Test void opensOnlyMatchingSlices() throws Exception {
        try (var manager = new FontManager(new SystemFontCatalog(List.of(), Map.of()))) {
            int[] calls = new int[4];
            var ranges = List.of("U+00??", "U+04??", "U+4E??", "U+1F600");
            for (int i = 0; i < 4; i++) {
                int slot = i;
                var name = i == 0 ? "slice.woff" : "slice.woff2";
                try (var input = ClassLoader.getSystemResourceAsStream("org/glavo/oruto/core/tests/" + name)) {
                    var data = MemorySegment.ofArray(Objects.requireNonNull(input).readAllBytes());
                    manager.registerWebFont(new WebFontFaceSource("Slices", new FontStyle(400,5,false,false,false),
                            UnicodeRangeSet.parse(ranges.get(i)), 0, () -> {
                        calls[slot]++;
                        return data;
                    }));
                }
            }
            var chain = manager.resolveChain(List.of("Slices"), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.ROOT);
            assertArrayEquals(new int[4], calls);
            int latin = render(manager, "A");
            assertTrue(latin > 0);
            assertArrayEquals(new int[]{1,0,0,0}, calls);
            assertTrue(render(manager, "A\u4e00") > latin);
            assertNotEquals(chain.resolve(65).id(), chain.resolve(0x4e00).id());
            assertArrayEquals(new int[]{1,0,1,0}, calls);
            assertEquals(2, manager.loadedFaceCount());
        }
    }

    private static int render(FontManager manager, String value) {
        try (var host = new VirtualOutputHost(); var ui = new UiRuntime()) {
            var size = new Size(128, 56);
            var window = host.createWindow(new WindowDescriptor("Slices", size, false, false));
            var text = TextWidget.of(value).fontFamily("Slices");
            text.style(style -> style.fontSize(20));
            ui.configureViewport(size, 1, Color.TRANSPARENT);
            ui.mount(text, Environment.empty().with(Environment.FONT_MANAGER, manager));
            ui.commitFrame(1);
            var presenter = new CPUSurfacePresenter(new SceneRenderResources(manager.imageResolver(),
                    manager.outlineResolver(), manager.colorResolver()));
            assertTrue(presenter.present(window, Objects.requireNonNull(ui.lastScene()), (Rect) null));
            var pixels = window.lastPresentedPixels();
            int count = 0;
            for (long p = 3; p < pixels.byteSize(); p += 4) if (pixels.get(ValueLayout.JAVA_BYTE, p) != 0) count++;
            return count;
        }
    }
}
