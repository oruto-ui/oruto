package org.glavo.oruto.theme;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.ControlSkinProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Retained theme tokens. Use from to resolve local overrides and accessibility preferences.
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
    /// Supplies appearance variants within an application-defined theme family.
    private final @Nullable Function<ThemeAppearance, ThemePalette> paletteResolver;
    /// Immutable design-system token extensions carried across theme switches.
    private final @Unmodifiable Map<Class<?>, Object> extensions;
    /// Supplies full appearance variants including extensions for a theme family.
    private final @Nullable Function<ThemeAppearance, Theme> appearanceResolver;
    /// Optional live binding at a provider boundary.
    private final @Nullable ReadableSignal<Theme> binding;
    /// Cached theme-owned skin provider avoiding repeated allocations on overlay and control lookups.
    private final ControlSkinProvider skinProvider;
    /// Cached high-contrast variant for steady-state lookups.
    private volatile @Nullable Theme cachedHighContrast;
    /// Cached reduced-motion variant for steady-state lookups.
    private volatile @Nullable Theme cachedReducedMotion;

    /// Creates a standalone token set.
    public Theme(ThemeAppearance appearance, ThemePalette palette, Density density, ThemeMetrics metrics,
                 ThemeMotion motion, SkinRegistry skins) {
        this(appearance, palette, density, metrics, motion, skins, null, Map.of(), null, null);
    }

    /// Initializes a snapshot or reactive environment binding.
    private Theme(ThemeAppearance appearance, ThemePalette palette, Density density, ThemeMetrics metrics,
                  ThemeMotion motion, SkinRegistry skins, @Nullable Function<ThemeAppearance, ThemePalette> paletteResolver,
                  @Unmodifiable Map<Class<?>, Object> extensions,
                  @Nullable Function<ThemeAppearance, Theme> appearanceResolver,
                  @Nullable ReadableSignal<Theme> binding) {
        this.appearance = Objects.requireNonNull(appearance);
        this.palette = Objects.requireNonNull(palette);
        this.density = Objects.requireNonNull(density);
        this.metrics = Objects.requireNonNull(metrics);
        this.motion = Objects.requireNonNull(motion);
        this.skins = Objects.requireNonNull(skins);
        this.paletteResolver = paletteResolver;
        this.extensions = Objects.requireNonNull(extensions);
        this.appearanceResolver = appearanceResolver;
        this.binding = binding;
        this.skinProvider = new ThemeSkinProvider(this);
    }

    /// Wraps a signal for Theme.KEY. Descendant controls observe it without being remounted.
    public static Theme dynamic(ReadableSignal<Theme> signal) {
        var t = signal.peek();
        return new Theme(t.appearance, t.palette, t.density, t.metrics, t.motion, t.skins,
                t.paletteResolver, t.extensions, t.appearanceResolver, signal);
    }

    /// Provides control tokens and the inherited text color for a window or a local theme boundary.
    /// Explicit foreground styles take precedence. A dynamic theme tracks palette changes in place.
    public Environment environment() {
        return overlayOnto(Environment.empty());
    }

    /// Overlays this theme, its owned {@link ControlSkinProvider}, default text foreground sheet,
    /// default {@link Environment#INDICATION}, and (when active on {@code parent}) a contrast-synced
    /// {@link Environment#FOCUS_VISUAL_STYLE}.
    public Environment overlayOnto(Environment parent) {
        Objects.requireNonNull(parent, "parent");
        Theme active = current();
        var text = new StyleBuilder().bind(StyleKey.FOREGROUND, () -> current().palette.textPrimary()).build();
        @Nullable Indication themeIndication = active.extension(Indication.class);
        var next = parent.with(KEY, this)
                .with(StyleSheet.THEME, text)
                .with(ControlSkinProvider.KEY, skinProvider())
                .with(Environment.INDICATION, themeIndication != null ? themeIndication : StateLayerIndication.INSTANCE);
        @Nullable FocusVisualStyle parentFocus = parent.get(Environment.FOCUS_VISUAL_STYLE);
        if (parentFocus != null) {
            var synced = new FocusVisualStyle(
                    active.palette.focusRing(),
                    active.palette.canvas(),
                    parentFocus.primaryWidth(),
                    parentFocus.secondaryWidth(),
                    parentFocus.outset(),
                    parentFocus.defaultRadii());
            next = next.with(Environment.FOCUS_VISUAL_STYLE, synced);
        }
        return next;
    }

    /// Returns a {@link ControlSkinProvider} owned by this theme (tracking live signal updates when dynamic).
    public ControlSkinProvider skinProvider() {
        return skinProvider;
    }

    /// Reports whether {@code provider} was created by {@link Theme#skinProvider()}.
    public static boolean isThemeOwned(ControlSkinProvider provider) {
        return provider instanceof ThemeSkinProvider;
    }

    /// Returns the owning {@link Theme} when {@code provider} is theme-owned, or {@code null} for custom providers.
    public static @Nullable Theme ownerTheme(ControlSkinProvider provider) {
        return provider instanceof ThemeSkinProvider tsp ? tsp.theme() : null;
    }

    /// Shares the owning theme's current skin registry across all descendants.
    @NotNullByDefault
    private record ThemeSkinProvider(Theme theme) implements ControlSkinProvider {
        /// Uses the latest snapshot when constructing a presentation.
        @Override
        public <C extends Control<?, ?>> ControlSkin<C> resolve(C control, ControlSkin<C> fallback) {
            return theme.current().skins.resolve(control, fallback);
        }

        /// Palette changes alone preserve the cached skin.
        @Override
        public Object skinRevision() {
            return theme.current().skins;
        }
    }

    /// Reads the active snapshot and tracks a live binding when present.
    private Theme current() {
        return binding == null ? this : binding.get();
    }

    /// Resolves a live theme and applies host accessibility overrides.
    public static Theme from(Environment environment) {
        var theme = environment.get(KEY).current();
        if (environment.get(Environment.HIGH_CONTRAST) && theme.appearance != ThemeAppearance.HIGH_CONTRAST) {
            @Nullable Theme cached = theme.cachedHighContrast;
            if (cached == null) {
                cached = theme.withAppearance(ThemeAppearance.HIGH_CONTRAST);
                theme.cachedHighContrast = cached;
            }
            theme = cached;
        }
        if (!environment.effectiveAnimationsEnabled() && theme.motion != ThemeMotion.REDUCED) {
            @Nullable Theme cached = theme.cachedReducedMotion;
            if (cached == null) {
                cached = new Theme(theme.appearance, theme.palette, theme.density, theme.metrics,
                        ThemeMotion.REDUCED, theme.skins, theme.paletteResolver, theme.extensions,
                        theme.appearanceResolver, null);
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

    /// Immutable design-system token extensions carried by this snapshot.
    public @Unmodifiable Map<Class<?>, Object> extensions() { return extensions; }

    /// Optional appearance resolver for this theme family.
    public @Nullable Function<ThemeAppearance, Theme> appearanceResolver() { return appearanceResolver; }

    /// Optional palette resolver for this theme family.
    public @Nullable Function<ThemeAppearance, ThemePalette> paletteResolver() { return paletteResolver; }

    /// Looks up a typed design-system token extension attached to this theme.
    public <T> @Nullable T extension(Class<T> type) {
        return type.cast(extensions.get(Objects.requireNonNull(type)));
    }

    /// Returns a new snapshot carrying the supplied immutable extension map.
    public Theme withExtensions(Map<Class<?>, Object> values) {
        Objects.requireNonNull(values, "values");
        var copy = Map.copyOf(values);
        if (extensions.equals(copy) && binding == null) return this;
        return new Theme(appearance, palette, density, metrics, motion, skins, paletteResolver,
                copy, appearanceResolver, null);
    }

    /// Returns a new snapshot carrying the given typed token extension.
    public <T> Theme withExtension(Class<T> type, T value) {
        Objects.requireNonNull(type);
        Objects.requireNonNull(value);
        if (Objects.equals(extensions.get(type), value) && binding == null) return this;
        var copy = new HashMap<>(extensions);
        copy.put(type, value);
        return new Theme(appearance, palette, density, metrics, motion, skins, paletteResolver,
                Map.copyOf(copy), appearanceResolver, null);
    }

    /// Sets the full-theme resolver for future appearance changes, recomputing palette and extensions together.
    public Theme withAppearanceResolver(@Nullable Function<ThemeAppearance, Theme> resolver) {
        return new Theme(appearance, palette, density, metrics, motion, skins, paletteResolver,
                extensions, resolver, null);
    }

    /// Adjusts dimensions independently from the color scheme.
    public Theme withDensity(Density value) {
        return density == value ? this : new Theme(appearance, palette, value, metrics, motion, skins,
                paletteResolver, extensions, appearanceResolver, null);
    }

    /// Replaces only semantic colors, preserving all theme extensions and resolvers.
    public Theme withPalette(ThemePalette value) {
        Objects.requireNonNull(value, "value");
        return new Theme(appearance, value, density, metrics, motion, skins,
                paletteResolver, extensions, appearanceResolver, null);
    }

    /// Replaces only shared metrics, preserving all theme extensions and keeping future appearance switches consistent.
    public Theme withMetrics(ThemeMetrics value) {
        Objects.requireNonNull(value, "value");
        if (metrics.equals(value) && binding == null) return this;
        @Nullable Function<ThemeAppearance, Theme> nextAppearanceResolver = appearanceResolver == null ? null
                : next -> {
                    Theme resolved = Objects.requireNonNull(appearanceResolver.apply(next));
                    return new Theme(resolved.appearance, resolved.palette, resolved.density, value,
                            resolved.motion, resolved.skins, resolved.paletteResolver, resolved.extensions,
                            null, null);
                };
        return new Theme(appearance, palette, density, value, motion, skins,
                paletteResolver, extensions, nextAppearanceResolver, null);
    }

    /// Overrides the skin factory for one exact control type while preserving all other skins, tokens, and extensions.
    public <C extends Control<?, ?>> Theme withSkin(Class<C> controlType, ControlSkinFactory<C> factory) {
        Objects.requireNonNull(controlType, "controlType");
        Objects.requireNonNull(factory, "factory");
        return withSkins(skins.with(controlType, factory));
    }

    /// Replaces factories for descendants with no explicit skin.
    public Theme withSkins(SkinRegistry value) {
        return new Theme(appearance, palette, density, metrics, motion, value,
                paletteResolver, extensions, appearanceResolver, null);
    }

    /// Sets the palette family for future appearance changes. Passing null restores Oruto presets.
    public Theme withPaletteResolver(@Nullable Function<ThemeAppearance, ThemePalette> resolver) {
        return new Theme(appearance, palette, density, metrics, motion, skins,
                resolver, extensions, appearanceResolver, null);
    }

    /// Changes appearance within the current family, retaining dimensions, motion and skins.
    public Theme withAppearance(ThemeAppearance value) {
        if (appearanceResolver != null) {
            Theme resolved = Objects.requireNonNull(appearanceResolver.apply(value));
            var nextResolver = resolved.appearanceResolver != null ? resolved.appearanceResolver : appearanceResolver;
            return new Theme(resolved.appearance, resolved.palette, density, resolved.metrics, motion, skins,
                    resolved.paletteResolver, resolved.extensions, nextResolver, null);
        }
        if (paletteResolver != null) {
            var next = paletteResolver.apply(value);
            return new Theme(value, next, density, metrics, motion, skins,
                    paletteResolver, extensions, null, null);
        }
        if (appearance == value) return this;
        Theme preset = switch (value) {
            case LIGHT -> Themes.light();
            case DARK -> Themes.dark();
            case HIGH_CONTRAST -> Themes.highContrast();
        };
        return new Theme(value, preset.palette, density, metrics, motion, skins,
                null, extensions, null, null);
    }

    /// Preferred block extent.
    public float height(ControlSize size) {
        int base = switch (density) {
            case COMPACT -> 26;
            case COMFORTABLE -> 32;
            case TOUCH -> 40;
        };
        return switch (size) {
            case XS -> Math.max(18f, base - 8f);
            case S -> base - 4f;
            case M -> base;
            case L -> base + 4f;
            case XL -> base + 8f;
        };
    }

    /// Inline padding at each end.
    public float padding(ControlSize size) {
        return height(size) * 0.375f;
    }

    /// Type size for one control.
    public float fontSize(ControlSize size) {
        float base = switch (size) {
            case XS -> Math.max(10f, metrics.fontSm() - 1f);
            case S -> metrics.fontSm();
            case M -> metrics.fontMd();
            case L -> metrics.fontLg();
            case XL -> metrics.fontXl();
        };
        return base + density.ordinal() - 1;
    }
}
