package org.glavo.oruto.theme.material3;

import org.glavo.oruto.theme.AdaptivePolicy;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.material3.color.DynamicSchemeResolver;
import org.glavo.oruto.theme.material3.color.ImageSeedExtractor;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ArcSliderWidget;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.CardSkin;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.HyperlinkButtonWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.ListItemSkin;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.PickerPopupSkin;
import org.glavo.oruto.widgets.PipsPagerWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.ProgressRingWidget;
import org.glavo.oruto.widgets.PullToRefreshIndicatorSkin;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.glavo.oruto.widgets.RatingWidget;
import org.glavo.oruto.widgets.ScrollBarWidget;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.TimePickerWidget;
import org.glavo.oruto.widgets.ToggleButtonWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.widgets.WheelPickerWidget;
import org.glavo.oruto.widgets.MultilineEditorControl;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.SkinRegistry;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeMetrics;
import org.glavo.oruto.theme.ThemeMotion;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 theme factories with HCT dynamic color tokens and appearance resolution.
@NotNullByDefault
public final class Material3Theme {
    /// Official Material Design 3 baseline purple seed color (`#6750A4`).
    public static final Color DEFAULT_SEED = Color.argb8(0xFF6750A4);

    /// Shared Material 3 logical dimensions and elevations.
    private static final ThemeMetrics METRICS = new ThemeMetrics(
            4f, 8f, 12f, 16f, 999f,
            BorderWidth.dp(1f), BorderWidth.dp(2f), 3f, 2f,
            Shadow.outer(0f, 1f, 3f, Color.argb8(0x24000000)),
            Shadow.outer(0f, 2f, 6f, Color.argb8(0x2E000000)),
            Shadow.outer(0f, 4f, 12f, Color.argb8(0x38000000)),
            12f, 14f, 16f, 22f,
            4f, 12f, Shadow.outer(0f, 1f, 3f, Color.argb8(0x24000000)), true);

    /// Shared control skin registry containing all 31 Material Design 3 control skins.
    private static final SkinRegistry SKINS = SkinRegistry.EMPTY
            .with(ActionButtonWidget.class, M3ActionButtonSkin::new)
            .with(HyperlinkButtonWidget.class, M3HyperlinkButtonSkin::new)
            .with(ToggleButtonWidget.class, M3ToggleButtonSkin::new)
            .with(SplitButtonWidget.Bar.class, M3SplitButtonSkin::new)
            .with(IconButtonWidget.class, M3IconButtonSkin::new)
            .with(Button.class, M3CoreButtonSkin::new)
            .with(CheckboxWidget.class, M3CheckboxSkin::new)
            .withRaw(RadioGroupWidget.class, M3RadioGroupSkin::new)
            .with(ToggleSwitchWidget.class, M3ToggleSwitchSkin::new)
            .withRaw(SegmentedControlWidget.class, M3SegmentedButtonSkin::new)
            .with(SliderWidget.class, M3SliderSkin::new)
            .with(ArcSliderWidget.class, M3ArcSliderSkin::new)
            .with(RangeSlider.class, M3RangeSliderSkin::new)
            .with(ProgressBarWidget.class, M3ProgressBarSkin::new)
            .with(ProgressRingWidget.class, M3ProgressRingSkin::new)
            .with(SpinnerWidget.class, M3SpinnerSkin::new)
            .with(TextInput.class, M3TextFieldSkin::new)
            .withBase(MultilineEditorControl.class, M3TextEditorSkin::new)
            .withRaw(TabsWidget.Bar.class, M3TabsBarSkin::new)
            .with(BadgeWidget.class, M3BadgeSkin::new)
            .with(TagWidget.class, M3ChipSkin::new)
            .withRaw(ComboBoxWidget.class, M3PopupChoiceSkin::new)
            .with(MenuWidget.class, M3PopupChoiceSkin<MenuWidget>::new)
            .with(ScrollBarWidget.class, M3ScrollBarSkin::new)
            .with(DividerWidget.class, M3DividerSkin::new)
            .with(org.glavo.oruto.widgets.ButtonMatrixWidget.class, M3ButtonMatrixSkin::new)
            .with(TimePickerWidget.Trigger.class, M3TimePickerTriggerSkin::new)
            .with(RatingWidget.class, M3RatingSkin::new)
            .with(PipsPagerWidget.class, M3PipsPagerSkin::new)
            .with(org.glavo.oruto.widgets.PinInputWidget.class, M3PinInputSkin::new)
            .withRaw(WheelPickerWidget.class, M3WheelPickerSkin::new);

