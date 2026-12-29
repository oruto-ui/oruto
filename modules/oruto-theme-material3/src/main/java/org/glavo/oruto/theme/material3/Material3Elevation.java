package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Shadow;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 elevation ladder mapping Levels 0..5 to tonal surfaces and ambient shadows.
@NotNullByDefault
public final class Material3Elevation {
    /// Flat elevation (`0dp`).
    public static final int LEVEL_0 = 0;
    /// Low elevation (`1dp`) used by elevated cards and buttons.
    public static final int LEVEL_1 = 1;
    /// Scrolled bars and menus (`3dp`).
    public static final int LEVEL_2 = 2;
    /// FABs, dialogs, snackbars, and modals (`6dp`).
    public static final int LEVEL_3 = 3;
    /// Hovered FABs and prominent popovers (`8dp`).
    public static final int LEVEL_4 = 4;
    /// Highest elevation tier (`12dp`).
    public static final int LEVEL_5 = 5;

    /// Depth values in logical dp for Levels 0..5.
    private static final float[] DEPTH_DP = {0f, 1f, 3f, 6f, 8f, 12f};

    /// Static elevation helpers only.
    private Material3Elevation() {}

    /// Returns the elevation depth in logical units for the clamped level (`0..5`).
    public static float dp(int level) {
        return DEPTH_DP[Math.clamp(level, LEVEL_0, LEVEL_5)];
    }

    /// Maps an elevation level (`0..5`) to its corresponding MD3 tonal surface container color.
    public static Color surfaceColor(Material3ColorScheme colors, int level) {
        return switch (Math.clamp(level, LEVEL_0, LEVEL_5)) {
            case 0 -> colors.surface();
            case 1 -> colors.surfaceContainerLow();
            case 2 -> colors.surfaceContainer();
            case 3 -> colors.surfaceContainerHigh();
            default -> colors.surfaceContainerHighest();
        };
    }

    /// Returns the subtle outer key shadow representing the given elevation level (`0..5`).
    public static Shadow shadow(Material3ColorScheme colors, int level) {
        int clamped = Math.clamp(level, LEVEL_0, LEVEL_5);
        if (clamped == 0) {
            return Shadow.outer(0f, 0f, 0f, Color.TRANSPARENT);
        }
        float alpha = switch (clamped) {
            case 1 -> 0.14f;
            case 2 -> 0.18f;
            case 3 -> 0.22f;
            case 4 -> 0.26f;
            default -> 0.30f;
        };
        float offsetY = switch (clamped) {
            case 1 -> 1f;
            case 2 -> 2f;
            case 3 -> 4f;
            case 4 -> 6f;
            default -> 8f;
        };
        float blur = switch (clamped) {
            case 1 -> 3f;
            case 2 -> 6f;
            case 3 -> 12f;
            case 4 -> 16f;
            default -> 24f;
        };
        return Shadow.outer(0f, offsetY, blur, M3StateLayer.overlayColor(colors.shadow(), alpha));
    }

    /// Draws a directional key and a diffuse ambient shadow at a fraction of the requested level.
    public static void drawElevation(Canvas canvas, RoundedRect shape, Material3ColorScheme colors,
                                     int level, float progress) {
        float depth = Math.clamp(level, 0, 5) * Math.clamp(progress, 0f, 1f);
        if (depth <= 0f || shape.bounds().isEmpty()) return;
        float opacity = Math.min(depth, 1f);
        float t = Math.max(0f, depth - 1f) / 4f;
        canvas.drawShadow(shape, Shadow.outer(0f, 2f * t, 4f + 16f * t,
                M3StateLayer.overlayColor(colors.shadow(), opacity * (0.08f + 0.06f * t))));
        canvas.drawShadow(shape, Shadow.outer(0f, 1f + 5f * t, 2f + 8f * t,
                M3StateLayer.overlayColor(colors.shadow(), opacity * (0.15f + 0.09f * t))));
    }
}
