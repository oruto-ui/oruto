package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.jetbrains.annotations.NotNullByDefault;

/// Internal adapters bridging primitive reactive signals onto existing boxed {@link ReadableSignal} APIs.
@NotNullByDefault
final class SignalAdapters {
    /// Utility holder only.
    private SignalAdapters() {}

    /// Wraps a primitive {@link ReadableBooleanSignal} as a boxed {@link ReadableSignal}.
    static ReadableSignal<Boolean> box(ReadableBooleanSignal source) {
        Objects.requireNonNull(source, "source");
        return new ReadableSignal<>() {
            @Override public Boolean get() { return source.get(); }
            @Override public Boolean peek() { return source.peek(); }
        };
    }

    /// Wraps a primitive {@link ReadableFloatSignal} as a boxed {@link ReadableSignal}.
    static ReadableSignal<Float> box(ReadableFloatSignal source) {
        Objects.requireNonNull(source, "source");
        return new ReadableSignal<>() {
            @Override public Float get() { return source.get(); }
            @Override public Float peek() { return source.peek(); }
        };
    }

    /// Wraps a primitive {@link ReadableDoubleSignal} as a boxed {@link ReadableSignal}.
    static ReadableSignal<Double> box(ReadableDoubleSignal source) {
        Objects.requireNonNull(source, "source");
        return new ReadableSignal<>() {
            @Override public Double get() { return source.get(); }
            @Override public Double peek() { return source.peek(); }
        };
    }
}
