package cloud.oruto.widgets.theme;

import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.environment.EnvironmentKey;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retained theme tokens. Use from to resolve local overrides and accessibility preferences.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Theme {
    /// A provider replaces the inherited theme for its descendants.
    public static final EnvironmentKey<Theme> KEY = EnvironmentKey.of(Themes::light);
    /// Color scheme identity.
    private final ThemeAppearance appearance;
    /// Semantic color scale.
    private final ThemePalette palette;
    /// Control scale.
    private final Density density;
    /// Physical and logical dimensions.
    private final ThemeMetrics metrics;
    /// Animation defaults.
    private final ThemeMotion motion;
    /// Per-control default skins.
    private final SkinRegistry skins;
    /// Optional live binding at a provider boundary.
    private final @Nullable ReadableSignal<Theme> binding;
    /// Cached high-contrast variant for steady-state lookups.
    private volatile @Nullable Theme cachedHighContrast;
    /// Cached reduced-motion variant for steady-state lookups.
    private volatile @Nullable Theme cachedReducedMotion;

    /// Creates a standalone token set.
    public Theme(ThemeAppearance appearance, ThemePalette palette, Density density, ThemeMetrics metrics,
                 ThemeMotion motion, SkinRegistry skins) {
        this(appearance, palette, density, metrics, motion, skins, null);
    }

    /// Initializes a snapshot or reactive environment binding.
    private Theme(ThemeAppearance appearance, ThemePalette palette, Density density, ThemeMetrics metrics,
                  ThemeMotion motion, SkinRegistry skins, @Nullable ReadableSignal<Theme> binding) {
        this.appearance = Objects.requireNonNull(appearance);
        this.palette = Objects.requireNonNull(palette);
        this.density = Objects.requireNonNull(density);
        this.metrics = Objects.requireNonNull(metrics);
        this.motion = Objects.requireNonNull(motion);
        this.skins = Objects.requireNonNull(skins);
        this.binding = binding;
    }

    /// Wraps a signal for Theme.KEY. Descendant controls observe it without being remounted.
    public static Theme dynamic(ReadableSignal<Theme> signal) {
        var t = signal.peek();
        return new Theme(t.appearance, t.palette, t.density, t.metrics, t.motion, t.skins, signal);
    }

    /// Resolves a live theme and applies host accessibility overrides.
    public static Theme from(Environment environment) {
        var theme = environment.get(KEY);
        if (theme.binding != null) theme = theme.binding.get();
        if (environment.get(Environment.HIGH_CONTRAST) && theme.appearance != ThemeAppearance.HIGH_CONTRAST) {
            @Nullable Theme cached = theme.cachedHighContrast;
            if (cached == null) {
                cached = theme.withAppearance(ThemeAppearance.HIGH_CONTRAST);
                theme.cachedHighContrast = cached;
            }
            theme = cached;
        }
        if (environment.get(Environment.REDUCED_MOTION) && theme.motion != ThemeMotion.REDUCED) {
            @Nullable Theme cached = theme.cachedReducedMotion;
            if (cached == null) {
                cached = new Theme(theme.appearance, theme.palette, theme.density, theme.metrics,
                        ThemeMotion.REDUCED, theme.skins);
                theme.cachedReducedMotion = cached;
            }
            theme = cached;
        }
        return theme;
    }

    /// Appearance of the current snapshot.
    public ThemeAppearance appearance() { return appearance; }

    /// Resolved color scheme.
    public ThemePalette palette() { return palette; }

    /// Density of interactive targets.
    public Density density() { return density; }

    /// Shared visual dimensions.
    public ThemeMetrics metrics() { return metrics; }

    /// Default movement curves.
    public ThemeMotion motion() { return motion; }

    /// Inherited control factory registrations.
    public SkinRegistry skins() { return skins; }

    /// Adjusts dimensions independently from the color scheme.
    public Theme withDensity(Density value) {
        return density == value ? this : new Theme(appearance, palette, value, metrics, motion, skins);
    }

    /// Replaces only semantic colors.
    public Theme withPalette(ThemePalette value) {
        return new Theme(appearance, value, density, metrics, motion, skins);
    }

    /// Replaces factories for descendants with no explicit skin.
    public Theme withSkins(SkinRegistry value) {
        return new Theme(appearance, palette, density, metrics, motion, value);
    }

    /// Selects a preset while preserving application-specific metrics and factories.
    public Theme withAppearance(ThemeAppearance value) {
        if (appearance == value) return this;
        Theme preset = switch (value) {
            case LIGHT -> Themes.light();
            case DARK -> Themes.dark();
            case HIGH_CONTRAST -> Themes.highContrast();
        };
        return new Theme(value, preset.palette, density, metrics, motion, skins);
    }

    /// Preferred block extent.
    public float height(ControlSize size) {
        int base = switch (density) {
            case COMPACT -> 26;
            case COMFORTABLE -> 32;
            case TOUCH -> 40;
        };
        return base + (size.ordinal() - 1) * 4;
    }

    /// Inline padding at each end.
    public float padding(ControlSize size) {
        return height(size) * 0.375f;
    }

    /// Type size for one control.
    public float fontSize(ControlSize size) {
        float base = switch (size) {
            case S -> metrics.fontSm();
            case M -> metrics.fontMd();
            case L -> metrics.fontLg();
            case XL -> metrics.fontXl();
        };
        return base + density.ordinal() - 1;
    }
}
