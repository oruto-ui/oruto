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

/// Immutable declarative specification for {@link FractionallySizedBoxWidget}.
@NotNullByDefault
public final class FractionallySizedBox extends AbstractWidgetSpec<FractionallySizedBox> {
    private final @Nullable FloatProp widthFactor;
    private final @Nullable FloatProp heightFactor;
    private final Alignment alignment;
    private final @Nullable WidgetSpec child;

    private FractionallySizedBox(WidgetModifiers modifiers, @Nullable FloatProp widthFactor,
                                 @Nullable FloatProp heightFactor, Alignment alignment, @Nullable WidgetSpec child) {
        super(modifiers);
        this.widthFactor = widthFactor;
        this.heightFactor = heightFactor;
        this.alignment = alignment;
        this.child = child;
    }

    /// Creates a fractional box spec wrapping {@code child}.
    public static FractionallySizedBox of(float widthFactor, float heightFactor, WidgetSpec child) {
        return new FractionallySizedBox(WidgetModifiers.EMPTY,
                FloatProp.of(widthFactor), FloatProp.of(heightFactor),
                Alignment.CENTER, Objects.requireNonNull(child, "child"));
    }

    /// Creates a fractional width box spec leaving height unconstrained.
    public static FractionallySizedBox width(float widthFactor, WidgetSpec child) {
        return of(widthFactor, Float.NaN, child);
    }

    /// Creates a fractional height box spec leaving width unconstrained.
    public static FractionallySizedBox height(float heightFactor, WidgetSpec child) {
        return of(Float.NaN, heightFactor, child);
    }

    @Override
    protected FractionallySizedBox withModifiers(WidgetModifiers next) {
        return new FractionallySizedBox(next, widthFactor, heightFactor, alignment, child);
    }

    /// Returns a copy setting a static horizontal fraction.
    public FractionallySizedBox widthFactor(float value) {
        return new FractionallySizedBox(modifiers, FloatProp.of(value), heightFactor, alignment, child);
    }

    /// Returns a copy binding a reactive horizontal fraction.
    public FractionallySizedBox widthFactor(ReadableFloatSignal signal) {
        return new FractionallySizedBox(modifiers, FloatProp.bind(signal), heightFactor, alignment, child);
    }

    /// Returns a copy setting a static vertical fraction.
    public FractionallySizedBox heightFactor(float value) {
        return new FractionallySizedBox(modifiers, widthFactor, FloatProp.of(value), alignment, child);
    }

    /// Returns a copy binding a reactive vertical fraction.
    public FractionallySizedBox heightFactor(ReadableFloatSignal signal) {
        return new FractionallySizedBox(modifiers, widthFactor, FloatProp.bind(signal), alignment, child);
    }

    /// Returns a copy setting child alignment.
    public FractionallySizedBox alignment(Alignment value) {
        return new FractionallySizedBox(modifiers, widthFactor, heightFactor,
                Objects.requireNonNull(value, "value"), child);
    }

    /// Returns a copy replacing the child spec.
    public FractionallySizedBox child(@Nullable WidgetSpec value) {
        return new FractionallySizedBox(modifiers, widthFactor, heightFactor, alignment, value);
    }

    @Override
    protected Widget createWidget() {
        var w = new FractionallySizedBoxWidget().alignment(alignment);
        if (widthFactor != null) widthFactor.apply(w, w::widthFactor);
        if (heightFactor != null) heightFactor.apply(w, w::heightFactor);
        if (child != null) w.child(child.materialize());
        return w;
    }
}
