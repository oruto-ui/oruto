package org.glavo.oruto.core.adorner;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable snapshot describing an adorned target's local bounds, viewport world envelope,
/// clipped visible region, and exact local-to-world affine transform.
@NotNullByDefault
public record AdornerGeometry(
        Rect localBounds,
        Rect visualWorldBounds,
        Rect clippedWorldBounds,
        Affine localToWorld,
        Size viewportSize,
        float scaleFactor
) {
    /// Rejects null geometry components and non-positive scale factors.
    public AdornerGeometry {
        Objects.requireNonNull(localBounds, "localBounds");
        Objects.requireNonNull(visualWorldBounds, "visualWorldBounds");
        Objects.requireNonNull(clippedWorldBounds, "clippedWorldBounds");
        Objects.requireNonNull(localToWorld, "localToWorld");
        Objects.requireNonNull(viewportSize, "viewportSize");
        if (!(scaleFactor > 0f) || !Float.isFinite(scaleFactor)) {
            throw new IllegalArgumentException("Invalid scaleFactor: " + scaleFactor);
        }
    }

    /// Returns whether any portion of the adorned target remains visible within enclosing clips.
    public boolean isVisibleInClip() {
        return !clippedWorldBounds.isEmpty();
    }

    /// Maps a target-local coordinate into viewport world coordinates using {@link #localToWorld}.
    public Point toWorld(float localX, float localY) {
        return localToWorld.transform(new Point(localX, localY));
    }

    /// Compares two geometry snapshots using a small tolerance to avoid float-jitter layout loops.
    public boolean approximatelyEquals(AdornerGeometry other) {
        return scaleFactor == other.scaleFactor
                && approxRect(localBounds, other.localBounds)
                && approxRect(visualWorldBounds, other.visualWorldBounds)
                && approxRect(clippedWorldBounds, other.clippedWorldBounds)
                && approxAffine(localToWorld, other.localToWorld)
                && Math.abs(viewportSize.width() - other.viewportSize.width()) <= 1e-3f
                && Math.abs(viewportSize.height() - other.viewportSize.height()) <= 1e-3f;
    }

    /// Compares rectangle edges within {@code 1e-3} logical units.
    private static boolean approxRect(Rect a, Rect b) {
        return Math.abs(a.x() - b.x()) <= 1e-3f
                && Math.abs(a.y() - b.y()) <= 1e-3f
                && Math.abs(a.width() - b.width()) <= 1e-3f
                && Math.abs(a.height() - b.height()) <= 1e-3f;
    }

    /// Compares affine matrix entries within {@code 1e-4}.
    private static boolean approxAffine(Affine a, Affine b) {
        return Math.abs(a.m00() - b.m00()) <= 1e-4f
                && Math.abs(a.m01() - b.m01()) <= 1e-4f
                && Math.abs(a.m02() - b.m02()) <= 1e-4f
                && Math.abs(a.m10() - b.m10()) <= 1e-4f
                && Math.abs(a.m11() - b.m11()) <= 1e-4f
                && Math.abs(a.m12() - b.m12()) <= 1e-4f;
    }
}
