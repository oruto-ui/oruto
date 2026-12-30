package org.glavo.oruto.core.layout;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Snapshot of a widget's clipped visibility across all enclosing viewports and clip nodes.
@NotNullByDefault
public record EffectiveViewport(
        Rect localBounds,
        Rect visibleRect,
        float visibilityRatio,
        float bringIntoViewDistanceX,
        float bringIntoViewDistanceY) {
    /// Snapshot reported when a widget is hidden, collapsed, or excluded from hit-test geometry.
    public static final EffectiveViewport EMPTY = new EffectiveViewport(
            Rect.EMPTY, Rect.EMPTY, 0f, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);

    /// Reports whether any non-empty portion of the widget is currently visible.
    public boolean isVisible() {
        return !visibleRect.isEmpty();
    }

    /// Compares two snapshots with a small tolerance to avoid duplicate float-jitter notifications.
    public boolean approximatelyEquals(EffectiveViewport other) {
        return rectEquals(localBounds, other.localBounds)
                && rectEquals(visibleRect, other.visibleRect)
                && scalarEquals(visibilityRatio, other.visibilityRatio)
                && scalarEquals(bringIntoViewDistanceX, other.bringIntoViewDistanceX)
                && scalarEquals(bringIntoViewDistanceY, other.bringIntoViewDistanceY);
    }

    /// Compares rectangles component-wise using a `1e-2` logical pixel tolerance.
    private static boolean rectEquals(Rect a, Rect b) {
        if (a.isEmpty() && b.isEmpty()) return true;
        return scalarEquals(a.x(), b.x()) && scalarEquals(a.y(), b.y())
                && scalarEquals(a.width(), b.width()) && scalarEquals(a.height(), b.height());
    }

    /// Compares finite values within `1e-2` and treats equal infinities as identical.
    private static boolean scalarEquals(float a, float b) {
        if (a == b) return true;
        if (!Float.isFinite(a) || !Float.isFinite(b)) return false;
        return Math.abs(a - b) <= 1e-2f;
    }

    /// Computes effective visibility from a widget's world bounds and accumulated ancestor clip bounds.
    public static EffectiveViewport fromBounds(Rect localBounds, Rect worldBounds, Rect clipBounds) {
        if (worldBounds.isEmpty() || clipBounds.isEmpty()) {
            return new EffectiveViewport(localBounds, Rect.EMPTY, 0f,
                    Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
        }
        Rect clipped = worldBounds.intersect(clipBounds);
        if (!clipped.isEmpty()) {
            float vx = Math.max(0f, clipped.x() - worldBounds.x());
            float vy = Math.max(0f, clipped.y() - worldBounds.y());
            float vw = Math.min(localBounds.width() - vx, clipped.width());
            float vh = Math.min(localBounds.height() - vy, clipped.height());
            Rect localVisible = vw > 0f && vh > 0f ? new Rect(vx, vy, vw, vh) : Rect.EMPTY;
            float totalArea = worldBounds.width() * worldBounds.height();
            float ratio = totalArea <= 0f ? 0f : Math.clamp((clipped.width() * clipped.height()) / totalArea, 0f, 1f);
            return new EffectiveViewport(localBounds, localVisible, ratio, 0f, 0f);
        }
        float dx = worldBounds.maxX() <= clipBounds.x() ? clipBounds.x() - worldBounds.maxX()
                : worldBounds.x() >= clipBounds.maxX() ? worldBounds.x() - clipBounds.maxX() : 0f;
        float dy = worldBounds.maxY() <= clipBounds.y() ? clipBounds.y() - worldBounds.maxY()
                : worldBounds.y() >= clipBounds.maxY() ? worldBounds.y() - clipBounds.maxY() : 0f;
        return new EffectiveViewport(localBounds, Rect.EMPTY, 0f, dx, dy);
    }
}
