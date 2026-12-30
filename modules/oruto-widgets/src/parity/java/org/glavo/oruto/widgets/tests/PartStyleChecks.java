package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

/// Runs the same pixel and state assertions against each theme's installed skins.
@NotNullByDefault
public abstract class PartStyleChecks {
    /// Track or unchecked background.
    private static final Color RED = Color.srgb(1, 0, 0);
    /// Indicator or checked background.
    private static final Color GREEN = Color.srgb(0, 1, 0);
    /// Thumb or checkmark.
    private static final Color BLUE = Color.srgb(0, 0, 1);
    /// Label or bubble.
    private static final Color PINK = Color.srgb(1, 0, 1);
    /// Bubble text.
    private static final Color CYAN = Color.srgb(0, 1, 1);

    /// Rectangular ink makes text samples independent of system fonts and hinting.
    private static final SceneRenderResources INK = new SceneRenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> {
        sink.moveTo(0, 0);
        sink.lineTo(size * .5f, 0);
        sink.lineTo(size * .5f, -size * .7f);
        sink.lineTo(0, -size * .7f);
        sink.closePath();
        return true;
    });

    /// Theme under test.
    protected abstract Theme theme();

    /// Uses deterministic metrics and immediate state changes.
    private Environment environment() {
        return Environment.empty().with(Theme.KEY, theme()).with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.REDUCED_MOTION, true);
    }

    /// Requires an opaque interior pixel in every requested color.
    private static void assertColors(HeadlessTestPlatform app, int @Unmodifiable ... colors) {
        try (var pixels = app.renderPixels(INK)) {
            var image = pixels.segment();
            var layout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
            for (int rgb : colors) {
                boolean found = false;
                for (long i = 0; i < image.byteSize(); i += 4) {
                    if (image.get(layout, i) == ((rgb << 8) | 255)) {
                        found = true;
                        break;
                    }
                }
                assertTrue(found, () -> "Missing color #" + Integer.toHexString(rgb));
            }
        }
    }

    /// Local overrides retain the control's default grab and drag cursors.
    @Test protected final void slider() {
        var slider = SliderWidget.of(0, 100, 1, 50).showValueBubble(true);
        slider.style(s -> s.part(SliderWidget.TRACK, p -> p.bg(RED))
                .part(SliderWidget.INDICATOR, p -> p.bg(GREEN)).part(SliderWidget.THUMB, p -> p.bg(BLUE))
                .part(SliderWidget.VALUE_BUBBLE, p -> p.bg(PINK).foreground(CYAN)));
        try (var app = HeadlessTestPlatform.create(new Size(180, 120), 1, Color.WHITE)) {
            app.mount(slider, environment());
            assertEquals(CursorShape.GRAB, slider.cursorShape(false, false));
            slider.setPseudoState(PseudoState.FOCUS_VISIBLE, true);
            slider.setPseudoState(PseudoState.PRESSED, true);
            app.commit();
            assertEquals(CursorShape.GRABBING, slider.cursorShape(false, false));
            assertColors(app, 0xff0000, 0x00ff00, 0x0000ff, 0xff00ff, 0x00ffff);
        }
    }

    /// The controlled boolean drives checked rules both on mount and on a subsequent signal write.
    @Test protected final void toggleSwitch() {
        var value = Signal.ofBoolean(true);
        var toggle = ToggleSwitchWidget.controlled("X", value, ignored -> {});
        toggle.style(s -> s.part(ToggleSwitchWidget.TRACK, p -> p.bg(RED).pseudo(PseudoState.CHECKED, c -> c.bg(GREEN)))
                .part(ToggleSwitchWidget.THUMB, p -> p.bg(BLUE)).part(ToggleSwitchWidget.LABEL, p -> p.foreground(PINK)));
        try (var app = HeadlessTestPlatform.create(new Size(180, 48), 1, Color.WHITE)) {
            app.mount(toggle, environment());
            assertColors(app, 0x00ff00, 0x0000ff, 0xff00ff);
            value.set(false);
            app.commit();
            assertColors(app, 0xff0000, 0x0000ff, 0xff00ff);
        }
    }

    /// Only the checked state enables the box override.
    @Test protected final void checkbox() {
        var value = Signal.of(CheckState.UNCHECKED);
        var box = CheckboxWidget.controlled("X", value, ignored -> {});
        box.style(s -> s.part(CheckboxWidget.BOX, p -> p.bg(RED).pseudo(PseudoState.CHECKED, c -> c.bg(GREEN)))
                .part(CheckboxWidget.CHECKMARK, p -> p.foreground(BLUE)).part(CheckboxWidget.LABEL, p -> p.foreground(PINK)));
        try (var app = HeadlessTestPlatform.create(new Size(180, 48), 1, Color.WHITE)) {
            app.mount(box, environment());
            assertColors(app, 0xff0000, 0xff00ff);
            value.set(CheckState.CHECKED);
            app.commit();
            assertColors(app, 0x00ff00, 0x0000ff, 0xff00ff);
        }
    }

    /// Both the filled and remaining portions show their independent brushes.
    @Test protected final void progressBar() {
        var bar = ProgressBarWidget.of(.5f);
        bar.style(s -> s.part(ProgressBarWidget.TRACK, p -> p.bg(RED)).part(ProgressBarWidget.INDICATOR, p -> p.bg(GREEN)));
        try (var app = HeadlessTestPlatform.create(new Size(180, 32), 1, Color.WHITE)) {
            app.mount(bar, environment());
            assertColors(app, 0xff0000, 0x00ff00);
        }
    }
}
