package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.SkinRegistry;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.fluent2.Fluent2Tokens;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 116A full Fluent 2 skin coverage, icon rendering bug fixes,
/// TextInput bottom Accent focus bar, PopupChoice vertical pill, and dynamic density/accent resolution.
@NotNullByDefault
final class Fluent2SkinCompletenessTest {
    private static Environment env(Theme theme) {
        return theme.environment().with(Environment.REDUCED_MOTION, true);
    }

    private static <C extends Control<?, ?>> void assertDedicatedSkin(SkinRegistry skins, C control) {
        ControlSkin<C> fallback = new ControlSkin<>() {
            @Override
            public LayoutMetrics measure(C c, LayoutContext cx, BoxConstraints limits) {
                return LayoutMetrics.of(0f, 0f);
            }

            @Override
            public void paint(C c, Canvas canvas, Rect box, float scale) {}
        };
        assertNotSame(fallback, skins.create(control, fallback),
                () -> "Expected dedicated Fluent 2 skin for " + control.getClass().getName());
    }

    private static boolean containsColor(HeadlessTestPlatform h, Color target, int tolerance) {
        int tr = Math.round(target.toSRGB().c0() * 255f);
        int tg = Math.round(target.toSRGB().c1() * 255f);
        int tb = Math.round(target.toSRGB().c2() * 255f);
        try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
            var seg = px.segment();
            for (long i = 0; i < seg.byteSize(); i += 4) {
                int r = seg.get(ValueLayout.JAVA_BYTE, i) & 0xFF;
                int g = seg.get(ValueLayout.JAVA_BYTE, i + 1) & 0xFF;
                int b = seg.get(ValueLayout.JAVA_BYTE, i + 2) & 0xFF;
                if (Math.abs(r - tr) <= tolerance && Math.abs(g - tg) <= tolerance && Math.abs(b - tb) <= tolerance) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasNonUniformPixels(HeadlessTestPlatform h) {
        try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
            var seg = px.segment();
            var intLayout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
            int first = seg.get(intLayout, 0);
            for (long i = 4; i < seg.byteSize(); i += 4) {
                if (seg.get(intLayout, i) != first) return true;
            }
        }
        return false;
    }

    @Test
    void skinsRegistryResolvesAllControlClasses() {
        var skins = Fluent2Theme.skins();
        assertNotNull(Fluent2Theme.metrics());
        assertDedicatedSkin(skins, ActionButtonWidget.of("Save"));
        assertDedicatedSkin(skins, IconButtonWidget.of(StandardIcon.SEARCH, "Search", () -> {}));
        assertDedicatedSkin(skins, Button.of("Core", () -> {}));
        assertDedicatedSkin(skins, CheckboxWidget.of("Check"));
        assertDedicatedSkin(skins, RadioGroupWidget.of(List.of(new RadioOption<>("a", "A")), "a"));
        assertDedicatedSkin(skins, ToggleSwitchWidget.of("Switch", false));
        assertDedicatedSkin(skins, SliderWidget.of(0.0, 1.0, 0.1, 0.5));
        assertDedicatedSkin(skins, RangeSlider.of(0.0, 1.0, 0.1, 0.2, 0.8));
        assertDedicatedSkin(skins, ProgressBarWidget.of(0.5f));
        assertDedicatedSkin(skins, ProgressRingWidget.of(0.5f));
        assertDedicatedSkin(skins, SpinnerWidget.create());
        assertDedicatedSkin(skins, TextInput.of("hello"));
        assertDedicatedSkin(skins, TextEditorWidget.of("multiline"));
        assertDedicatedSkin(skins, TabsWidget.of(List.of(TabItem.of("a", "A", () -> TextInput.of(""))), "a").bar());
        assertDedicatedSkin(skins, SegmentedControlWidget.of(List.of(SegmentOption.of("a", "A")), "a"));
        assertDedicatedSkin(skins, BadgeWidget.of("3"));
        assertDedicatedSkin(skins, TagWidget.of("Tag"));
        assertDedicatedSkin(skins, ComboBoxWidget.of(List.of("Alpha"), "Alpha"));
        assertDedicatedSkin(skins, MenuWidget.of("Menu", List.of(MenuItem.of("Open", () -> {}))));
        assertDedicatedSkin(skins, ScrollBarWidget.vertical(200.0, 100.0, org.glavo.oruto.base.reactive.Signal.of(0.0), v -> {}));
        assertDedicatedSkin(skins, ButtonMatrixWidget.of(ButtonMatrixRow.labels("1", "2")));
        assertDedicatedSkin(skins, RatingWidget.of(3.0));
        assertDedicatedSkin(skins, PipsPagerWidget.of(5, org.glavo.oruto.base.reactive.Signal.ofInt(1), _ -> {}));
        assertDedicatedSkin(skins, PinInputWidget.of(6));
    }

    @Test
    void iconButtonAndActionButtonPaintIcons() {
        var theme = Fluent2Theme.light();
        try (var h = HeadlessTestPlatform.create(new Size(64, 64), 1f, Color.WHITE)) {
            var iconBtn = IconButtonWidget.of(StandardIcon.SEARCH, "Search", () -> {})
                    .controlStyle(ControlStyle.QUIET);
            h.mount(iconBtn, env(theme));
            assertTrue(hasNonUniformPixels(h), "Fluent2IconButtonSkin must paint its vector icon");
        }

        // Render without a font chain so onAccent pixels strictly prove icon painting.
        try (var h = HeadlessTestPlatform.create(new Size(160, 48), 1f, Color.WHITE)) {
            var actionBtn = ActionButtonWidget.of("Save")
                    .leadingIcon(StandardIcon.CHECK)
                    .trailingIcon(StandardIcon.CHEVRON_DOWN)
                    .variant(ControlVariant.ACCENT);
            h.mount(actionBtn, env(theme));
            assertTrue(containsColor(h, theme.palette().onAccent(), 16),
                    "Fluent2ActionButtonSkin must paint leading/trailing icons using active ink");
        }
    }

    @Test
    void focusedTextInputShowsBottomAccentBar() {
        var theme = Fluent2Theme.light();
        try (var h = HeadlessTestPlatform.create(new Size(220, 48), 1f, Color.WHITE)) {
            var input = TextInput.of("hello");
            h.mount(input, env(theme));
            input.setPseudoState(PseudoState.FOCUSED, true);
            h.commit();
            assertTrue(containsColor(h, theme.palette().accent(), 10),
                    "Focused Fluent 2 TextInput must render its 2dp rounded Accent bottom bar");
        }
    }

    @Test
    void comboBoxPopupRendersVerticalAccentSelectionPill() {
        var theme = Fluent2Theme.light();
        try (var h = HeadlessTestPlatform.create(new Size(240, 200), 1f, Color.WHITE)) {
            var combo = ComboBoxWidget.of(List.of("Alpha", "Beta", "Gamma"), "Beta");
            h.mount(combo, env(theme));
            combo.open();
            h.commit();
            assertTrue(containsColor(h, theme.palette().accent(), 10),
                    "Selected ComboBox item must render WinUI 3 vertical Accent selection pill");
        }
    }

    @Test
    void indeterminateProgressBarAndSpinnerRenderAcrossAppearances() {
        for (var theme : List.of(Fluent2Theme.light(), Fluent2Theme.dark(), Fluent2Theme.highContrast())) {
            try (var h = HeadlessTestPlatform.create(new Size(200, 48), 1f, theme.palette().canvas())) {
                var bar = ProgressBarWidget.indeterminate();
                h.mount(bar, env(theme));
                assertTrue(bar.usesIndependentIndicator() || hasNonUniformPixels(h));
            }
            try (var h = HeadlessTestPlatform.create(new Size(48, 48), 1f, theme.palette().canvas())) {
                var spinner = SpinnerWidget.create();
                h.mount(spinner, env(theme));
                assertTrue(hasNonUniformPixels(h), "Fluent2SpinnerSkin must paint ProgressRing arc");
            }
        }
    }

    @Test
    void customDensityAndAccentMaintainContrast() {
        var theme = Fluent2Theme.of(ThemeAppearance.DARK, Color.srgb(0.9f, 0.25f, 0.1f), Density.COMPACT);
        assertEquals(ThemeAppearance.DARK, theme.appearance());
        assertEquals(Density.COMPACT, theme.density());
        assertTrue(theme.height(ControlSize.M) <= Fluent2Theme.dark().height(ControlSize.M));
        assertTrue(org.glavo.oruto.theme.ThemeContrast.contrastRatio(theme.palette().accent(), theme.palette().onAccent()) >= 4.5f);
    }
}
