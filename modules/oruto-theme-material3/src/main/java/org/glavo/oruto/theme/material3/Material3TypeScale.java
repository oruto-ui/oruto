package org.glavo.oruto.theme.material3;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 15-role typography scale.
@NotNullByDefault
public record Material3TypeScale(
        TypeRole displayLarge,
        TypeRole displayMedium,
        TypeRole displaySmall,
        TypeRole headlineLarge,
        TypeRole headlineMedium,
        TypeRole headlineSmall,
        TypeRole titleLarge,
        TypeRole titleMedium,
        TypeRole titleSmall,
        TypeRole bodyLarge,
        TypeRole bodyMedium,
        TypeRole bodySmall,
        TypeRole labelLarge,
        TypeRole labelMedium,
        TypeRole labelSmall) {
    /// Official Material Design 3 typography scale metrics.
    public static final Material3TypeScale DEFAULT = new Material3TypeScale(
            new TypeRole(57f, 64f, 400, -0.25f),
            new TypeRole(45f, 52f, 400, 0f),
            new TypeRole(36f, 44f, 400, 0f),
            new TypeRole(32f, 40f, 400, 0f),
            new TypeRole(28f, 36f, 400, 0f),
            new TypeRole(24f, 32f, 400, 0f),
            new TypeRole(22f, 28f, 400, 0f),
            new TypeRole(16f, 24f, 500, 0.15f),
            new TypeRole(14f, 20f, 500, 0.1f),
            new TypeRole(16f, 24f, 400, 0.5f),
            new TypeRole(14f, 20f, 400, 0.25f),
            new TypeRole(12f, 16f, 400, 0.4f),
            new TypeRole(14f, 20f, 500, 0.1f),
            new TypeRole(12f, 16f, 500, 0.5f),
            new TypeRole(11f, 16f, 500, 0.5f));
    /// Emphasized M3 Expressive typography scale (400 -> 500, 500 -> 700).
    public static final Material3TypeScale EMPHASIZED = DEFAULT.emphasized();

    /// Rejects null typography role definitions.
    public Material3TypeScale {
        Objects.requireNonNull(displayLarge);
        Objects.requireNonNull(displayMedium);
        Objects.requireNonNull(displaySmall);
        Objects.requireNonNull(headlineLarge);
        Objects.requireNonNull(headlineMedium);
        Objects.requireNonNull(headlineSmall);
        Objects.requireNonNull(titleLarge);
        Objects.requireNonNull(titleMedium);
        Objects.requireNonNull(titleSmall);
        Objects.requireNonNull(bodyLarge);
        Objects.requireNonNull(bodyMedium);
        Objects.requireNonNull(bodySmall);
        Objects.requireNonNull(labelLarge);
        Objects.requireNonNull(labelMedium);
        Objects.requireNonNull(labelSmall);
    }

    /// Returns a copy of this scale with every role promoted to its emphasized font weight.
    public Material3TypeScale emphasized() {
        return new Material3TypeScale(
                displayLarge.emphasized(),
                displayMedium.emphasized(),
                displaySmall.emphasized(),
                headlineLarge.emphasized(),
                headlineMedium.emphasized(),
                headlineSmall.emphasized(),
                titleLarge.emphasized(),
                titleMedium.emphasized(),
                titleSmall.emphasized(),
                bodyLarge.emphasized(),
                bodyMedium.emphasized(),
                bodySmall.emphasized(),
                labelLarge.emphasized(),
                labelMedium.emphasized(),
                labelSmall.emphasized());
    }

    /// Metrics for one Material 3 text role.
    @NotNullByDefault
    public record TypeRole(float fontSize, float lineHeight, int fontWeight, float letterSpacing) {
        /// Returns this role promoted to its M3 Expressive emphasized font weight (`400 -> 500`, `500 -> 700`).
        public TypeRole emphasized() {
            int bumped = fontWeight == 400 ? 500 : fontWeight == 500 ? 700 : fontWeight;
            return bumped == fontWeight ? this : new TypeRole(fontSize, lineHeight, bumped, letterSpacing);
        }
    }
}
