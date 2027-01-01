package org.glavo.oruto.theme;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.scene.Shadow;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared dimensions in logical units except for explicit physical borders.
@NotNullByDefault
public record ThemeMetrics(float spacing, float radiusSm, float radiusMd, float radiusLg, float radiusFull,
                           BorderWidth hairline, BorderWidth stroke, float focusRingWidth, float focusRingOffset,
                           Shadow elevationSm, Shadow elevationMd, Shadow elevationLg,
                           float fontSm, float fontMd, float fontLg, float fontXl,
                           float fieldRadius, float popoverRadius, Shadow alertShadow, boolean framedFields) {
    /// Uses small corners for fields and tooltips, medium corners for popovers and small elevation for alerts.
    public ThemeMetrics(float spacing, float radiusSm, float radiusMd, float radiusLg, float radiusFull,
                        BorderWidth hairline, BorderWidth stroke, float focusRingWidth, float focusRingOffset,
                        Shadow elevationSm, Shadow elevationMd, Shadow elevationLg,
                        float fontSm, float fontMd, float fontLg, float fontXl) {
        this(spacing, radiusSm, radiusMd, radiusLg, radiusFull, hairline, stroke, focusRingWidth, focusRingOffset,
                elevationSm, elevationMd, elevationLg, fontSm, fontMd, fontLg, fontXl, radiusSm, radiusMd, elevationSm, true);
    }

    /// Standard desktop scale matching framed fields, rounded popovers, and subtle elevations.
    public static final ThemeMetrics DEFAULT = new ThemeMetrics(4, 8, 10, 16, 999,
            BorderWidth.physicalPixels(1), BorderWidth.dp(2), 2, 2,
            Shadow.outer(0, 1, 2, Color.argb8(0x26000000)),
            Shadow.outer(0, 4, 10, Color.argb8(0x33000000)),
            Shadow.outer(0, 8, 24, Color.argb8(0x47000000)), 12, 14, 16, 18);
}
