package org.glavo.oruto.theme.spectrum2.tests;
import org.glavo.oruto.widgets.editor.TextAreaWidget;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.spectrum2.*;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.*;
import java.util.HashSet;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// External theme contracts exercised through the public widget and CPU rendering APIs.
@NotNullByDefault
final class Spectrum2ThemeTest {
    /// Relative luminance for opaque palette colors.
    private static double luminance(Color color) {
        var linear = color.toLinearSRGB();
        return .2126 * linear.c0() + .7152 * linear.c1() + .0722 * linear.c2();
    }

    /// Every accent has a distinct interactive ramp. Forced colors are shared across accents.
    @Test void palettesAndContrast() {
        var palettes = new HashSet<ThemePalette>();
        for (var appearance : Spectrum2Appearance.values()) {
            var accents = new HashSet<Color>();
            for (var accent : Spectrum2Accent.values()) {
                var theme = Spectrum2Theme.of(appearance, accent, Density.COMPACT);
                assertSame(Spectrum2Theme.metrics(), theme.metrics());
                assertSame(Spectrum2Theme.skins(), theme.skins());
                assertEquals(Density.COMPACT, theme.density());
                var p = theme.palette();
                if (appearance == Spectrum2Appearance.HIGH_CONTRAST) {
                    assertEquals(Spectrum2Theme.highContrast().palette(), p);
                } else {
                    assertTrue(palettes.add(p));
                    assertTrue(accents.add(p.accent()));
                }
                assertNotEquals(p.accent(), p.accentHover());
                assertNotEquals(p.accent(), p.accentActive());
                double fg = luminance(p.textPrimary()), bg = luminance(p.surface());
                double contrast = (Math.max(fg, bg) + .05) / (Math.min(fg, bg) + .05);
                assertTrue(contrast >= (appearance == Spectrum2Appearance.HIGH_CONTRAST ? 7 : 4.5),
                        () -> appearance + " " + accent + " contrast " + contrast);
            }
        }
        assertEquals(0xfff8f8f8, Spectrum2Theme.light().palette().canvas().toARGB8());
        assertEquals(0xff3b63fb, Spectrum2Theme.light().palette().accent().toARGB8());
        assertEquals(0xff4b75ff, Spectrum2Theme.dark().palette().accent().toARGB8());
        assertEquals(0xff111111, Spectrum2Theme.darkest().palette().canvas().toARGB8());
        assertEquals(0xffffd400, Spectrum2Theme.highContrast().palette().focusRing().toARGB8());
    }

    /// Explicit appearance changes and host overrides retain the pack, accent and dark surface choice.
    @Test void familySurvivesAppearanceChanges() {
        for (var accent : Spectrum2Accent.values()) {
            var light = Spectrum2Theme.light(accent);
            var dark = light.withAppearance(ThemeAppearance.DARK);
            assertEquals(Spectrum2Theme.dark(accent).palette(), dark.palette());
            assertSame(Spectrum2Theme.skins(), dark.skins());
            var forced = light.withAppearance(ThemeAppearance.HIGH_CONTRAST);
            assertEquals(Spectrum2Theme.highContrast().palette(), forced.palette());
            assertSame(Spectrum2Theme.skins(), forced.skins());
            assertEquals(light.palette(), forced.withAppearance(ThemeAppearance.LIGHT).palette());
            var deepest = Spectrum2Theme.darkest(accent);
            var host = Theme.from(Environment.empty().with(Theme.KEY, deepest)
                    .with(Environment.HIGH_CONTRAST, true).with(Environment.REDUCED_MOTION, true));
            assertEquals(forced.palette(), host.palette());
            assertSame(Spectrum2Theme.skins(), host.skins());
            assertEquals(deepest.palette(), host.withAppearance(ThemeAppearance.DARK).palette());
        }
    }

    /// Swaps complete theme families on the same mounted form, including an open overlay.
    @Test void hotSwap() {
        exercise(WritingMode.HORIZONTAL_TB, TextDirection.LTR);
    }

    /// Verifies logical layout and painting on reversed and vertical axes.
    @Test void alternateWritingModes() {
        exercise(WritingMode.HORIZONTAL_TB, TextDirection.RTL);
        exercise(WritingMode.VERTICAL_RL, TextDirection.LTR);
    }

    /// One row in the inherited writing mode.
    private static Widget row(Widget @Unmodifiable ... children) {
        return FlexWidget.create(FlexDirection.INLINE).gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(children);
    }

