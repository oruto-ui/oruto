package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.FloatProp;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link AspectRatioWidget}.
@NotNullByDefault
public final class AspectRatio extends AbstractWidgetSpec<AspectRatio> {
    private final FloatProp ratio;
    private final @Nullable WidgetSpec child;

    private AspectRatio(WidgetModifiers modifiers, FloatProp ratio, @Nullable WidgetSpec child) {
        super(modifiers);
        this.ratio = ratio;
        this.child = child;
    }

    /// Creates an aspect-ratio spec enforcing {@code ratio} (`width / height`) around {@code child}.
    public static AspectRatio of(float ratio, WidgetSpec child) {
        return new AspectRatio(WidgetModifiers.EMPTY, FloatProp.of(ratio), Objects.requireNonNull(child, "child"));
    }

    /// Creates a reactive aspect-ratio spec bound to {@code ratio}.
    public static AspectRatio of(ReadableFloatSignal ratio, WidgetSpec child) {
        return new AspectRatio(WidgetModifiers.EMPTY, FloatProp.bind(ratio), Objects.requireNonNull(child, "child"));
    }

    @Override
    protected AspectRatio withModifiers(WidgetModifiers next) {
        return new AspectRatio(next, ratio, child);
    }

    /// Returns a copy replacing the child spec.
    public AspectRatio child(@Nullable WidgetSpec value) {
        return new AspectRatio(modifiers, ratio, value);
    }

    @Override
    protected Widget createWidget() {
        var widget = new AspectRatioWidget(ratio.isDynamic() ? Math.max(0.001f, ratio.peek()) : ratio.peek());
        if (ratio.isDynamic()) ratio.apply(widget, widget::aspectRatio);
        if (child != null) widget.child(child.materialize());
        return widget;
    }
}
