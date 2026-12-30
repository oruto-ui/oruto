package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-boxing static-or-signal {@code float} property slot.
@NotNullByDefault
public final class FloatProp {
    /// Unboxed float receiver avoiding {@link Float} allocation.
    @NotNullByDefault
    @FunctionalInterface
    public interface FloatConsumer {
        /// Applies an unboxed float value.
        void accept(float value);
    }

    /// Static constant value.
    private final float constant;
    /// Optional primitive signal source.
    private final @Nullable ReadableFloatSignal signal;

    /// Constructs a static or signal-backed float slot.
    private FloatProp(float constant, @Nullable ReadableFloatSignal signal) {
        this.constant = constant;
        this.signal = signal;
    }

    /// Wraps a static {@code float} value (zero subscriptions).
    public static FloatProp of(float value) {
        return new FloatProp(value, null);
    }

    /// Wraps a primitive {@link ReadableFloatSignal}.
    public static FloatProp bind(ReadableFloatSignal signal) {
        return new FloatProp(0f, Objects.requireNonNull(signal, "signal"));
    }

    /// Reports whether this slot observes a reactive signal.
    public boolean isDynamic() { return signal != null; }

    /// Reads the current unboxed value without subscribing.
    public float peek() { return signal != null ? signal.peek() : constant; }

    /// Applies the value immediately; registers a deduplicated mount effect only if dynamic.
    public void apply(Widget target, FloatConsumer setter) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(setter, "setter");
        if (signal == null) {
            setter.accept(constant);
            return;
        }
        var source = signal;
        float initial = source.peek();
        setter.accept(initial);
        target.attachMountEffect(scope -> {
            float[] last = {initial};
            scope.effect(() -> {
                float next = source.get();
                if (Float.compare(next, last[0]) != 0) {
                    last[0] = next;
                    setter.accept(next);
                }
            });
        });
    }
}
