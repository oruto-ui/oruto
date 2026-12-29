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
    /// Dialogs, snackbars, FABs, and high-emphasis modal surfaces (`6dp`).
    public static final int LEVEL_3 = 3;
    /// Hovered FABs and prominent popovers (`8dp`).
    public static final int LEVEL_4 = 4;
    /// Highest elevation tier (`12dp`).
    public static final int LEVEL_5 = 5;

    /// Depth values in logical dp for Levels 0..5.
    private static final float[] DEPTH_DP = {0f, 1f, 3f, 6f, 8f, 12f};
    /// Key shadow Y offsets in dp at Levels 0..5.
    private static final float[] KEY_OFFSET_Y = {0f, 1f, 1f, 1f, 2f, 4f};
    /// Key shadow blur radii in dp at Levels 0..5.
    private static final float[] KEY_BLUR = {0f, 2f, 2f, 3f, 3f, 4f};
    /// Key shadow opacities at Levels 0..5.
    private static final float[] KEY_ALPHA = {0f, 0.30f, 0.30f, 0.30f, 0.30f, 0.30f};
    /// Ambient shadow Y offsets in dp at Levels 0..5.
    private static final float[] AMBIENT_OFFSET_Y = {0f, 1f, 2f, 4f, 6f, 8f};
    /// Ambient shadow blur radii in dp at Levels 0..5.
    private static final float[] AMBIENT_BLUR = {0f, 3f, 6f, 8f, 10f, 12f};
    /// Ambient shadow opacities at Levels 0..5.
    private static final float[] AMBIENT_ALPHA = {0f, 0.15f, 0.15f, 0.15f, 0.15f, 0.15f};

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

    /// Returns the outer key shadow matching the directional layer of `drawElevation` for `level` (`0..5`).
    public static Shadow shadow(Material3ColorScheme colors, int level) {
        int clamped = Math.clamp(level, LEVEL_0, LEVEL_5);
        if (clamped == 0) {
            return Shadow.outer(0f, 0f, 0f, Color.TRANSPARENT);
        }
        return keyShadow(colors, DEPTH_DP[clamped]);
    }

    /// Draws the unified MD3 two-layer (ambient + key) elevation shadow interpolated by real dp depth.
    public static void drawElevation(Canvas canvas, RoundedRect shape, Material3ColorScheme colors,
                                     int level, float progress) {
        float p = Math.clamp(progress, 0f, 1f);
        int clamped = Math.clamp(level, LEVEL_0, LEVEL_5);
        if (clamped == 0 || p <= 0f || shape.bounds().isEmpty()) return;
        float elevationDp = DEPTH_DP[clamped] * p;
        canvas.drawShadow(shape, ambientShadow(colors, elevationDp));
        canvas.drawShadow(shape, keyShadow(colors, elevationDp));
    }

    /// Builds the directional key shadow for an arbitrary elevation depth in dp.
    private static Shadow keyShadow(Material3ColorScheme colors, float elevationDp) {
        return Shadow.outer(0f,
                sample(KEY_OFFSET_Y, elevationDp),
                sample(KEY_BLUR, elevationDp),
                M3StateLayer.overlayColor(colors.shadow(), sample(KEY_ALPHA, elevationDp)));
    }

    /// Builds the diffuse ambient shadow for an arbitrary elevation depth in dp.
    private static Shadow ambientShadow(Material3ColorScheme colors, float elevationDp) {
        return Shadow.outer(0f,
                sample(AMBIENT_OFFSET_Y, elevationDp),
                sample(AMBIENT_BLUR, elevationDp),
                M3StateLayer.overlayColor(colors.shadow(), sample(AMBIENT_ALPHA, elevationDp)));
    }

    /// Piecewise-linearly interpolates a shadow parameter table indexed by `DEPTH_DP`.
    private static float sample(float[] table, float elevationDp) {
        if (elevationDp <= 0f) return table[0];
        for (int i = 1; i < DEPTH_DP.length; i++) {
            if (elevationDp <= DEPTH_DP[i]) {
                float span = DEPTH_DP[i] - DEPTH_DP[i - 1];
                float t = span <= 0f ? 1f : (elevationDp - DEPTH_DP[i - 1]) / span;
                return table[i - 1] + (table[i] - table[i - 1]) * t;
            }
        }
        return table[table.length - 1];
    }
}
