package org.glavo.oruto.core.spec;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Static-or-signal property slot creating zero reactive subscriptions for constant values.
@NotNullByDefault
public final class Prop<T> {
    /// Static constant value when {@link #signal} is null.
    private final @Nullable T constant;
    /// Optional reactive source.
    private final @Nullable ReadableSignal<T> signal;

    /// Constructs a static or signal-backed slot.
    private Prop(@Nullable T constant, @Nullable ReadableSignal<T> signal) {
        this.constant = constant;
        this.signal = signal;
    }

    /// Wraps a static value (creates zero subscriptions).
    public static <T> Prop<T> of(@Nullable T value) {
        return new Prop<>(value, null);
    }

    /// Wraps a reactive signal source.
    public static <T> Prop<T> bind(ReadableSignal<T> signal) {
        return new Prop<>(null, Objects.requireNonNull(signal, "signal"));
    }

    /// Reports whether this slot observes a reactive signal.
    public boolean isDynamic() {
        return signal != null;
    }

    /// Returns the current value without subscribing.
    public @Nullable T peek() {
        return signal != null ? signal.peek() : constant;
    }

    /// Returns the current value, registering a reactive dependency when backed by a signal.
    public @Nullable T get() {
        return signal != null ? signal.get() : constant;
    }

    /// Writes this slot into {@code builder}, using zero-subscription {@code set} for static values.
    public void bindStyle(StyleBuilder builder, StyleKey<T> key) {
        Objects.requireNonNull(builder, "builder");
        Objects.requireNonNull(key, "key");
        if (signal == null) {
            if (constant != null) builder.set(key, constant);
        } else {
            var source = signal;
            builder.bind(key, source::get);
        }
    }

    /// Applies the initial value immediately; attaches a deduplicated mount effect only if dynamic.
    public void apply(Widget target, Consumer<@Nullable T> setter) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(setter, "setter");
        if (signal == null) {
            setter.accept(constant);
            return;
        }
        var source = signal;
        @Nullable T initial = source.peek();
        setter.accept(initial);
        target.attachMountEffect(scope -> {
            @SuppressWarnings("unchecked")
            @Nullable T[] last = (T[]) new Object[]{initial};
            scope.effect(() -> {
                @Nullable T next = source.get();
                if (!Objects.equals(next, last[0])) {
                    last[0] = next;
                    CoreInternalAccess.applyReactiveProp(target, () -> setter.accept(next));
                }
            });
        });
    }
}
