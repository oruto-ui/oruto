package org.glavo.oruto.base.reactive;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Lazy gated {@link Computation} subclasses backing {@code when(ReadableBooleanSignal)}.
///
/// While {@code active} is {@code false}, upstream edges are physically disconnected in
/// {@link Computation#collect()}. On an initial inactive pull, {@code upstream.peek()} is sampled
/// once untracked to establish a valid initial frozen value. Unobserved gate toggles are not tracked
/// in the background; reconciliation occurs on the next pull or re-observation.
///
/// Note: {@code when(...)} disconnects downstream reactive subscriptions and prevents downstream
/// recomputation, but does NOT stop external imperative producers (timers, network tasks, animations),
/// whose lifecycle remains owned by {@link EffectScope} or task handles.
@NotNullByDefault
final class GatedSignals {
    private GatedSignals() {}

    /// Gated reference signal.
    @NotNullByDefault
    static final class Ref<T extends @Nullable Object> extends Computation implements ReadableSignal<T> {
        private final ReadableSignal<T> upstream;
        private final ReadableBooleanSignal active;
        private @Nullable T value;
        private boolean initialized;

        Ref(ReadableSignal<T> upstream, ReadableBooleanSignal active) {
            this.upstream = Objects.requireNonNull(upstream, "upstream");
            this.active = Objects.requireNonNull(active, "active");
        }

        @Override
        boolean evaluate() {
            if (!active.get()) {
                if (!initialized) {
                    value = upstream.peek();
                    initialized = true;
                    return true;
                }
                return false;
            }
            T next = upstream.get();
            if (!initialized) {
                value = next;
                initialized = true;
                return true;
            }
            if (Objects.equals(value, next)) return false;
            value = next;
            return true;
        }

        @Override
        public T get() {
            read(true);
            return value;
        }

        @Override
        public T peek() {
            read(false);
            return value;
        }
    }

    /// Gated primitive boolean signal.
    @NotNullByDefault
    static final class Bool extends Computation implements ReadableBooleanSignal {
        private final ReadableBooleanSignal upstream;
        private final ReadableBooleanSignal active;
        private boolean value;
        private boolean initialized;

        Bool(ReadableBooleanSignal upstream, ReadableBooleanSignal active) {
            this.upstream = Objects.requireNonNull(upstream, "upstream");
            this.active = Objects.requireNonNull(active, "active");
        }

        @Override
        boolean evaluate() {
            if (!active.get()) {
                if (!initialized) {
                    value = upstream.peek();
                    initialized = true;
                    return true;
                }
                return false;
            }
            boolean next = upstream.get();
            if (!initialized || value != next) {
                value = next;
                initialized = true;
                return true;
            }
            return false;
        }

        @Override
        public boolean get() {
            read(true);
            return value;
        }

        @Override
        public boolean peek() {
            read(false);
            return value;
        }
    }

    /// Gated primitive int signal.
    @NotNullByDefault
    static final class Int extends Computation implements ReadableIntSignal {
        private final ReadableIntSignal upstream;
        private final ReadableBooleanSignal active;
        private int value;
        private boolean initialized;

        Int(ReadableIntSignal upstream, ReadableBooleanSignal active) {
            this.upstream = Objects.requireNonNull(upstream, "upstream");
            this.active = Objects.requireNonNull(active, "active");
        }

        @Override
        boolean evaluate() {
            if (!active.get()) {
                if (!initialized) {
                    value = upstream.peek();
                    initialized = true;
                    return true;
                }
                return false;
            }
            int next = upstream.get();
            if (!initialized || value != next) {
                value = next;
                initialized = true;
                return true;
            }
            return false;
        }

        @Override
        public int get() {
            read(true);
            return value;
        }

        @Override
        public int peek() {
            read(false);
            return value;
        }
    }

    /// Gated primitive long signal.
    @NotNullByDefault
    static final class Long extends Computation implements ReadableLongSignal {
        private final ReadableLongSignal upstream;
        private final ReadableBooleanSignal active;
        private long value;
        private boolean initialized;

        Long(ReadableLongSignal upstream, ReadableBooleanSignal active) {
            this.upstream = Objects.requireNonNull(upstream, "upstream");
            this.active = Objects.requireNonNull(active, "active");
        }

        @Override
        boolean evaluate() {
            if (!active.get()) {
                if (!initialized) {
                    value = upstream.peek();
                    initialized = true;
                    return true;
                }
                return false;
            }
            long next = upstream.get();
            if (!initialized || value != next) {
                value = next;
                initialized = true;
                return true;
            }
            return false;
        }

        @Override
        public long get() {
            read(true);
            return value;
        }

        @Override
        public long peek() {
            read(false);
            return value;
        }
    }

    /// Gated primitive float signal.
    @NotNullByDefault
    static final class Float extends Computation implements ReadableFloatSignal {
        private final ReadableFloatSignal upstream;
        private final ReadableBooleanSignal active;
        private float value;
        private boolean initialized;

        Float(ReadableFloatSignal upstream, ReadableBooleanSignal active) {
            this.upstream = Objects.requireNonNull(upstream, "upstream");
            this.active = Objects.requireNonNull(active, "active");
        }

        @Override
        boolean evaluate() {
            if (!active.get()) {
                if (!initialized) {
                    value = upstream.peek();
                    initialized = true;
                    return true;
                }
                return false;
            }
            float next = upstream.get();
            if (!initialized || java.lang.Float.compare(value, next) != 0) {
                value = next;
                initialized = true;
                return true;
            }
            return false;
        }

        @Override
        public float get() {
            read(true);
            return value;
        }

        @Override
        public float peek() {
            read(false);
            return value;
        }
    }

    /// Gated primitive double signal.
    @NotNullByDefault
    static final class Double extends Computation implements ReadableDoubleSignal {
        private final ReadableDoubleSignal upstream;
        private final ReadableBooleanSignal active;
        private double value;
        private boolean initialized;

        Double(ReadableDoubleSignal upstream, ReadableBooleanSignal active) {
            this.upstream = Objects.requireNonNull(upstream, "upstream");
            this.active = Objects.requireNonNull(active, "active");
        }

        @Override
        boolean evaluate() {
            if (!active.get()) {
                if (!initialized) {
                    value = upstream.peek();
                    initialized = true;
                    return true;
                }
                return false;
            }
            double next = upstream.get();
            if (!initialized || java.lang.Double.compare(value, next) != 0) {
                value = next;
                initialized = true;
                return true;
            }
            return false;
        }

        @Override
        public double get() {
            read(true);
            return value;
        }

        @Override
        public double peek() {
            read(false);
            return value;
        }
    }
}
