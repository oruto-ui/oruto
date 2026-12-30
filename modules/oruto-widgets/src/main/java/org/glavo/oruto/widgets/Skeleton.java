package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link SkeletonWidget}.
@NotNullByDefault
public final class Skeleton extends AbstractWidgetSpec<Skeleton> {
    /// Placeholder shape mode.
    private final SkeletonShape shape;
    /// Preferred logical width (or diameter / width fraction).
    private final float width;
    /// Preferred logical height.
    private final float height;
    /// Corner radius when {@link #shape} is {@link SkeletonShape#ROUNDED}.
    private final @Nullable Float radius;
    /// Optional shimmer animation override.
    private final @Nullable Boolean animated;

    /// Full immutable constructor.
    private Skeleton(
            WidgetModifiers modifiers,
            SkeletonShape shape,
            float width,
            float height,
            @Nullable Float radius,
            @Nullable Boolean animated
    ) {
        super(modifiers);
        this.shape = Objects.requireNonNull(shape, "shape");
        this.width = width;
        this.height = height;
        this.radius = radius;
        this.animated = animated;
    }

    /// Creates a rectangular skeleton block.
    public static Skeleton rect(float width, float height) {
        return new Skeleton(WidgetModifiers.EMPTY, SkeletonShape.RECT, width, height, null, null);
    }

    /// Creates a rounded rectangular skeleton block.
    public static Skeleton rounded(float width, float height, float radius) {
        return new Skeleton(WidgetModifiers.EMPTY, SkeletonShape.ROUNDED, width, height, radius, null);
    }

    /// Creates a circular skeleton placeholder.
    public static Skeleton circle(float diameter) {
        return new Skeleton(WidgetModifiers.EMPTY, SkeletonShape.CIRCLE, diameter, diameter, null, null);
    }

    /// Creates a single text-line skeleton placeholder with {@code widthFraction} in {@code (0, 1]}.
    public static Skeleton textLine(float widthFraction) {
        return new Skeleton(WidgetModifiers.EMPTY, SkeletonShape.TEXT, widthFraction, 0f, null, null);
    }

    @Override
    protected Skeleton withModifiers(WidgetModifiers next) {
        return new Skeleton(next, shape, width, height, radius, animated);
    }

    /// Returns a copy toggling shimmer animation.
    public Skeleton animated(boolean enabled) {
        return new Skeleton(modifiers, shape, width, height, radius, enabled);
    }

    @Override
    protected Widget createWidget() {
        SkeletonWidget widget = switch (shape) {
            case RECT -> SkeletonWidget.rect(width, height);
            case ROUNDED -> SkeletonWidget.rounded(width, height, radius == null ? 0f : radius);
            case CIRCLE -> SkeletonWidget.circle(width);
            case TEXT -> SkeletonWidget.textLine(width);
        };
        if (animated != null) widget.animated(animated);
        return widget;
    }
}
