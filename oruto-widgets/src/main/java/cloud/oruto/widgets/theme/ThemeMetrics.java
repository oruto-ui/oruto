package cloud.oruto.widgets.theme;

import cloud.oruto.base.color.Color;
import cloud.oruto.core.layout.BorderWidth;
import cloud.oruto.scene.Shadow;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared dimensions in logical units except for explicit physical borders.
@SuppressWarnings("exports")
@NotNullByDefault
public record ThemeMetrics(float spacing, float radiusSm, float radiusMd, float radiusLg, float radiusFull,
                           BorderWidth hairline, BorderWidth stroke, float focusRingWidth, float focusRingOffset,
                           Shadow elevationSm, Shadow elevationMd, Shadow elevationLg,
                           float fontSm, float fontMd, float fontLg, float fontXl) {
    /// Standard desktop scale with one physical pixel separators.
    public static final ThemeMetrics DEFAULT = new ThemeMetrics(4, 4, 8, 14, 999,
            BorderWidth.physicalPixels(1), BorderWidth.dp(1.5f), 2, 2,
            Shadow.outer(0, 1, 3, Color.argb8(0x24000000)), Shadow.outer(0, 4, 12, Color.argb8(0x30000000)),
            Shadow.outer(0, 10, 30, Color.argb8(0x40000000)), 12, 14, 16, 18);
}
