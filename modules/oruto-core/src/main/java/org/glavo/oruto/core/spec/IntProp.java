package org.glavo.oruto.core.spec;

import java.util.Objects;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-boxing static-or-signal {@code int} property slot.
@NotNullByDefault
public final class IntProp {
    /// Static constant value.
    private final int constant;
    /// Optional primitive signal source.
    private final @Nullable ReadableIntSignal signal;

    /// Constructs a static or signal-backed int slot.
    private IntProp(int constant, @Nullable ReadableIntSignal signal) {
        this.constant = constant;
        this.signal = signal;
    }

    /// Wraps a static {@code int} value (zero subscriptions).
    public static IntProp of(int value) {
        return new IntProp(value, null);
    }

    /// Wraps a primitive {@link ReadableIntSignal}.
    public static IntProp bind(ReadableIntSignal signal) {
        return new IntProp(0, Objects.requireNonNull(signal, "signal"));
    }

    /// Reports whether this slot observes a reactive signal.
    public boolean isDynamic() { return signal != null; }

    /// Reads the current unboxed value without subscribing.
    public int peek() { return signal != null ? signal.peek() : constant; }

    /// Applies the value immediately; registers a deduplicated mount effect only if dynamic.
    public void apply(Widget target, IntConsumer setter) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(setter, "setter");
        if (signal == null) {
            setter.accept(constant);
            return;
        }
        var source = signal;
        int initial = source.peek();
        setter.accept(initial);
        target.attachMountEffect(scope -> {
            int[] last = {initial};
            scope.effect(() -> {
                int next = source.get();
                if (next != last[0]) {
                    last[0] = next;
                    CoreInternalAccess.applyReactiveProp(target, () -> setter.accept(next));
                }
            });
        });
    }
}
