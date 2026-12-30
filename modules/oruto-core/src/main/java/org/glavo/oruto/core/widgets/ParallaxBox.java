package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ParallaxBoxWidget}.
@NotNullByDefault
public final class ParallaxBox extends AbstractWidgetSpec<ParallaxBox> {
    /// Scroll source driving parallax motion.
    private final ScrollableViewport scrollSource;
    /// Parallax speed multiplier.
    private final float speed;
    /// Wrapped child specification.
    private final WidgetSpec child;
    /// Optional minimum parallax offset clamp.
    private final @Nullable Float minOffset;
    /// Optional maximum parallax offset clamp.
    private final @Nullable Float maxOffset;

    /// Full immutable constructor.
    private ParallaxBox(WidgetModifiers modifiers, ScrollableViewport scrollSource, float speed,
                            WidgetSpec child, @Nullable Float minOffset, @Nullable Float maxOffset) {
        super(modifiers);
        this.scrollSource = Objects.requireNonNull(scrollSource, "scrollSource");
        this.speed = speed;
        this.child = Objects.requireNonNull(child, "child");
        this.minOffset = minOffset;
        this.maxOffset = maxOffset;
    }

    /// Creates a parallax box driven by {@code scrollSource} at {@code speed}.
    public static ParallaxBox of(ScrollableViewport scrollSource, float speed, WidgetSpec child) {
        return new ParallaxBox(WidgetModifiers.EMPTY, scrollSource, speed, child, null, null);
    }

    @Override
    protected ParallaxBox withModifiers(WidgetModifiers next) {
        return new ParallaxBox(next, scrollSource, speed, child, minOffset, maxOffset);
    }

    /// Returns a copy clamping parallax displacement to {@code [minOffset, maxOffset]}.
    public ParallaxBox range(float minOffset, float maxOffset) {
        return new ParallaxBox(modifiers, scrollSource, speed, child, minOffset, maxOffset);
    }

    @Override
    protected Widget createWidget() {
        var box = ParallaxBoxWidget.of(scrollSource, speed, child.materialize());
        if (minOffset != null && maxOffset != null) box.range(minOffset, maxOffset);
        return box;
    }
}
