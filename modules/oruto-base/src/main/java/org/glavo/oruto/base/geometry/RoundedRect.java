package org.glavo.oruto.base.geometry;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A rectangle with independently specified circular corners.
@SuppressWarnings("exports")
@NotNullByDefault
public record RoundedRect(Rect bounds, CornerRadii radii) {
    /// Requires bounds and radii.
    public RoundedRect {
        Objects.requireNonNull(bounds);
        Objects.requireNonNull(radii);
    }

    /// Creates uniformly rounded corners.
    public static RoundedRect of(float x, float y, float width, float height, float radius) {
        return of(new Rect(x, y, width, height), CornerRadii.all(radius));
    }

    /// Preserves the specified radii.
    public static RoundedRect of(Rect bounds, CornerRadii radii) {
        return new RoundedRect(bounds, radii);
    }

    /// Scales all radii by the smallest CSS side constraint, capped at one.
    public CornerRadii normalizedRadii() {
        double tl = radii.topLeft(), tr = radii.topRight();
        double bl = radii.bottomLeft(), br = radii.bottomRight();
        double horizontal = Math.max(tl + tr, bl + br);
        double vertical = Math.max(tl + bl, tr + br);
        if (horizontal <= bounds.width() && vertical <= bounds.height()) {
            return radii;
        }
        double factor = Math.min(bounds.width() / horizontal, bounds.height() / vertical);
        return new CornerRadii((float) (tl * factor), (float) (tr * factor),
                (float) (br * factor), (float) (bl * factor));
    }
}
