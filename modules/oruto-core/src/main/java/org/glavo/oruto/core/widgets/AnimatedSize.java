package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.TransitionSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link AnimatedSizeWidget}.
@NotNullByDefault
public final class AnimatedSize extends AbstractWidgetSpec<AnimatedSize> {
    /// Sole child spec animated across size changes.
    private final WidgetSpec child;
    /// Optional explicit size transition overriding the widget default.
    private final @Nullable TransitionSpec transition;

    /// Constructs a declarative animated-size wrapper.
    private AnimatedSize(WidgetModifiers modifiers, WidgetSpec child, @Nullable TransitionSpec transition) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.transition = transition;
    }

    /// Creates a declarative animated-size container wrapping {@code child}.
    public static AnimatedSize of(WidgetSpec child) {
        return new AnimatedSize(WidgetModifiers.EMPTY, child, null);
    }

    @Override
    protected AnimatedSize withModifiers(WidgetModifiers next) {
        return new AnimatedSize(next, child, transition);
    }

    /// Returns a copy configuring the size animation spring.
    public AnimatedSize spring(SpringSpec spring) {
        return transition(new SpringTransition(Objects.requireNonNull(spring, "spring")));
    }

    /// Returns a copy configuring the size transition curve.
    public AnimatedSize transition(TransitionSpec transition) {
        return new AnimatedSize(modifiers, child, Objects.requireNonNull(transition, "transition"));
    }

    @Override
    protected Widget createWidget() {
        var widget = AnimatedSizeWidget.create().child(child.materialize());
        if (transition != null) widget.transition(transition);
        return widget;
    }
}
