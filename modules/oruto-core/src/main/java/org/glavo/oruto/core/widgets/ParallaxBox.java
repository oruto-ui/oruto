package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ParallaxBoxWidget}.
@NotNullByDefault
public final class ParallaxBox extends AbstractWidgetSpec<ParallaxBox> {
    /// Optional direct scroll viewport source.
    private final @Nullable ScrollableViewport scrollSource;
    /// Optional decoupled scroll controller source.
    private final @Nullable ScrollController scrollController;
    /// Parallax speed multiplier.
    private final float speed;
    /// Wrapped child specification.
    private final WidgetSpec child;
    /// Optional minimum parallax offset clamp.
    private final @Nullable Float minOffset;
    /// Optional maximum parallax offset clamp.
    private final @Nullable Float maxOffset;

    /// Full immutable constructor.
    private ParallaxBox(
            WidgetModifiers modifiers,
            @Nullable ScrollableViewport scrollSource,
            @Nullable ScrollController scrollController,
            float speed,
            WidgetSpec child,
            @Nullable Float minOffset,
            @Nullable Float maxOffset
    ) {
        super(modifiers);
        this.scrollSource = scrollSource;
        this.scrollController = scrollController;
        this.speed = speed;
        this.child = Objects.requireNonNull(child, "child");
        this.minOffset = minOffset;
        this.maxOffset = maxOffset;
    }

    /// Creates a parallax box driven by a {@link ScrollController} without capturing a retained widget.
    public static ParallaxBox of(ScrollController scrollController, float speed, WidgetSpec child) {
        return new ParallaxBox(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(scrollController, "scrollController"), speed, child, null, null);
    }

    /// Creates a parallax box driven by {@code scrollSource} at {@code speed}.
    public static ParallaxBox of(ScrollableViewport scrollSource, float speed, WidgetSpec child) {
        return new ParallaxBox(WidgetModifiers.EMPTY,
                Objects.requireNonNull(scrollSource, "scrollSource"), null, speed, child, null, null);
    }

    @Override
    protected ParallaxBox withModifiers(WidgetModifiers next) {
        return new ParallaxBox(next, scrollSource, scrollController, speed, child, minOffset, maxOffset);
    }

    /// Returns a copy clamping parallax displacement to {@code [minOffset, maxOffset]}.
    public ParallaxBox range(float minOffset, float maxOffset) {
        return new ParallaxBox(modifiers, scrollSource, scrollController, speed, child, minOffset, maxOffset);
    }

    @Override
    protected Widget createWidget() {
        var box = scrollController != null
                ? ParallaxBoxWidget.of(scrollController, speed, child.materialize())
                : ParallaxBoxWidget.of(Objects.requireNonNull(scrollSource), speed, child.materialize());
        if (minOffset != null && maxOffset != null) box.range(minOffset, maxOffset);
        return box;
    }
}