    /// Factories only.
    private Material3Theme() {}

    /// Shared Material 3 control skin registry.
    public static SkinRegistry skins() { return SKINS; }

    /// Shared Material 3 dimensions and elevations.
    public static ThemeMetrics metrics() { return METRICS; }

    /// Preferred block extent shared by Material buttons and picker triggers at the current density.
    public static float controlHeight(Theme theme, ControlSize size) {
        return M3Drawing.height(theme, size);
    }

    /// Dynamic `TONAL_SPOT` MD3 light theme derived from `DEFAULT_SEED`.
    public static Theme light() { return light(DEFAULT_SEED); }

    /// Dynamic `TONAL_SPOT` MD3 light theme derived from `seed`.
    public static Theme light(Color seed) {
        return of(ThemeAppearance.LIGHT, seed, Material3SchemeVariant.TONAL_SPOT,
                0.0, Material3MotionScheme.STANDARD, Density.COMFORTABLE);
    }

    /// Dynamic `TONAL_SPOT` MD3 dark theme derived from `DEFAULT_SEED`.
    public static Theme dark() { return dark(DEFAULT_SEED); }

    /// Dynamic `TONAL_SPOT` MD3 dark theme derived from `seed`.
    public static Theme dark(Color seed) {
        return of(ThemeAppearance.DARK, seed, Material3SchemeVariant.TONAL_SPOT,
                0.0, Material3MotionScheme.STANDARD, Density.COMFORTABLE);
    }

    /// Dynamic `TONAL_SPOT` MD3 light high-contrast theme (`contrastLevel = 1.0`).
    public static Theme highContrast() {
        return highContrast(false);
    }

    /// Dynamic `TONAL_SPOT` MD3 dark high-contrast theme (`contrastLevel = 1.0`).
    public static Theme highContrastDark() {
        return highContrast(true);
    }

    /// Dynamic `TONAL_SPOT` MD3 high-contrast theme (`contrastLevel = 1.0`) with explicit polarity.
    public static Theme highContrast(boolean isDark) {
        return buildTheme(ThemeAppearance.HIGH_CONTRAST, isDark, DEFAULT_SEED, Material3SchemeVariant.TONAL_SPOT,
                1.0, Material3MotionScheme.STANDARD, Density.COMFORTABLE,
                Material3ShapeScale.DEFAULT, Material3TypeScale.DEFAULT);
    }

    /// Builds a Material 3 theme preserving its seed, variant, contrast, and motion across host appearance changes.
    public static Theme of(ThemeAppearance appearance, Color seed, Material3SchemeVariant variant,
                           double contrastLevel, Material3MotionScheme motion, Density density) {
        return buildTheme(appearance, appearance == ThemeAppearance.DARK, seed, variant, contrastLevel,
                motion, density, Material3ShapeScale.DEFAULT, Material3TypeScale.DEFAULT);
    }

    /// Extracts the primary vibrant seed color from `image` and generates a Material 3 theme.
    public static Theme fromImage(PixelBuffer image, ThemeAppearance appearance) {
        return fromImage(image, appearance, Material3SchemeVariant.CONTENT, 0.0,
                Material3MotionScheme.STANDARD, Density.COMFORTABLE);
    }

    /// Extracts a seed color from `image` with explicit scheme variant and full configuration.
    public static Theme fromImage(PixelBuffer image, ThemeAppearance appearance,
                                  Material3SchemeVariant variant, double contrastLevel,
                                  Material3MotionScheme motion, Density density) {
        List<Color> seeds = ImageSeedExtractor.extractSeeds(image, 1, DEFAULT_SEED);
        return of(appearance, seeds.getFirst(), variant, contrastLevel, motion, density);
    }

