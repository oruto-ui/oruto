package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollTransformSpec;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-child container driving compositor parallax translation from a {@link ScrollableViewport}
/// or {@link ScrollController} with zero layout invalidation during scroll and automatic suppression
/// under `REDUCED_MOTION`.
@NotNullByDefault
public final class ParallaxBoxWidget extends ContainerWidget {
    /// Direct scroll viewport source when constructed via {@link #of(ScrollableViewport, float, Widget)}.
    private final @Nullable ScrollableViewport directSource;
    /// Optional controller source resolved dynamically on mount.
    private final @Nullable ScrollController controllerSource;
    /// Last bound viewport instance.
    private @Nullable ScrollableViewport boundSource;
    /// Parallax multiplier (`0.5f` moves at half scroll speed).
    private final float speed;
    /// Minimum clamped translation offset.
    private float minOffset = -10_000f;
    /// Maximum clamped translation offset.
    private float maxOffset = 10_000f;

    /// Creates a parallax wrapper bound to {@code scrollSource}.
    public static ParallaxBoxWidget of(ScrollableViewport scrollSource, float speed, Widget child) {
        return new ParallaxBoxWidget(Objects.requireNonNull(scrollSource, "scrollSource"), null, speed, child);
    }

    /// Creates a parallax wrapper tracking whichever viewport attaches to {@code controller}.
    public static ParallaxBoxWidget of(ScrollController controller, float speed, Widget child) {
        return new ParallaxBoxWidget(null, Objects.requireNonNull(controller, "controller"), speed, child);
    }

    /// Initializes the parallax wrapper and installs its compositor scroll-driven transform.
    private ParallaxBoxWidget(@Nullable ScrollableViewport directSource, @Nullable ScrollController controllerSource,
                              float speed, Widget child) {
        this.directSource = directSource;
        this.controllerSource = controllerSource;
        if (!Float.isFinite(speed)) throw new IllegalArgumentException("Nonfinite parallax speed");
        this.speed = speed;
        children(Objects.requireNonNull(child, "child"));
        if (directSource != null) {
            boundSource = directSource;
            applyTransform();
        }
    }

    /// Binds to the controller's attached viewport once mounted and tracks re-attachments.
    @Override
    protected void onMount() {
        super.onMount();
        if (controllerSource != null) {
            syncControllerSource();
            mountScope().effect(() -> {
                controllerSource.metricsSignal().get();
                if (controllerSource.attachedViewport() != boundSource) {
                    syncControllerSource();
                }
            });
        }
    }

    /// Re-attaches the compositor transform track whenever the controller switches viewports.
    private void syncControllerSource() {
        boundSource = controllerSource == null ? null : controllerSource.attachedViewport();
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
        if (boundSource != null) {
            scrollDrivenTransform(boundSource, ScrollTransformSpec.parallaxY(speed, minOffset, maxOffset));
        }
    }
}
