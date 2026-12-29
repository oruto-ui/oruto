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

    /// Metrics for one Material 3 text role.
    @NotNullByDefault
    public record TypeRole(float fontSize, float lineHeight, int fontWeight, float letterSpacing) {}
}
