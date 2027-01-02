package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Pluggable theme extension painting the pull progress and indeterminate refresh badge
/// for {@link PullToRefreshWidget}.
///
/// Themes may register an implementation via {@code Theme.withExtension(PullToRefreshIndicatorSkin.class, skin)};
/// when absent, {@link PullToRefreshWidget} falls back to its built-in neutral indicator.
@NotNullByDefault
public interface PullToRefreshIndicatorSkin {
    /// Paints the pull progress or refreshing indicator above child content inside {@code localBounds}.
    void paintIndicator(Canvas canvas, Rect localBounds, Theme theme,
                        float pullDistance, float threshold, float maxPull,
                        boolean refreshing, float spinAngle, long elapsedNanos,
                        boolean animationsEnabled);
}
