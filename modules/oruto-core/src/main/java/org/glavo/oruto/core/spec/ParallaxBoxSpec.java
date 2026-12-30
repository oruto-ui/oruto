package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.widgets.ParallaxBox;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ParallaxBox}.
@NotNullByDefault
public final class ParallaxBoxSpec extends AbstractWidgetSpec<ParallaxBoxSpec> {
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
    private ParallaxBoxSpec(WidgetModifiers modifiers, ScrollableViewport scrollSource, float speed,
                            WidgetSpec child, @Nullable Float minOffset, @Nullable Float maxOffset) {
        super(modifiers);
        this.scrollSource = Objects.requireNonNull(scrollSource, "scrollSource");
        this.speed = speed;
        this.child = Objects.requireNonNull(child, "child");
        this.minOffset = minOffset;
        this.maxOffset = maxOffset;
    }

    /// Creates a parallax box driven by {@code scrollSource} at {@code speed}.
    public static ParallaxBoxSpec of(ScrollableViewport scrollSource, float speed, WidgetSpec child) {
        return new ParallaxBoxSpec(WidgetModifiers.EMPTY, scrollSource, speed, child, null, null);
    }

    @Override
    protected ParallaxBoxSpec withModifiers(WidgetModifiers next) {
        return new ParallaxBoxSpec(next, scrollSource, speed, child, minOffset, maxOffset);
    }

    /// Returns a copy clamping parallax displacement to {@code [minOffset, maxOffset]}.
    public ParallaxBoxSpec range(float minOffset, float maxOffset) {
        return new ParallaxBoxSpec(modifiers, scrollSource, speed, child, minOffset, maxOffset);
    }

    @Override
    protected Widget createWidget() {
        var box = ParallaxBox.of(scrollSource, speed, child.materialize());
        if (minOffset != null && maxOffset != null) box.range(minOffset, maxOffset);
        return box;
    }
}
