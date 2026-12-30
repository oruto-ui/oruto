package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/// Immutable tracks ordered by target slot.
@NotNullByDefault
public final class CompositionTrackTable {
    /// Shared static scene table.
    public static final CompositionTrackTable EMPTY = new CompositionTrackTable(List.of());

    /// Dense slot order shared with the sampled pose.
    private final @Unmodifiable List<CompositionTrack> tracks;
    /// Cached flag indicating whether any track evaluates live scroll-node offsets.
    private final boolean scrollTracks;

    /// Snapshots sorted tracks.
    private CompositionTrackTable(List<CompositionTrack> tracks) {
        this.tracks = List.copyOf(tracks);
        boolean hasScroll = false;
        for (var track : this.tracks) {
            if (track instanceof ScrollOpacityTrack || track instanceof ScrollTransformTrack) {
                hasScroll = true;
                break;
            }
        }
        this.scrollTracks = hasScroll;
    }

    /// Reports whether this table contains any scroll-driven expression tracks.
    public boolean hasScrollTracks() {
        return scrollTracks;
    }

    /// All tracks in ascending slot order.
    public @Unmodifiable List<CompositionTrack> tracks() {
        return tracks;
    }

    /// Number of animated slots.
    public int size() {
        return tracks.size();
    }

    /// Whether no sampling is required.
    public boolean isEmpty() {
        return tracks.isEmpty();
    }

    /// Looks up a track by positive slot.
    public @Nullable CompositionTrack find(long slotId) {
        int lo = 0, hi = size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            var track = tracks.get(mid);
            if (track.slotId() == slotId) return track;
            if (track.slotId() < slotId) lo = mid + 1;
            else hi = mid - 1;
        }
        return null;
    }

    /// Whether time can still advance a track. Endpoint delivery is per consumer.
    public boolean hasActiveTracks(long nowNanos) {
        for (int i = 0; i < size(); i++) if (tracks.get(i).isActiveAt(nowNanos)) return true;
        return false;
    }

    /// Compares descriptors independent of insertion order.
    @Override public boolean equals(@Nullable Object other) {
        return other == this || other instanceof CompositionTrackTable table && tracks.equals(table.tracks);
    }

    /// Hash of the ordered descriptors.
    @Override public int hashCode() {
        return tracks.hashCode();
    }

    /// Reusable projection accumulator.
    @NotNullByDefault
    public static final class Builder {
        /// Pending descriptors.
        private final ArrayList<CompositionTrack> entries = new ArrayList<>();

        /// Starts empty.
        public Builder() {}

        /// Registers a descriptor.
        public Builder add(CompositionTrack track) {
            entries.add(track);
            return this;
        }

        /// Number of descriptors accumulated so far.
        public int size() {
            return entries.size();
        }

        /// Captures the tracks belonging to one reusable subtree.
        public @Unmodifiable List<CompositionTrack> snapshotFrom(int start) {
            return start == size() ? List.of() : List.copyOf(entries.subList(start, size()));
        }

        /// Clears pending descriptors without changing previous snapshots.
        public void clear() {
            entries.clear();
        }

        /// Rejects duplicate targets.
        public CompositionTrackTable build() {
            if (entries.isEmpty()) return EMPTY;
            entries.sort(Comparator.comparingLong(CompositionTrack::slotId));
            long last = 0;
            for (var entry : entries) {
                if (last == entry.slotId()) throw new IllegalArgumentException("Duplicate composition slot");
                last = entry.slotId();
            }
            return new CompositionTrackTable(entries);
        }
    }
}