    /// Checks input, interaction state, layout and paint throughout a live theme sequence.
    private static void exercise(WritingMode mode, TextDirection direction) {
        var theme = Signal.of(Themes.light());
        var action = ActionButtonWidget.of("Save").leadingIcon(StandardIcon.CHECK);
        var icon = IconButtonWidget.of(StandardIcon.CLOSE, "Close", () -> {}).selected(true)
                .badgeDot(Signal.of(true), Tone.ACCENT);
        var check = CheckboxWidget.of("Sync");
        var radio = RadioGroupWidget.of(List.of(new RadioOption<>(0, "A", false), new RadioOption<>(1, "B", false)), 1);
        var toggle = ToggleSwitchWidget.of("Live", true);
        var slider = SliderWidget.of(0, 10, 1, 4).showTicks(true).showValueBubble(true);
        var progress = ProgressBarWidget.of(.6f);
        var spinner = SpinnerWidget.create();
        var segments = SegmentedControlWidget.of(List.of(SegmentOption.of(1, "One"), SegmentOption.of(2, "Two")), 1);
        var tabs = TabsWidget.of(List.of(TabItem.of(1, "First", () -> BadgeWidget.of("Page")),
                TabItem.of(2, "Next", SpinnerWidget::create)), 1);
        var combo = ComboBoxWidget.of(List.of("One", "Two"), "Two");
        var menu = MenuWidget.of("Edit", List.of(MenuItem.of("Save", () -> {})));
        var badge = BadgeWidget.of("Ready", Tone.POSITIVE).icon(StandardIcon.CHECK);
        var tag = TagWidget.of("Draft").removable(() -> {});
        var offset = Signal.of(40d);
        var scroll = ScrollBarWidget.horizontal(500, 100, offset, offset::set);
        var field = TextFieldWidget.create();
        var anchor = ActionButtonWidget.of("Details");
        var content = CheckboxWidget.of("Pinned", CheckState.INDETERMINATE);
        var popover = PopoverWidget.of(anchor, content).autoFocus(false);
        var root = FlexWidget.create(FlexDirection.BLOCK).gap(10).children(
                row(action, icon, check, radio, toggle), row(slider, progress, spinner, ProgressBarWidget.indeterminate()),
                row(segments, combo, menu, badge, tag), field, scroll, popover, tabs);
        var env = Environment.empty().with(Theme.KEY, Theme.dynamic(theme))
                .with(Environment.WRITING_MODE, mode).with(Environment.TEXT_DIRECTION, direction);
        try (var app = HeadlessTestPlatform.create(new Size(680, 680), 1, Color.TRANSPARENT)) {
            app.mount(root, env);
            assertNull(app.runtime().lastFailure());
            var focus = app.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(field.input()), true));
            app.pressKey(PhysicalKey.A, 0, "a");
            assertTrue(focus.requestFocus(new FocusTarget(check), true));
            app.pressKey(PhysicalKey.SPACE, 0, null);
            app.runtime().runEventBatch(popover::open);
            app.commit();
            @Unmodifiable List<Widget> controls = List.of(action, icon, check, radio, toggle, slider, progress,
                    spinner, segments, tabs, tabs.bar(), combo, menu, badge, tag, scroll, field, field.input(),
                    popover, anchor, content);
            @Unmodifiable List<MountId> ids = controls.stream().map(Widget::mountId).toList();
            @Unmodifiable List<ThemedControl<?>> atomic = controls.stream().filter(w -> w instanceof ThemedControl<?>)
                    .<ThemedControl<?>>map(w -> (ThemedControl<?>) w).toList();
            @Unmodifiable List<?> original = atomic.stream().map(ThemedControl::skin).toList();
            for (var next : List.of(Spectrum2Theme.light(), Spectrum2Theme.dark(Spectrum2Accent.PURPLE),
                    Spectrum2Theme.darkest(), Spectrum2Theme.highContrast(), Themes.light())) {
                app.runtime().runEventBatch(() -> theme.set(next));
                app.commit();
                assertNull(app.runtime().lastFailure());
                assertEquals(ids, controls.stream().map(Widget::mountId).toList());
                for (var w : controls) {
                    assertTrue(w.isMounted());
                    var bounds = requireNonNull(w.layoutGeometry()).logicalBounds();
                    assertTrue(Float.isFinite(bounds.x()) && Float.isFinite(bounds.y())
                            && Float.isFinite(bounds.width()) && Float.isFinite(bounds.height()));
                }
                for (int i = 0; i < atomic.size(); i++) {
                    var c = atomic.get(i);
                    assertSame(next, c.theme());
                    if (next == Themes.light()) assertSame(original.get(i), c.skin());
                    else assertNotSame(original.get(i), c.skin());
                }
                assertEquals("a", field.text());
                assertEquals(CheckState.CHECKED, check.state());
                assertTrue(popover.isOpen());
                try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                    assertTrue(pixels.byteSize() > 0);
                }
            }
        }
    }

    /// Reads a straight-alpha RGBA pixel independently of native byte order.
    private static int rgba(PixelBuffer pixels, int x, int y) {
        return pixels.segment().get(JAVA_INT_UNALIGNED.withOrder(java.nio.ByteOrder.BIG_ENDIAN),
                pixels.rowOffset(y) + x * 4L);
    }

    /// Field decoration appears behind the editor, with a rounded border and no change to default pixels.
    @Test void editorSurfacesFollowThePack() {
        for (var editor : List.<Widget>of(TextFieldWidget.create(), TextAreaWidget.create())) {
            var theme = Signal.of(Themes.light());
            try (var app = HeadlessTestPlatform.create(new Size(160, 48), 1, Color.TRANSPARENT)) {
                app.mount(editor, Environment.empty().with(Theme.KEY, Theme.dynamic(theme)));
                var mount = editor.mountId();
                for (var next : List.of(Spectrum2Theme.light(), Spectrum2Theme.dark(), Themes.light())) {
                    app.runtime().runEventBatch(() -> theme.set(next));
                    app.commit();
                    assertEquals(mount, editor.mountId());
                    try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                        assertEquals(0, rgba(pixels, 0, 0) & 255);
                        if (next == Themes.light()) {
                            assertEquals(0, rgba(pixels, 80, 0) & 255);
                            assertEquals(0, rgba(pixels, 80, 24) & 255);
                        } else {
                            assertEquals(next.palette().border().toRGBA8(), rgba(pixels, 80, 0));
                            assertEquals(next.palette().surface().toRGBA8(), rgba(pixels, 80, 24));
                        }
                    }
                }
            }
        }
    }

    /// The center proves the accent token and the transparent corner proves the pill silhouette.
    @Test void accentPillChangesPixels() {
        var theme = Signal.of(Themes.light());
        var button = ActionButtonWidget.of("").variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        try (var app = HeadlessTestPlatform.create(new Size(120, 40), 1, Color.TRANSPARENT)) {
            app.mount(button, Environment.empty().with(Theme.KEY, Theme.dynamic(theme)));
            try (var before = app.renderPixels(SceneRenderResources.EMPTY)) {
                app.runtime().runEventBatch(() -> theme.set(Spectrum2Theme.light()));
                app.commit();
                try (var after = app.renderPixels(SceneRenderResources.EMPTY)) {
                    assertEquals(0x3b63fbff, rgba(after, 60, 20));
                    assertEquals(255, rgba(before, 4, 4) & 255);
                    assertEquals(0, rgba(after, 4, 4) & 255);
                    int changed = 0;
                    for (int y = 0; y < after.height(); y++) {
                        for (int x = 0; x < after.width(); x++) {
                            if (rgba(before, x, y) != rgba(after, x, y)) changed++;
                        }
                    }
                    assertTrue(changed > after.width() * after.height() / 2);
                }
            }
        }
    }

    /// Spectrum 2 switch and indeterminate progress skins emit independent composition layers with zero active tickers.
    @Test void spectrum2CompositionOffload() {
        var toggle = ToggleSwitchWidget.of("Live");
        var progress = ProgressBarWidget.indeterminate();
        try (var app = HeadlessTestPlatform.create(new Size(240, 80), 1, Color.TRANSPARENT)) {
            app.mount(ColumnWidget.create().gap(8).children(toggle.testTag("s2-toggle"), progress),
                    Environment.empty().with(Theme.KEY, Spectrum2Theme.light()));
            assertEquals(0, app.runtime().activeTickers());
            assertTrue(requireNonNull(app.runtime().lastScene()).hasCompositionTracks());
            app.click(app.requireByTestTag("s2-toggle"));
            app.advanceTime(java.time.Duration.ofMillis(48));
            assertEquals(0, app.runtime().activeTickers());
            assertTrue(toggle.thumbPosition() > 0f && toggle.thumbPosition() < 1f);
            app.advanceTime(java.time.Duration.ofMillis(250));
            assertEquals(1f, toggle.thumbPosition());
        }
    }

    /// Appearance changes retain adaptive defaults.
    @Test void adaptivePolicy() {
        var theme = Spectrum2Theme.light();
        assertSame(AdaptivePolicy.SPECTRUM_2, theme.extension(AdaptivePolicy.class));
        assertSame(AdaptivePolicy.SPECTRUM_2, theme.withAppearance(ThemeAppearance.DARK).extension(AdaptivePolicy.class));
    }
}
