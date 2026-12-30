package org.glavo.oruto.canvas;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable 2D viewport camera mapping between screen-local logical coordinates and infinite scene coordinates.
@NotNullByDefault
public record CanvasCamera(double centerX, double centerY, float zoom) {
    /// Minimum allowed zoom factor.
    public static final float MIN_ZOOM = 0.05f;
    /// Maximum allowed zoom factor.
    public static final float MAX_ZOOM = 32f;
    /// Default camera centered at the origin at 1:1 scale.
    public static final CanvasCamera IDENTITY = new CanvasCamera(0.0, 0.0, 1f);

    /// Clamps zoom to valid finite bounds.
    public CanvasCamera {
        if (!Double.isFinite(centerX) || !Double.isFinite(centerY) || !Float.isFinite(zoom)) {
            throw new IllegalArgumentException("Camera parameters must be finite");
        }
        zoom = Math.clamp(zoom, MIN_ZOOM, MAX_ZOOM);
    }

    /// Converts a viewport-local point into scene coordinates.
    public Point screenToScene(Point screen, Size viewport) {
        double sx = centerX + (screen.x() - viewport.width() * 0.5) / zoom;
        double sy = centerY + (screen.y() - viewport.height() * 0.5) / zoom;
        return new Point((float) sx, (float) sy);
    }

    /// Converts a scene-space point into viewport-local logical coordinates.
    public Point sceneToScreen(Point scene, Size viewport) {
        double x = (scene.x() - centerX) * zoom + viewport.width() * 0.5;
        double y = (scene.y() - centerY) * zoom + viewport.height() * 0.5;
        return new Point((float) x, (float) y);
    }

    /// Returns the scene-space rectangle visible inside {@code viewport}.
    public Rect visibleSceneRect(Size viewport) {
        float w = viewport.width() / zoom;
        float h = viewport.height() / zoom;
        return new Rect((float) (centerX - w * 0.5), (float) (centerY - h * 0.5), w, h);
    }

    /// Returns a new camera zoomed by {@code factor} while keeping {@code viewportPoint} anchored to the same scene coordinate.
    public CanvasCamera zoomAt(Point viewportPoint, float factor, Size viewport) {
        if (!Float.isFinite(factor) || factor <= 0f) return this;
        float nextZoom = Math.clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
        if (nextZoom == zoom) return this;
        double sceneX = centerX + (viewportPoint.x() - viewport.width() * 0.5) / zoom;
        double sceneY = centerY + (viewportPoint.y() - viewport.height() * 0.5) / zoom;
        double nextCenterX = sceneX - (viewportPoint.x() - viewport.width() * 0.5) / nextZoom;
        double nextCenterY = sceneY - (viewportPoint.y() - viewport.height() * 0.5) / nextZoom;
        return new CanvasCamera(nextCenterX, nextCenterY, nextZoom);
    }
}