    /// Resolves the best Material 3 theme for {@code appearance}, honoring high-contrast, dark mode, and accent seed.
    public static Theme resolve(org.glavo.oruto.spi.host.SystemAppearance appearance) {
        Objects.requireNonNull(appearance, "appearance");
        boolean isDark = appearance.colorScheme() == org.glavo.oruto.spi.host.ColorScheme.DARK;
        if (appearance.highContrast()) return highContrast(isDark);
        Color accent = appearance.accentColor();
        return accent != null ? (isDark ? dark(accent) : light(accent)) : (isDark ? dark() : light());
    }

    /// Generates a Material 3 theme from the host environment's appearance and dynamic accent color when available.
    public static Theme systemDynamic(Environment env) {
        Objects.requireNonNull(env, "env");
        var sys = env.get(Environment.SYSTEM_APPEARANCE);
        ThemeAppearance appearance = sys.highContrast()
                ? ThemeAppearance.HIGH_CONTRAST
                : sys.colorScheme() == org.glavo.oruto.spi.host.ColorScheme.DARK
                        ? ThemeAppearance.DARK
                        : ThemeAppearance.LIGHT;
        return systemDynamic(env, appearance, Material3SchemeVariant.TONAL_SPOT,
                0.0, Material3MotionScheme.STANDARD, Density.COMFORTABLE);
    }

    /// Generates a Material 3 theme from the host environment's dynamic accent color with explicit options.
    public static Theme systemDynamic(Environment env, ThemeAppearance appearance,
                                      Material3SchemeVariant variant, double contrastLevel,
                                      Material3MotionScheme motion, Density density) {
        Objects.requireNonNull(env);
        @org.jetbrains.annotations.Nullable Color accent = env.get(Environment.SYSTEM_ACCENT_COLOR);
        if (accent == null) {
            accent = env.get(Environment.SYSTEM_APPEARANCE).accentColor();
        }
        return of(appearance, accent != null ? accent : DEFAULT_SEED, variant, contrastLevel, motion, density);
    }

    /// Creates a mutable fluent builder for custom Material 3 themes.
    public static Builder builder() {
        return new Builder();
    }

    /// Constructs the immutable `Theme` carrying `Material3Tokens` and an appearance resolver.
    private static Theme buildTheme(ThemeAppearance appearance, boolean isDark, Color seed,
                                    Material3SchemeVariant variant, double contrastLevel,
                                    Material3MotionScheme motion, Density density,
                                    Material3ShapeScale shapes, Material3TypeScale typography) {
        Objects.requireNonNull(appearance);
        Objects.requireNonNull(seed);
        Objects.requireNonNull(variant);
        Objects.requireNonNull(motion);
        Objects.requireNonNull(density);
        Objects.requireNonNull(shapes);
        Objects.requireNonNull(typography);
        double effectiveContrast = appearance == ThemeAppearance.HIGH_CONTRAST
                ? 1.0 : Math.clamp(contrastLevel, -1.0, 1.0);
        Material3ColorScheme scheme = DynamicSchemeResolver.resolve(seed, variant, isDark, effectiveContrast);
        Material3Tokens tokens = new Material3Tokens(scheme, shapes, typography, motion, variant, effectiveContrast, seed);
        ThemeMotion themeMotion = motion == Material3MotionScheme.REDUCED
                ? ThemeMotion.REDUCED
                : new ThemeMotion(motion.defaultSpatial(),
                        new TweenTransition(200_000_000L, Material3MotionScheme.EASING_STANDARD));
        Theme theme = new Theme(appearance, scheme.toThemePalette(isDark), density, METRICS, themeMotion, SKINS)
                .withExtension(AdaptivePolicy.class, AdaptivePolicy.MATERIAL_3)
                .withExtension(Indication.class, M3Indication.INSTANCE)
                .withExtension(CardSkin.class, M3CardSkin.INSTANCE)
                .withExtension(ListItemSkin.class, M3ListItemSkin.INSTANCE)
                .withExtension(PickerPopupSkin.class, M3PickerPopupSkin.INSTANCE)
                .withExtension(PullToRefreshIndicatorSkin.class, M3PullToRefreshIndicatorSkin.INSTANCE)
                .withExtension(Material3Tokens.class, tokens);
        return theme.withAppearanceResolver(next -> buildTheme(
                next,
                next == ThemeAppearance.HIGH_CONTRAST ? isDark : next == ThemeAppearance.DARK,
                seed, variant,
                next == ThemeAppearance.HIGH_CONTRAST ? 1.0 : contrastLevel,
                motion, density, shapes, typography));
    }

