package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for conditional {@link ShowWidget} rendering.
@NotNullByDefault
public final class Show extends AbstractWidgetSpec<Show> {
    /// Optional primitive boolean signal source.
    private final @Nullable ReadableBooleanSignal signal;
    /// Optional general boolean supplier source.
    private final @Nullable BooleanSupplier condition;
    /// Lazy branch builder returning a reusable {@link WidgetSpec}.
    private final Supplier<? extends WidgetSpec> builder;

    /// Constructs a show spec.
    private Show(WidgetModifiers modifiers, @Nullable ReadableBooleanSignal signal,
                     @Nullable BooleanSupplier condition, Supplier<? extends WidgetSpec> builder) {
        super(modifiers);
        this.signal = signal;
        this.condition = condition;
        this.builder = Objects.requireNonNull(builder, "builder");
    }

    /// Conditionally mounts {@code builder} when {@code signal} is {@code true}.
    public static Show when(ReadableBooleanSignal signal, Supplier<? extends WidgetSpec> builder) {
        return new Show(WidgetModifiers.EMPTY, Objects.requireNonNull(signal, "signal"), null, builder);
    }

    /// Conditionally mounts {@code builder} when {@code condition} returns {@code true}.
    public static Show when(BooleanSupplier condition, Supplier<? extends WidgetSpec> builder) {
        return new Show(WidgetModifiers.EMPTY, null, Objects.requireNonNull(condition, "condition"), builder);
    }

    @Override
    protected Show withModifiers(WidgetModifiers next) {
        return new Show(next, signal, condition, builder);
    }

    @Override
    protected Widget createWidget() {
        return signal != null ? ShowWidget.when(signal, builder) : ShowWidget.when(Objects.requireNonNull(condition), builder);
    }
}
