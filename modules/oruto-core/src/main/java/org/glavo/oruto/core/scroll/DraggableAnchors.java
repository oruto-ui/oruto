package org.glavo.oruto.core.scroll;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable mapping between non-null logical anchor values and finite positions in logical pixels.
@NotNullByDefault
public final class DraggableAnchors<T> {
    /// Shared empty anchor map.
    private static final DraggableAnchors<Object> EMPTY = new DraggableAnchors<>(Map.of(), Float.NaN, Float.NaN);

    /// Ordered anchor-to-position map.
    private final @Unmodifiable Map<T, Float> positions;
    /// Smallest finite position, or {@link Float#NaN} when empty.
    private final float minAnchor;
    /// Largest finite position, or {@link Float#NaN} when empty.
    private final float maxAnchor;

    /// Stores a frozen map and precomputed bounds.
    private DraggableAnchors(@Unmodifiable Map<T, Float> positions, float minAnchor, float maxAnchor) {
        this.positions = positions;
        this.minAnchor = minAnchor;
        this.maxAnchor = maxAnchor;
    }

    /// Returns an empty anchor map.
    @SuppressWarnings("unchecked")
    public static <T> DraggableAnchors<T> empty() {
        return (DraggableAnchors<T>) EMPTY;
    }

    /// Creates a mutable builder preserving anchor insertion order.
    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    /// Returns the position of {@code value}, or {@link Float#NaN} if absent.
    public float positionOf(T value) {
        Objects.requireNonNull(value, "value");
        @Nullable Float pos = positions.get(value);
        return pos == null ? Float.NaN : pos;
    }

    /// Reports whether {@code value} is registered in this anchor map.
    public boolean hasAnchorFor(T value) {
        Objects.requireNonNull(value, "value");
        return positions.containsKey(value);
    }

    /// Returns the smallest anchor position, or {@link Float#NaN} when empty.
    public float minAnchor() {
        return minAnchor;
    }

    /// Returns the largest anchor position, or {@link Float#NaN} when empty.
    public float maxAnchor() {
        return maxAnchor;
    }

    /// Returns the number of registered anchors.
    public int size() {
        return positions.size();
    }

    /// Reports whether no anchors are registered.
    public boolean isEmpty() {
        return positions.isEmpty();
    }

    /// Returns an unmodifiable view of all anchor keys.
    public @Unmodifiable Set<T> keys() {
        return Collections.unmodifiableSet(positions.keySet());
    }

    /// Returns the anchor whose position is closest to {@code position}, or {@code null} when empty.
    public @Nullable T closestAnchor(float position) {
        if (positions.isEmpty() || !Float.isFinite(position)) return null;
        @Nullable T best = null;
        float bestDist = Float.POSITIVE_INFINITY;
        for (var entry : positions.entrySet()) {
            float dist = Math.abs(entry.getValue() - position);
            if (dist < bestDist) {
                bestDist = dist;
                best = entry.getKey();
            }
        }
        return best;
    }

    /// Returns the closest anchor in the requested search direction relative to {@code position},
    /// or falls back to {@code null} if no anchor lies in that direction.
    public @Nullable T closestAnchor(float position, boolean searchUpwards) {
        if (positions.isEmpty() || !Float.isFinite(position)) return null;
        @Nullable T best = null;
        float bestDist = Float.POSITIVE_INFINITY;
        for (var entry : positions.entrySet()) {
            float anchorPos = entry.getValue();
            float delta = searchUpwards ? anchorPos - position : position - anchorPos;
            if (delta >= 0f && delta < bestDist) {
                bestDist = delta;
                best = entry.getKey();
            }
        }
        return best;
    }

    /// Compares anchor mappings by value equality.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || (other instanceof DraggableAnchors<?> that && positions.equals(that.positions));
    }

    /// Hashes anchor mappings.
    @Override
    public int hashCode() {
        return positions.hashCode();
    }

    /// Returns a readable representation of registered anchors.
    @Override
    public String toString() {
        return "DraggableAnchors" + positions;
    }

    /// Mutable builder for {@link DraggableAnchors}.
    @NotNullByDefault
    public static final class Builder<T> {
        /// Ordered anchor entries under construction.
        private final LinkedHashMap<T, Float> map = new LinkedHashMap<>();

        /// Creates an empty builder.
        private Builder() {}

        /// Registers or replaces {@code value} at the finite logical position {@code position}.
        public Builder<T> at(T value, float position) {
            Objects.requireNonNull(value, "value");
            if (!Float.isFinite(position)) {
                throw new IllegalArgumentException("Anchor position must be finite: " + position);
            }
            map.put(value, position);
            return this;
        }

        /// Freezes the builder into an immutable {@link DraggableAnchors} snapshot.
        public DraggableAnchors<T> build() {
            if (map.isEmpty()) return empty();
            float min = Float.POSITIVE_INFINITY;
            float max = Float.NEGATIVE_INFINITY;
            for (float pos : map.values()) {
                if (pos < min) min = pos;
                if (pos > max) max = pos;
            }
            return new DraggableAnchors<>(Collections.unmodifiableMap(new LinkedHashMap<>(map)), min, max);
        }
    }
}