    /// Fluent builder for configuring a Material Design 3 `Theme`.
    @NotNullByDefault
    public static final class Builder {
        /// Theme appearance polarity.
        private ThemeAppearance appearance = ThemeAppearance.LIGHT;
        /// Explicit dark/light polarity (preserved when `appearance` is `HIGH_CONTRAST`).
        private boolean dark;
        /// Seed color fed into HCT tonal generation.
        private Color seed = DEFAULT_SEED;
        /// Dynamic scheme variant.
        private Material3SchemeVariant variant = Material3SchemeVariant.TONAL_SPOT;
        /// Continuous contrast level (`-1.0..1.0`).
        private double contrastLevel;
        /// Motion scheme.
        private Material3MotionScheme motion = Material3MotionScheme.STANDARD;
        /// Interactive target density.
        private Density density = Density.COMFORTABLE;
        /// Shape corner radius scale.
        private Material3ShapeScale shapes = Material3ShapeScale.DEFAULT;
        /// Typography scale.
        private Material3TypeScale typography = Material3TypeScale.DEFAULT;

        /// Creates a builder initialized to baseline MD3 light defaults.
        private Builder() {}

        /// Sets the theme appearance polarity.
        ///
        /// Updating `appearance` to `LIGHT` or `DARK` also sets the explicit polarity flag;
        /// call `dark(boolean)` afterwards to select dark high contrast.
        public Builder appearance(ThemeAppearance value) {
            appearance = Objects.requireNonNull(value);
            if (value != ThemeAppearance.HIGH_CONTRAST) {
                dark = value == ThemeAppearance.DARK;
            }
            return this;
        }

        /// Sets the explicit dark/light polarity used when generating color roles, including `HIGH_CONTRAST`.
        public Builder dark(boolean value) {
            dark = value;
            return this;
        }

        /// Sets the HCT seed color.
        public Builder seed(Color value) {
            seed = Objects.requireNonNull(value);
            return this;
        }

        /// Sets the dynamic scheme variant.
        public Builder variant(Material3SchemeVariant value) {
            variant = Objects.requireNonNull(value);
            return this;
        }

        /// Sets the continuous contrast level (`-1.0..1.0`).
        public Builder contrastLevel(double value) {
            contrastLevel = Math.clamp(value, -1.0, 1.0);
            return this;
        }

        /// Sets the motion scheme (`STANDARD`, `EXPRESSIVE`, or `REDUCED`).
        public Builder motion(Material3MotionScheme value) {
            motion = Objects.requireNonNull(value);
            return this;
        }

        /// Sets the interactive density scale.
        public Builder density(Density value) {
            density = Objects.requireNonNull(value);
            return this;
        }

        /// Sets the corner radius scale.
        public Builder shapes(Material3ShapeScale value) {
            shapes = Objects.requireNonNull(value);
            return this;
        }

        /// Sets the typography scale.
        public Builder typography(Material3TypeScale value) {
            typography = Objects.requireNonNull(value);
            return this;
        }

        /// Produces the immutable Material 3 `Theme`.
        public Theme build() {
            return buildTheme(appearance, dark, seed, variant, contrastLevel, motion, density, shapes, typography);
        }
    }
}
