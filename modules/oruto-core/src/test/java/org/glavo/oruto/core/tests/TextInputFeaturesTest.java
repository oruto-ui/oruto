package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import java.lang.foreign.ValueLayout;
import java.util.*;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.semantics.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@NotNullByDefault
final class TextInputFeaturesTest {
    @Test void placeholderPaintsOnlyWhileEmpty() {
        var size = new Size(120, 32);
        try (var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
             var host = new VirtualOutputHost(); var ui = new UiRuntime()) {
            fonts.registerFace("Fixture", TestFonts.face());
            var input = TextInput.create().chromeless(true).placeholder("AAA");
            input.fonts(fonts.resolveChain(List.of("Fixture"), 400, FontSlant.NORMAL, FontSynthesis.NONE, Locale.ROOT));
            input.style(s -> s.fontSize(20).foreground(Color.BLACK));
            var window = host.createWindow(new WindowDescriptor("Field", size, false, false));
            var cpu = new CPUSurfacePresenter(new SceneRenderResources(fonts.imageResolver(), fonts.outlineResolver(),
                    fonts.colorResolver()));
            ui.configureViewport(size, 1, Color.WHITE);
            ui.mount(input);
            for (int frame = 0; frame < 2; frame++) {
                ui.commitFrame(frame);
                assertTrue(cpu.present(window, Objects.requireNonNull(ui.lastScene()), (Rect) null));
                var pixels = window.lastPresentedPixels();
                int darkest = 255;
                for (int y = 0; y < 32; y++) {
                    for (int x = 22; x < 44; x++) {
                        int red = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, 4L * (y * 120 + x)));
                        darkest = Math.min(darkest, red);
                    }
                }
                if (frame == 0) {
                    assertTrue(darkest > 0 && darkest < 255);
                    assertEquals("", input.text());
                    input.requestText("A");
                } else assertEquals(255, darkest);
            }
        }
    }

    @Test void placeholderAndEditPolicy() {
        try (var ui = new UiRuntime()) {
            var input = TextInput.create().placeholder("Example").chromeless(true);
            ui.configureViewport(new Size(120, 22), 1, Color.WHITE);
            ui.mount(input);
            ui.commitFrame(0);
            assertEquals("", input.displayText());
            assertEquals("Example", input.placeholder());
            assertTrue(input.isChromeless());
            input.requestText("abc");
            assertEquals(3, input.selectionEndUTF16());
            input.readOnly(true);
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(input), true));
            input.select(0, 2);
            input.requestText("");
            assertFalse(input.acceptsEdits());
            assertFalse(input.performAction(null, SemanticAction.SET_TEXT, "other"));
            assertEquals("abc", input.text());
            assertEquals(2, input.selectionEndUTF16());
            assertNotEquals(0, input.semanticFlags(null) & SemanticFlag.READ_ONLY.mask());
            ui.commitFrame(1);
        }
    }

    @Test void controlledReplacement() {
        var value = Signal.of("old");
        var input = TextInput.controlled(value, value::set);
        input.requestText("new");
        assertEquals("new", value.peek());
        input.disabled(true);
        input.requestText("disabled");
        assertEquals("new", input.text());
    }
}
