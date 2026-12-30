package org.glavo.oruto.core.spec;

import java.util.Objects;
import java.util.function.DoubleConsumer;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-boxing static-or-signal {@code double} property slot.
@NotNullByDefault
public final class DoubleProp {
    /// Static constant value.
    private final double constant;
    /// Optional primitive signal source.
    private final @Nullable ReadableDoubleSignal signal;

    /// Constructs a static or signal-backed double slot.
    private DoubleProp(double constant, @Nullable ReadableDoubleSignal signal) {
        this.constant = constant;
        this.signal = signal;
    }

    /// Wraps a static {@code double} value (zero subscriptions).
    public static DoubleProp of(double value) {
        return new DoubleProp(value, null);
    }

    /// Wraps a primitive {@link ReadableDoubleSignal}.
    public static DoubleProp bind(ReadableDoubleSignal signal) {
        return new DoubleProp(0.0, Objects.requireNonNull(signal, "signal"));
    }

    /// Reports whether this slot observes a reactive signal.
    public boolean isDynamic() { return signal != null; }

    /// Reads the current unboxed value without subscribing.
    public double peek() { return signal != null ? signal.peek() : constant; }

    /// Applies the value immediately; registers a deduplicated mount effect only if dynamic.
    public void apply(Widget target, DoubleConsumer setter) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(setter, "setter");
        if (signal == null) {
            setter.accept(constant);
            return;
        }
        var source = signal;
        double initial = source.peek();
        setter.accept(initial);
        target.attachMountEffect(scope -> {
            double[] last = {initial};
            scope.effect(() -> {
                double next = source.get();
                if (Double.compare(next, last[0]) != 0) {
                    last[0] = next;
                    CoreInternalAccess.applyReactiveProp(target, () -> setter.accept(next));
                }
            });
        });
    }
}
