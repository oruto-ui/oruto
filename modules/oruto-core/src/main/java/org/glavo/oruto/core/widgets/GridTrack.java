package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Sizing definition for a single column or row track in a {@link GridWidget}.
@NotNullByDefault
public sealed interface GridTrack permits
        GridTrack.Fixed,
        GridTrack.Fr,
        GridTrack.Auto,
        GridTrack.MinMax,
        GridTrack.MinMaxFr {

    /// Shared singleton instance for content-fitted tracks.
    Auto AUTO = new Auto();

    /// Fixed logical extent.
    ///
    /// @param size non-negative finite track size in logical units
    @NotNullByDefault
    record Fixed(float size) implements GridTrack {
        /// Validates that {@code size} is finite and non-negative.
        public Fixed {
            if (!(size >= 0) || !Float.isFinite(size)) {
                throw new IllegalArgumentException("Track size must be finite and non-negative: " + size);
            }
        }
    }

    /// Fractional share of remaining free space.
    ///
    /// @param weight strictly positive finite flex weight
    @NotNullByDefault
    record Fr(float weight) implements GridTrack {
        /// Validates that {@code weight} is finite and strictly positive.
        public Fr {
            if (!(weight > 0) || !Float.isFinite(weight)) {
                throw new IllegalArgumentException("Track weight must be finite and positive: " + weight);
            }
        }
    }

    /// Content-fitted track sized from child intrinsic and measured extents.
    @NotNullByDefault
    record Auto() implements GridTrack {}

    /// Track constrained between {@code minSize} and {@code maxSize} (which may be {@link Float#POSITIVE_INFINITY}).
    ///
    /// @param minSize non-negative finite lower bound
    /// @param maxSize upper bound greater than or equal to {@code minSize}; may be {@code +Infinity}
    @NotNullByDefault
    record MinMax(float minSize, float maxSize) implements GridTrack {
        /// Validates track bounds.
        public MinMax {
            if (!(minSize >= 0) || !Float.isFinite(minSize) || Float.isNaN(maxSize) || maxSize < minSize) {
                throw new IllegalArgumentException("Invalid minmax track bounds: " + minSize + ", " + maxSize);
            }
        }
    }

    /// Fractional track with a hard minimum extent floor.
    ///
    /// @param minSize non-negative finite floor in logical units
    /// @param maxFr   strictly positive finite flex weight when space exceeds the floor
    @NotNullByDefault
    record MinMaxFr(float minSize, float maxFr) implements GridTrack {
        /// Validates minimum floor and fractional weight.
        public MinMaxFr {
            if (!(minSize >= 0) || !Float.isFinite(minSize) || !(maxFr > 0) || !Float.isFinite(maxFr)) {
                throw new IllegalArgumentException("Invalid minmaxFr track: " + minSize + ", " + maxFr);
            }
        }
    }

    /// Creates a fixed-size track in logical units.
    static Fixed px(float size) {
        return new Fixed(size);
    }

    /// Creates a fractional track sharing remaining free space.
    static Fr fr(float weight) {
        return new Fr(weight);
    }

    /// Returns the shared content-fitted track definition.
    static Auto auto() {
        return AUTO;
    }

    /// Creates a bounded track between {@code minSize} and {@code maxSize}.
    static MinMax minmax(float minSize, float maxSize) {
        return new MinMax(minSize, maxSize);
    }

    /// Creates a fractional track guaranteed never to shrink below {@code minSize}.
    static MinMaxFr minmaxFr(float minSize, float maxFr) {
        return new MinMaxFr(minSize, maxFr);
    }

    /// Repeats {@code track} {@code count} times as an immutable list.
    static @Unmodifiable List<GridTrack> repeat(int count, GridTrack track) {
        Objects.requireNonNull(track, "track");
        if (count < 1) {
            throw new IllegalArgumentException("Repeat count must be at least 1: " + count);
        }
        return Collections.nCopies(count, track);
    }

    /// Copies and validates a list of track definitions against null elements.
    static @Unmodifiable List<GridTrack> copyOf(List<? extends GridTrack> tracks) {
        Objects.requireNonNull(tracks, "tracks");
        if (tracks.isEmpty()) {
            return List.of();
        }
        var copy = new ArrayList<GridTrack>(tracks.size());
        for (var track : tracks) {
            copy.add(Objects.requireNonNull(track, "track"));
        }
        return List.copyOf(copy);
    }
}
