package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.ScrollTransformSpec;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;

/// Single-child container driving compositor parallax translation from a {@link ScrollableViewport}
/// with zero layout invalidation during scroll and automatic suppression under `REDUCED_MOTION`.
@NotNullByDefault
public final class ParallaxBoxWidget extends ContainerWidget {
    /// Scroll viewport supplying live offset expressions.
    private final ScrollableViewport scrollSource;
    /// Parallax multiplier (`0.5f` moves at half scroll speed).
    private final float speed;
    /// Minimum clamped translation offset.
    private float minOffset = -10_000f;
    /// Maximum clamped translation offset.
    private float maxOffset = 10_000f;

    /// Creates a parallax wrapper bound to {@code scrollSource}.
    public static ParallaxBoxWidget of(ScrollableViewport scrollSource, float speed, Widget child) {
        return new ParallaxBoxWidget(scrollSource, speed, child);
    }

    /// Initializes the parallax wrapper and installs its compositor scroll-driven transform.
    private ParallaxBoxWidget(ScrollableViewport scrollSource, float speed, Widget child) {
        this.scrollSource = Objects.requireNonNull(scrollSource, "scrollSource");
        if (!Float.isFinite(speed)) throw new IllegalArgumentException("Nonfinite parallax speed");
        this.speed = speed;
        children(Objects.requireNonNull(child, "child"));
        applyTransform();
    }

    /// Restricts parallax translation into `[minOffset, maxOffset]`.
    public ParallaxBoxWidget range(float minOffset, float maxOffset) {
        checkMutation();
        if (!Float.isFinite(minOffset) || !Float.isFinite(maxOffset) || minOffset > maxOffset) {
            throw new IllegalArgumentException("Invalid parallax range");
        }
        this.minOffset = minOffset;
        this.maxOffset = maxOffset;
        applyTransform();
        return this;
    }

    /// Installs or updates the declarative scroll-driven transform specification.
    private void applyTransform() {
        scrollDrivenTransform(scrollSource, ScrollTransformSpec.parallaxY(speed, minOffset, maxOffset));
    }
}
