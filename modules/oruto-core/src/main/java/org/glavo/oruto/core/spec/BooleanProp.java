package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-boxing static-or-signal {@code boolean} property slot.
@NotNullByDefault
public final class BooleanProp {
    /// Unboxed boolean receiver avoiding {@link Boolean} allocation.
    @NotNullByDefault
    @FunctionalInterface
    public interface BooleanConsumer {
        /// Applies an unboxed boolean value.
        void accept(boolean value);
    }

    /// Shared static {@code true} slot.
    public static final BooleanProp TRUE = new BooleanProp(true, null);
    /// Shared static {@code false} slot.
    public static final BooleanProp FALSE = new BooleanProp(false, null);

    /// Static constant value.
    private final boolean constant;
    /// Optional primitive signal source.
    private final @Nullable ReadableBooleanSignal signal;

    /// Constructs a static or signal-backed boolean slot.
    private BooleanProp(boolean constant, @Nullable ReadableBooleanSignal signal) {
        this.constant = constant;
        this.signal = signal;
    }

    /// Returns a shared static boolean slot (zero allocations, zero subscriptions).
    public static BooleanProp of(boolean value) {
        return value ? TRUE : FALSE;
    }

    /// Wraps a primitive {@link ReadableBooleanSignal}.
    public static BooleanProp bind(ReadableBooleanSignal signal) {
        return new BooleanProp(false, Objects.requireNonNull(signal, "signal"));
    }

    /// Reports whether this slot observes a reactive signal.
    public boolean isDynamic() { return signal != null; }

    /// Reads the current unboxed value without subscribing.
    public boolean peek() { return signal != null ? signal.peek() : constant; }

    /// Applies the value immediately; registers a deduplicated mount effect only if dynamic.
    public void apply(Widget target, BooleanConsumer setter) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(setter, "setter");
        if (signal == null) {
            setter.accept(constant);
            return;
        }
        var source = signal;
        boolean initial = source.peek();
        setter.accept(initial);
        target.attachMountEffect(scope -> {
            boolean[] last = {initial};
            scope.effect(() -> {
                boolean next = source.get();
                if (next != last[0]) {
                    last[0] = next;
                    CoreInternalAccess.applyReactiveProp(target, () -> setter.accept(next));
                }
            });
        });
    }
}
