package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.theme.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Spectrum 2 themes using the host's font chain. All presets share one immutable skin registry.
@NotNullByDefault
public final class Spectrum2Theme {
    /// Shared control geometry, type scale and elevations in logical units.
    private static final ThemeMetrics METRICS = new ThemeMetrics(4, 8, 10, 16, 999,
            BorderWidth.physicalPixels(1), BorderWidth.dp(2), 2, 2,
            Shadow.outer(0, 1, 2, Color.argb8(0x26000000)),
            Shadow.outer(0, 4, 10, Color.argb8(0x33000000)),
            Shadow.outer(0, 8, 24, Color.argb8(0x47000000)), 12, 14, 16, 18);

    /// Exact-type registrations shared across all appearance and accent changes.
    private static final SkinRegistry SKINS = SkinRegistry.EMPTY
            .with(ActionButtonWidget.class, S2ActionButtonSkin::new)
            .with(IconButtonWidget.class, S2IconButtonSkin::new)
            .with(CheckboxWidget.class, S2CheckboxSkin::new)
            .with(Spectrum2Theme.<RadioGroupWidget<Object>>typed(RadioGroupWidget.class), S2RadioGroupSkin::new)
            .with(ToggleSwitchWidget.class, S2ToggleSwitchSkin::new)
            .with(SliderWidget.class, S2SliderSkin::new)
            .with(ProgressBarWidget.class, S2ProgressBarSkin::new)
            .with(SpinnerWidget.class, S2SpinnerSkin::new)
            .with(Spectrum2Theme.<SegmentedControlWidget<Object>>typed(SegmentedControlWidget.class), S2SegmentedControlSkin::new)
            .with(Spectrum2Theme.<TabsWidget.Bar<Object>>typed(TabsWidget.Bar.class), S2TabsBarSkin::new)
            .with(BadgeWidget.class, S2BadgeSkin::new)
            .with(TagWidget.class, S2TagSkin::new)
            .with(Spectrum2Theme.<ComboBoxWidget<Object>>typed(ComboBoxWidget.class), S2PopupChoiceSkin::new)
            .with(MenuWidget.class, S2PopupChoiceSkin<MenuWidget>::new)
            .with(ScrollBarWidget.class, S2ScrollBarSkin::new);

    /// Factories only.
    private Spectrum2Theme() {}

    /// Restores the erased type argument for skins that never depend on the model's value type.
    @SuppressWarnings("unchecked")
    private static <C extends ThemedControl<?>> Class<C> typed(Class<? super C> type) {
        return (Class<C>) type;
    }

    /// The shared control skin factories.
    public static SkinRegistry skins() { return SKINS; }

    /// Spectrum 2 dimensions and elevations.
    public static ThemeMetrics metrics() { return METRICS; }

    /// Light surfaces with the blue accent.
    public static Theme light() { return light(Spectrum2Accent.BLUE); }

    /// Light surfaces with the given accent.
    public static Theme light(Spectrum2Accent accent) {
        return of(Spectrum2Appearance.LIGHT, accent, Density.COMFORTABLE);
    }

    /// Dark surfaces with the blue accent.
    public static Theme dark() { return dark(Spectrum2Accent.BLUE); }

    /// Dark surfaces with the given accent.
    public static Theme dark(Spectrum2Accent accent) {
        return of(Spectrum2Appearance.DARK, accent, Density.COMFORTABLE);
    }

    /// Darkest surfaces with the blue accent.
    public static Theme darkest() { return darkest(Spectrum2Accent.BLUE); }

    /// Darkest surfaces with the given accent.
    public static Theme darkest(Spectrum2Accent accent) {
        return of(Spectrum2Appearance.DARKEST, accent, Density.COMFORTABLE);
    }

    /// Forced colors with a yellow focus indicator.
    public static Theme highContrast() {
        return of(Spectrum2Appearance.HIGH_CONTRAST, Spectrum2Accent.BLUE, Density.COMFORTABLE);
    }

    /// Creates a theme retaining its accent across host appearance changes. Darkest presets
    /// return to darkest when the host requests dark mode. Forced colors override all accents.
    public static Theme of(Spectrum2Appearance appearance, Spectrum2Accent accent, Density density) {
        Objects.requireNonNull(accent);
        var mode = switch (appearance) {
            case LIGHT -> ThemeAppearance.LIGHT;
            case DARK, DARKEST -> ThemeAppearance.DARK;
            case HIGH_CONTRAST -> ThemeAppearance.HIGH_CONTRAST;
        };
        var dark = appearance == Spectrum2Appearance.DARKEST ? appearance : Spectrum2Appearance.DARK;
        return new Theme(mode, Spectrum2Palettes.resolve(appearance, accent), density, METRICS, ThemeMotion.DEFAULT, SKINS)
                .withExtension(AdaptivePolicy.class, AdaptivePolicy.SPECTRUM_2)
                .withPaletteResolver(next -> Spectrum2Palettes.resolve(switch (next) {
                    case LIGHT -> Spectrum2Appearance.LIGHT;
                    case DARK -> dark;
                    case HIGH_CONTRAST -> Spectrum2Appearance.HIGH_CONTRAST;
                }, accent));
    }
}
