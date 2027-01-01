package org.glavo.oruto.core.saveable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.DoubleSignal;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.scroll.SliverAnchor;
import org.glavo.oruto.core.widgets.ScrollAnchor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Standard zero-reflection {@link StateSaver} factories for immutable values, signals, collections, and scroll anchors.
@NotNullByDefault
public final class StateSavers {
    /// Immutable two-axis scroll offset snapshot saved by {@code ScrollViewWidget}.
    @NotNullByDefault
    public record ScrollOffsetSnapshot(double x, double y) {
        /// Rejects non-finite coordinates before snapshotting or restoring.
        public ScrollOffsetSnapshot {
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                throw new IllegalArgumentException("Scroll offsets must be finite: (" + x + ", " + y + ")");
            }
        }
    }

    /// Reusable saver for {@link IntSignal}.
    private static final StateSaver<IntSignal, Integer> INT_SIGNAL =
            StateSaver.of(Integer.class, IntSignal::peek, Signal::ofInt);
    /// Reusable saver for {@link DoubleSignal}.
    private static final StateSaver<DoubleSignal, Double> DOUBLE_SIGNAL =
            StateSaver.of(Double.class, DoubleSignal::peek, Signal::ofDouble);
    /// Reusable saver for {@link FloatSignal}.
    private static final StateSaver<FloatSignal, Float> FLOAT_SIGNAL =
            StateSaver.of(Float.class, FloatSignal::peek, Signal::ofFloat);
    /// Reusable saver for {@link BooleanSignal}.
    private static final StateSaver<BooleanSignal, Boolean> BOOLEAN_SIGNAL =
            StateSaver.of(Boolean.class, BooleanSignal::peek, Signal::ofBoolean);
    /// Reusable saver for {@code Signal<String>}.
    private static final StateSaver<Signal<String>, String> STRING_SIGNAL =
            StateSaver.of(String.class, Signal::peek, Signal::of);
    /// Reusable saver for {@link ScrollAnchor}.
    private static final StateSaver<ScrollAnchor, ScrollAnchor> SCROLL_ANCHOR = identity(ScrollAnchor.class);
    /// Reusable saver for {@link SliverAnchor}.
    private static final StateSaver<SliverAnchor, SliverAnchor> SLIVER_ANCHOR = identity(SliverAnchor.class);
    /// Reusable saver for {@link ScrollOffsetSnapshot}.
    private static final StateSaver<ScrollOffsetSnapshot, ScrollOffsetSnapshot> SCROLL_OFFSET_2D =
            identity(ScrollOffsetSnapshot.class);

    /// Utility holder only.
    private StateSavers() {}

    /// Returns a saver storing immutable values of {@code type} directly without transformation.
    public static <T> StateSaver<T, T> identity(Class<T> type) {
        Objects.requireNonNull(type, "type");
        return StateSaver.of(type, value -> value, saved -> saved);
    }

    /// Returns a saver capturing a {@link Signal}'s current value via {@link Signal#peek()} and restoring a fresh signal.
    public static <T, S> StateSaver<Signal<T>, S> signal(StateSaver<T, S> elementSaver) {
        Objects.requireNonNull(elementSaver, "elementSaver");
        return StateSaver.of(
                elementSaver.snapshotType(),
                sig -> elementSaver.save(sig.peek()),
                saved -> {
                    @Nullable T restored = elementSaver.restore(saved);
                    return restored == null ? null : Signal.of(restored);
                });
    }

    /// Returns a saver for {@link IntSignal}.
    public static StateSaver<IntSignal, Integer> intSignal() {
        return INT_SIGNAL;
    }

    /// Returns a saver for {@link DoubleSignal}.
    public static StateSaver<DoubleSignal, Double> doubleSignal() {
        return DOUBLE_SIGNAL;
    }

    /// Returns a saver for {@link FloatSignal}.
    public static StateSaver<FloatSignal, Float> floatSignal() {
        return FLOAT_SIGNAL;
    }

    /// Returns a saver for {@link BooleanSignal}.
    public static StateSaver<BooleanSignal, Boolean> booleanSignal() {
        return BOOLEAN_SIGNAL;
    }

    /// Returns a saver for {@code Signal<String>}.
    public static StateSaver<Signal<String>, String> stringSignal() {
        return STRING_SIGNAL;
    }

    /// Returns a saver producing an immutable {@link List} snapshot, skipping elements saved as {@code null}.
    /// Falls back to {@code null} if any stored element fails {@code elementSaver.snapshotType()} checking.
    @SuppressWarnings("unchecked")
    public static <E, SE> StateSaver<List<E>, @Unmodifiable List<SE>> list(StateSaver<E, SE> elementSaver) {
        Objects.requireNonNull(elementSaver, "elementSaver");
        Class<SE> elementType = elementSaver.snapshotType();
        Class<@Unmodifiable List<SE>> listType = (Class<@Unmodifiable List<SE>>) (Class<?>) List.class;
        return StateSaver.of(
                listType,
                values -> {
                    var encoded = new ArrayList<SE>(values.size());
                    for (E value : values) {
                        @Nullable SE snap = elementSaver.save(value);
                        if (snap != null) encoded.add(snap);
                    }
                    return List.copyOf(encoded);
                },
                saved -> {
                    var decoded = new ArrayList<E>(saved.size());
                    for (Object raw : saved) {
                        if (!elementType.isInstance(raw)) return null;
                        @Nullable E item = elementSaver.restore(elementType.cast(raw));
                        if (item == null) return null;
                        decoded.add(item);
                    }
                    return List.copyOf(decoded);
                });
    }

    /// Returns a saver producing an immutable {@link Set} snapshot, skipping elements saved as {@code null}.
    /// Falls back to {@code null} if any stored element fails {@code elementSaver.snapshotType()} checking.
    @SuppressWarnings("unchecked")
    public static <E, SE> StateSaver<Set<E>, @Unmodifiable Set<SE>> set(StateSaver<E, SE> elementSaver) {
        Objects.requireNonNull(elementSaver, "elementSaver");
        Class<SE> elementType = elementSaver.snapshotType();
        Class<@Unmodifiable Set<SE>> setType = (Class<@Unmodifiable Set<SE>>) (Class<?>) Set.class;
        return StateSaver.of(
                setType,
                values -> {
                    var encoded = new LinkedHashSet<SE>(values.size());
                    for (E value : values) {
                        @Nullable SE snap = elementSaver.save(value);
                        if (snap != null) encoded.add(snap);
                    }
                    return Set.copyOf(encoded);
                },
                saved -> {
                    var decoded = new LinkedHashSet<E>(saved.size());
                    for (Object raw : saved) {
                        if (!elementType.isInstance(raw)) return null;
                        @Nullable E item = elementSaver.restore(elementType.cast(raw));
                        if (item == null) return null;
                        decoded.add(item);
                    }
                    return Set.copyOf(decoded);
                });
    }

    /// Returns a saver producing an immutable string-keyed {@link Map} snapshot, skipping entries saved as {@code null}.
    /// Falls back to {@code null} if any stored key or value fails runtime type checking.
    @SuppressWarnings("unchecked")
    public static <V, SV> StateSaver<Map<String, V>, @Unmodifiable Map<String, SV>> map(StateSaver<V, SV> valueSaver) {
        Objects.requireNonNull(valueSaver, "valueSaver");
        Class<SV> valueType = valueSaver.snapshotType();
        Class<@Unmodifiable Map<String, SV>> mapType =
                (Class<@Unmodifiable Map<String, SV>>) (Class<?>) Map.class;
        return StateSaver.of(
                mapType,
                entries -> {
                    var encoded = new LinkedHashMap<String, SV>(entries.size());
                    for (var entry : entries.entrySet()) {
                        @Nullable SV snap = valueSaver.save(entry.getValue());
                        if (snap != null) encoded.put(entry.getKey(), snap);
                    }
                    return Map.copyOf(encoded);
                },
                saved -> {
                    var decoded = new LinkedHashMap<String, V>(saved.size());
                    for (var entry : ((Map<?, ?>) saved).entrySet()) {
                        if (!(entry.getKey() instanceof String k) || !valueType.isInstance(entry.getValue())) {
                            return null;
                        }
                        @Nullable V item = valueSaver.restore(valueType.cast(entry.getValue()));
                        if (item == null) return null;
                        decoded.put(k, item);
                    }
                    return Map.copyOf(decoded);
                });
    }

    /// Returns a saver for {@link ScrollAnchor}.
    public static StateSaver<ScrollAnchor, ScrollAnchor> scrollAnchor() {
        return SCROLL_ANCHOR;
    }

    /// Returns a saver for {@link SliverAnchor}.
    public static StateSaver<SliverAnchor, SliverAnchor> sliverAnchor() {
        return SLIVER_ANCHOR;
    }

    /// Returns a saver for {@link ScrollOffsetSnapshot}.
    public static StateSaver<ScrollOffsetSnapshot, ScrollOffsetSnapshot> scrollOffset2D() {
        return SCROLL_OFFSET_2D;
    }
}
