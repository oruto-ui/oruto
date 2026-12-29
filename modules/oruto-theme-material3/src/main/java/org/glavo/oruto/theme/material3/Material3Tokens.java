package org.glavo.oruto.theme.material3;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.theme.material3.color.DynamicSchemeResolver;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.ThemeMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable Material Design 3 token bundle carried as a `Theme` extension.
@NotNullByDefault
public record Material3Tokens(
        Material3ColorScheme colors,
        Material3ShapeScale shapes,
        Material3TypeScale typography,
        Material3MotionScheme motion,
        Material3SchemeVariant variant,
        double contrastLevel,
        Color seedColor) {
    /// Cached baseline light fallback when controls render outside a `Material3Theme`.
    private static final Material3Tokens FALLBACK_LIGHT = new Material3Tokens(
            DynamicSchemeResolver.resolve(Material3Theme.DEFAULT_SEED, Material3SchemeVariant.TONAL_SPOT, false, 0.0),
            Material3ShapeScale.DEFAULT, Material3TypeScale.DEFAULT, Material3MotionScheme.STANDARD,
            Material3SchemeVariant.TONAL_SPOT, 0.0, Material3Theme.DEFAULT_SEED);
    /// Cached baseline dark fallback.
    private static final Material3Tokens FALLBACK_DARK = new Material3Tokens(
            DynamicSchemeResolver.resolve(Material3Theme.DEFAULT_SEED, Material3SchemeVariant.TONAL_SPOT, true, 0.0),
            Material3ShapeScale.DEFAULT, Material3TypeScale.DEFAULT, Material3MotionScheme.STANDARD,
            Material3SchemeVariant.TONAL_SPOT, 0.0, Material3Theme.DEFAULT_SEED);
    /// Cached baseline light high-contrast fallback.
    private static final Material3Tokens FALLBACK_HIGH_CONTRAST = new Material3Tokens(
            DynamicSchemeResolver.resolve(Material3Theme.DEFAULT_SEED, Material3SchemeVariant.TONAL_SPOT, false, 1.0),
            Material3ShapeScale.DEFAULT, Material3TypeScale.DEFAULT, Material3MotionScheme.STANDARD,
            Material3SchemeVariant.TONAL_SPOT, 1.0, Material3Theme.DEFAULT_SEED);
    /// Cached baseline dark high-contrast fallback.
    private static final Material3Tokens FALLBACK_HIGH_CONTRAST_DARK = new Material3Tokens(
            DynamicSchemeResolver.resolve(Material3Theme.DEFAULT_SEED, Material3SchemeVariant.TONAL_SPOT, true, 1.0),
            Material3ShapeScale.DEFAULT, Material3TypeScale.DEFAULT, Material3MotionScheme.STANDARD,
            Material3SchemeVariant.TONAL_SPOT, 1.0, Material3Theme.DEFAULT_SEED);

    /// Validates token bundle components.
    public Material3Tokens {
        Objects.requireNonNull(colors);
        Objects.requireNonNull(shapes);
        Objects.requireNonNull(typography);
        Objects.requireNonNull(motion);
        Objects.requireNonNull(variant);
        Objects.requireNonNull(seedColor);
        contrastLevel = Math.clamp(contrastLevel, -1.0, 1.0);
    }

    /// Reads the active `Material3Tokens` from `env`, falling back cleanly by appearance and applying reduced motion.
    public static Material3Tokens from(Environment env) {
        Theme theme = Theme.from(env);
        @Nullable Material3Tokens tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) {
            tokens = switch (theme.appearance()) {
                case LIGHT -> FALLBACK_LIGHT;
                case DARK -> FALLBACK_DARK;
                case HIGH_CONTRAST -> env.get(Environment.SYSTEM_APPEARANCE).colorScheme() == ColorScheme.DARK
                        ? FALLBACK_HIGH_CONTRAST_DARK : FALLBACK_HIGH_CONTRAST;
            };
        }
        if ((env.get(Environment.REDUCED_MOTION) || theme.motion() == ThemeMotion.REDUCED)
                && tokens.motion != Material3MotionScheme.REDUCED) {
            return new Material3Tokens(tokens.colors, tokens.shapes, tokens.typography,
                    Material3MotionScheme.REDUCED, tokens.variant, tokens.contrastLevel, tokens.seedColor);
        }
        return tokens;
    }
}
