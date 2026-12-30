package org.glavo.oruto.core.spec;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Show;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for conditional {@link Show} rendering.
@NotNullByDefault
public final class ShowSpec extends AbstractWidgetSpec<ShowSpec> {
    /// Optional primitive boolean signal source.
    private final @Nullable ReadableBooleanSignal signal;
    /// Optional general boolean supplier source.
    private final @Nullable BooleanSupplier condition;
    /// Lazy branch builder returning a reusable {@link WidgetSpec}.
    private final Supplier<? extends WidgetSpec> builder;

    /// Constructs a show spec.
    private ShowSpec(WidgetModifiers modifiers, @Nullable ReadableBooleanSignal signal,
                     @Nullable BooleanSupplier condition, Supplier<? extends WidgetSpec> builder) {
        super(modifiers);
        this.signal = signal;
        this.condition = condition;
        this.builder = Objects.requireNonNull(builder, "builder");
    }

    /// Conditionally mounts {@code builder} when {@code signal} is {@code true}.
    public static ShowSpec when(ReadableBooleanSignal signal, Supplier<? extends WidgetSpec> builder) {
        return new ShowSpec(WidgetModifiers.EMPTY, Objects.requireNonNull(signal, "signal"), null, builder);
    }

    /// Conditionally mounts {@code builder} when {@code condition} returns {@code true}.
    public static ShowSpec when(BooleanSupplier condition, Supplier<? extends WidgetSpec> builder) {
        return new ShowSpec(WidgetModifiers.EMPTY, null, Objects.requireNonNull(condition, "condition"), builder);
    }

    @Override
    protected ShowSpec withModifiers(WidgetModifiers next) {
        return new ShowSpec(next, signal, condition, builder);
    }

    @Override
    protected Widget createWidget() {
        return signal != null ? Show.when(signal, builder) : Show.when(Objects.requireNonNull(condition), builder);
    }
}
