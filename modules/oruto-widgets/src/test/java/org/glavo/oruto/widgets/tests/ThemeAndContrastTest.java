package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.editor.TextAreaWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.theme.*;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Checks presentation independently from the behavior and mount identity.
@NotNullByDefault
final class ThemeAndContrastTest {
    /// Relative luminance in linear sRGB.
    private static double luminance(Color color) {
        var c = color.toLinearSRGB();
        return .2126 * c.c0() + .7152 * c.c1() + .0722 * c.c2();
    }

    /// Symmetric WCAG contrast ratio.
    private static void contrast(Color a, Color b, double minimum) {
        double x = luminance(a), y = luminance(b);
        double ratio = (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
        assertTrue(ratio >= minimum, () -> a + " against " + b + " gives " + ratio);
    }

    /// Default foregrounds, button states and interactive outlines.
    @Test
    void contrast() {
        for (var t : List.of(Themes.light(), Themes.dark(), Themes.highContrast())) {
            var p = t.palette();
            double minimum = t == Themes.highContrast() ? 7 : 4.5;
            for (var bg : List.of(p.canvas(), p.surface(), p.surfaceElevated(), p.surfaceSubtle(),
                    p.surfaceHover(), p.surfaceActive(), p.selectionFill())) {
                contrast(p.textPrimary(), bg, minimum);
                contrast(p.textSecondary(), bg, minimum);
            }
            for (var bg : List.of(p.accent(), p.accentHover(), p.accentActive())) contrast(p.onAccent(), bg, minimum);
            for (var bg : List.of(p.negative(), p.negativeHover())) contrast(p.onNegative(), bg, minimum);
            for (var line : List.of(p.border(), p.borderStrong(), p.focusRing(), p.accent())) {
                contrast(line, p.surface(), 3);
                contrast(line, p.canvas(), 3);
            }
        }
    }

    /// Every scale adjusts type and layout together.
    @Test
    void scale() {
        var t = Themes.light();
        assertEquals(26, t.withDensity(Density.COMPACT).height(ControlSize.M));
        assertEquals(32, t.height(ControlSize.M));
        assertEquals(40, t.withDensity(Density.TOUCH).height(ControlSize.M));
        for (var size : ControlSize.values()) {
            assertTrue(t.withDensity(Density.COMPACT).fontSize(size) < t.fontSize(size));
            assertTrue(t.withDensity(Density.TOUCH).padding(size) > t.padding(size));
        }
        assertEquals(ThemeAppearance.HIGH_CONTRAST,
                Theme.from(Environment.empty().with(Environment.HIGH_CONTRAST, true)).appearance());
    }

    /// Host accessibility overrides and snapshot copies retain a custom palette family.
    @Test void customPaletteFamily() {
        var skins = SkinRegistry.EMPTY.with(ActionButtonWidget.class, Block::new);
        var custom = Themes.light().withPaletteResolver(appearance -> switch (appearance) {
            case LIGHT -> Themes.dark().palette();
            case DARK -> Themes.highContrast().palette();
            case HIGH_CONTRAST -> Themes.light().palette();
        }).withDensity(Density.TOUCH).withSkins(skins).withPalette(Themes.dark().palette());
        var env = Environment.empty().with(Theme.KEY, Theme.dynamic(Signal.of(custom)))
                .with(Environment.HIGH_CONTRAST, true).with(Environment.REDUCED_MOTION, true);
        var forced = Theme.from(env);
        assertSame(forced, Theme.from(env));
        assertEquals(ThemeAppearance.HIGH_CONTRAST, forced.appearance());
        assertSame(Themes.light().palette(), forced.palette());
        var dark = forced.withAppearance(ThemeAppearance.DARK);
        assertSame(Themes.highContrast().palette(), dark.palette());
        assertSame(ThemeMotion.REDUCED, dark.motion());
        assertSame(skins, dark.skins());
        assertEquals(Density.TOUCH, dark.density());
        assertSame(custom.metrics(), dark.metrics());
        assertSame(Themes.light().palette(), dark.withPaletteResolver(null).withAppearance(ThemeAppearance.LIGHT).palette());
    }

    /// Editor corners follow a live metric change while defaulting to the eight-unit baseline radius.
    @Test void editorChromeTracksThemeMetrics() {
        var base = Themes.light();
        var theme = Signal.of(base);
        var m = base.metrics();
        var custom = new ThemeMetrics(m.spacing(), 12, 14, 18, m.radiusFull(), m.hairline(), m.stroke(),
                m.focusRingWidth(), m.focusRingOffset(), m.elevationSm(), m.elevationMd(), m.elevationLg(),
                m.fontSm(), m.fontMd(), m.fontLg(), m.fontXl());
        var next = new Theme(base.appearance(), base.palette(), base.density(), custom, base.motion(), base.skins());
        var field = TextFieldWidget.of("Draft");
        var area = TextAreaWidget.create();
        try (var app = HeadlessTestPlatform.create(new Size(300, 180), 1, Color.WHITE)) {
            app.mount(ColumnWidget.create().children(field, area), Environment.empty().with(Theme.KEY, Theme.dynamic(theme)));
            assertEquals(CornerRadii.all(8), field.presented(StyleKey.CORNER_RADII));
            assertEquals(CornerRadii.all(8), area.presented(StyleKey.CORNER_RADII));
            app.runtime().runEventBatch(() -> theme.set(next));
            app.commit();
            assertEquals(CornerRadii.all(12), field.presented(StyleKey.CORNER_RADII));
            assertEquals(CornerRadii.all(12), area.presented(StyleKey.CORNER_RADII));
            assertEquals("Draft", field.text());
        }
    }

    /// Default Themes.light() uses the promoted visual skins, independent composition, and 16dp switch travel.
    @Test void defaultBaselineUsesPromotedSkinsAndGeometry() {
        var toggle = org.glavo.oruto.widgets.ToggleSwitchWidget.of("Sync", false);
        var progress = org.glavo.oruto.widgets.ProgressBarWidget.indeterminate();
        try (var app = HeadlessTestPlatform.create(new Size(240, 80), 1, Color.WHITE)) {
            app.mount(ColumnWidget.create().children(toggle, progress),
                    Environment.empty().with(Theme.KEY, Themes.light()));
            var geometry = assertInstanceOf(org.glavo.oruto.widgets.ToggleSwitchWidget.TrackGeometry.class, toggle.skin());
            assertEquals(16f, geometry.thumbTravel(toggle));
            assertInstanceOf(org.glavo.oruto.widgets.IndependentCompositionSkin.class, toggle.skin());
            assertInstanceOf(org.glavo.oruto.widgets.IndependentCompositionSkin.class, progress.skin());
            assertTrue(Themes.light().metrics().framedFields());
        }
        var applied = org.glavo.oruto.widgets.DefaultWidgetSkins.apply(Themes.light());
        assertSame(org.glavo.oruto.widgets.DefaultWidgetSkins.skins(), applied.skins());
        assertEquals(Themes.light().palette(), applied.palette());
    }

    /// Plain labels inherit the current palette while local themes and explicit ink remain independent.
    @Test void inheritedTextFollowsTheme() {
        var signal = Signal.of(Themes.light());
        var plain = TextWidget.of("Inherited");
        var muted = TextWidget.of("Custom").style(s -> s.foreground(Color.WHITE));
        var local = TextWidget.of("Local");
        var root = ColumnWidget.create().children(plain, muted, new EnvironmentProvider(Themes.light().environment(), local));
        try (var app = HeadlessTestPlatform.create(new Size(300, 150), 1, Color.WHITE)) {
            app.mount(root, Theme.dynamic(signal).environment().with(TextWidget.FONTS, TestFonts.chain()));
            var id = plain.mountId();
            for (var theme : List.of(Themes.dark(), Themes.highContrast(), Themes.light())) {
                app.runtime().runEventBatch(() -> signal.set(theme));
                app.commit();
                assertEquals(id, plain.mountId());
                assertEquals(theme.palette().textPrimary(), plain.presented(StyleKey.FOREGROUND));
                assertEquals(Color.WHITE, muted.presented(StyleKey.FOREGROUND));
                assertEquals(Themes.light().palette().textPrimary(), local.presented(StyleKey.FOREGROUND));
            }
        }
    }

    /// A local presentation switch changes pixels and dimensions without rebuilding its control.
    @Test
    void localTheme() {
        var signal = Signal.of(Themes.light());
        var clicks = new AtomicInteger();
        var outer = ActionButtonWidget.of("Outside", () -> {});
        var inner = ActionButtonWidget.of("Inside", clicks::incrementAndGet);
        inner.testTag("inside");
        var local = new EnvironmentProvider(Environment.empty().with(Theme.KEY, Theme.dynamic(signal)), inner);
        try (var app = HeadlessTestPlatform.create(new Size(300, 150), 1, Color.WHITE)) {
            app.mount(ColumnWidget.create().gap(12).children(outer, local));
            var id = inner.mountId();
            var behavior = inner.behavior();
            var initial = app.renderPNG(SceneRenderResources.EMPTY);
            app.runtime().runEventBatch(() -> signal.set(Themes.dark().withDensity(Density.TOUCH)));
            app.commit();
            assertSame(Themes.light(), outer.theme());
            assertEquals(ThemeAppearance.DARK, inner.theme().appearance());
            assertEquals(40, app.requireByTestTag("inside").bounds().height());
            assertFalse(Arrays.equals(initial, app.renderPNG(SceneRenderResources.EMPTY)));
            var skins = SkinRegistry.EMPTY.with(ActionButtonWidget.class, Block::new);
            app.runtime().runEventBatch(() -> signal.set(Themes.light().withSkins(skins)));
            app.commit();
            assertInstanceOf(Block.class, inner.skin());
            assertEquals(56, app.requireByTestTag("inside").bounds().width());
            assertSame(behavior, inner.behavior());
            assertEquals(id, inner.mountId());
            app.click(app.requireByTestTag("inside"));
            assertEquals(1, clicks.get());
        }
    }

    /// An intentionally plain application-defined visual treatment.
    @NotNullByDefault
    private static final class Block implements ControlSkin<ActionButtonWidget> {
        /// Uses fixed dimensions within host limits.
        @Override public LayoutMetrics measure(ActionButtonWidget control, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(56, 30));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints a colored block without changing the button's interaction logic.
        @Override public void paint(ActionButtonWidget control, Canvas canvas, Rect bounds, float scale) {
            canvas.fillRect(bounds, Brush.solid(Color.BLACK));
        }
    }

    /// All glyphs use cached geometry in the shared view box.
    @Test void icons() {
        for (var icon : org.glavo.oruto.widgets.icon.StandardIcon.values()) {
            var path = org.glavo.oruto.widgets.icon.VectorIcons.path(icon);
            assertSame(path, org.glavo.oruto.widgets.icon.VectorIcons.path(icon));
            assertFalse(path.isEmpty());
            var box = path.controlBounds();
            assertTrue(box.minX() >= 0 && box.minY() >= 0 && box.maxX() <= 16 && box.maxY() <= 16);
        }
    }

    /// IconWidget honors explicit StyleKey.FOREGROUND overrides and falls back to theme textPrimary otherwise.
    @Test void iconWidgetHonorsStyledForeground() {
        var custom = Color.argb8(0xffcc2244);
        var styled = org.glavo.oruto.widgets.icon.IconWidget.of(org.glavo.oruto.widgets.icon.StandardIcon.SEARCH);
        styled.style(s -> s.set(org.glavo.oruto.core.style.StyleKey.FOREGROUND, custom));
        var plain = org.glavo.oruto.widgets.icon.IconWidget.of(org.glavo.oruto.widgets.icon.StandardIcon.SEARCH);
        try (var app = HeadlessTestPlatform.create(new Size(120, 60), 1f, Color.BLACK)) {
            app.mount(ColumnWidget.create().children(styled, plain),
                    Environment.empty().with(Theme.KEY, Themes.dark()));
            var styledFills = new java.util.ArrayList<Color>();
            var plainFills = new java.util.ArrayList<Color>();
            styled.skin().paint(styled, new StrokeCaptureCanvas(styledFills), new Rect(0, 0, 16, 16), 1f);
            plain.skin().paint(plain, new StrokeCaptureCanvas(plainFills), new Rect(0, 0, 16, 16), 1f);
            assertEquals(custom, styledFills.getFirst());
            assertEquals(Themes.dark().palette().textPrimary(), plainFills.getFirst());
        }
    }

    /// Switching palette-only themes or updating Slider/Checkbox values must not re-measure layout.
    @Test void noLayoutThrashOnColorThemeAndControlValueChanges() {
        var theme = Signal.of(Themes.light());
        var sliderVal = Signal.of(25d);
        var checkVal = Signal.of(org.glavo.oruto.widgets.CheckState.UNCHECKED);
        var slider = org.glavo.oruto.widgets.SliderWidget.controlled(0, 100, 1, sliderVal, sliderVal::set);
        var checkbox = org.glavo.oruto.widgets.CheckboxWidget.controlled("Agree", checkVal, checkVal::set);
        var button = ActionButtonWidget.of("Go");
        var root = new EnvironmentProvider(
                Environment.empty().with(Theme.KEY, Theme.dynamic(theme)),
                ColumnWidget.create().children(button, slider, checkbox));
        try (var app = HeadlessTestPlatform.create(new Size(260, 160), 1f, Color.WHITE)) {
            app.mount(root);
            assertTrue(button.measureCount() > 0);
            assertTrue(slider.measureCount() > 0);
            assertTrue(checkbox.measureCount() > 0);

            app.runtime().runEventBatch(() -> theme.set(Themes.dark()));
            app.commit();
            assertEquals(0, button.measureCount());
            assertEquals(0, slider.measureCount());
            assertEquals(0, checkbox.measureCount());

            app.runtime().runEventBatch(() -> {
                sliderVal.set(75d);
                checkVal.set(org.glavo.oruto.widgets.CheckState.CHECKED);
            });
            app.commit();
            assertEquals(0, slider.measureCount());
            assertEquals(0, checkbox.measureCount());
        }
    }

    /// Minimal Canvas sink capturing strokePath solid colors for icon color assertions.
    @NotNullByDefault
    private static final class StrokeCaptureCanvas implements Canvas {
        private final java.util.List<Color> colors;
        StrokeCaptureCanvas(java.util.List<Color> colors) { this.colors = colors; }
        @Override public void withTransform(org.glavo.oruto.base.geometry.Affine t, java.util.function.Consumer<Canvas> b) { b.accept(this); }
        @Override public void withClip(Rect r, java.util.function.Consumer<Canvas> b) { b.accept(this); }
        @Override public void withClip(org.glavo.oruto.base.geometry.RoundedRect r, java.util.function.Consumer<Canvas> b) { b.accept(this); }
        @Override public void withClip(org.glavo.oruto.scene.Path p, org.glavo.oruto.scene.FillRule f, java.util.function.Consumer<Canvas> b) { b.accept(this); }
        @Override public void withLayer(org.glavo.oruto.scene.LayerSpec s, java.util.function.Consumer<Canvas> b) { b.accept(this); }
        @Override public void fillRect(Rect r, Brush b) {}
        @Override public void fillRoundedRect(org.glavo.oruto.base.geometry.RoundedRect r, Brush b) {}
        @Override public void strokeRoundedRect(org.glavo.oruto.base.geometry.RoundedRect r, float w, Brush b) {}
        @Override public void drawTriangleMesh(org.glavo.oruto.scene.TriangleMesh m) {}
        @Override public void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect r, org.glavo.oruto.scene.OpticalGlassSpec s) {}
        @Override public void drawShadow(org.glavo.oruto.base.geometry.RoundedRect r, org.glavo.oruto.scene.Shadow s) {}
        @Override public void fillPath(org.glavo.oruto.scene.Path p, org.glavo.oruto.scene.FillRule f, Brush b) {
            if (b instanceof org.glavo.oruto.scene.SolidBrush s) colors.add(s.color());
        }
        @Override public void strokePath(org.glavo.oruto.scene.Path p, org.glavo.oruto.scene.Stroke s, Brush b) {
            if (b instanceof org.glavo.oruto.scene.SolidBrush solid) colors.add(solid.color());
        }
        @Override public void drawImage(org.glavo.oruto.base.resource.ImageResourceId id, Rect d, @org.jetbrains.annotations.Nullable Rect s, org.glavo.oruto.scene.ImageSampling smp, float o) {}
        @Override public void drawGlyphRun(org.glavo.oruto.base.resource.GlyphRun r, float x, float y, Brush b) {}
        @Override public void drawDisplayList(org.glavo.oruto.scene.DisplayList child) {}
        @Override public void drawExternalSurface(org.glavo.oruto.base.resource.ExternalSurfaceId id, long rev, Rect d, org.glavo.oruto.scene.ImageSampling smp, float o) {}
    }
}
