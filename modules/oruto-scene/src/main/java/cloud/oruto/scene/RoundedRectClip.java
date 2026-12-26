package cloud.oruto.scene;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A clip defined by a local RoundedRect.
@SuppressWarnings("exports")
@NotNullByDefault
public record RoundedRectClip(RoundedRect roundedRect) implements ClipShape {
    /// Requires complete clip geometry.
    public RoundedRectClip {
        Objects.requireNonNull(roundedRect);
    }

    /// Encloses the clipping region.
    @Override
    public Rect bounds() {
        return roundedRect.bounds();
    }
}
