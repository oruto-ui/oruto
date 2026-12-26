package org.glavo.oruto.core.animation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable scalar track. Cue history belongs to each playback controller.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Timeline {
    /// Key frames ordered by increasing time.
    private final @Unmodifiable List<KeyFrame> frames;
    /// Crossings ordered by increasing time.
    private final @Unmodifiable List<Cue> cues;

    /// Time, dispatch policy and callback for one crossing.
    @NotNullByDefault
    private record Cue(float fraction, boolean once, Runnable action) {}

    /// Creates a track with strictly increasing frames spanning zero to one.
    public Timeline(List<KeyFrame> frames) {
        this(List.copyOf(frames), List.of());
        if (this.frames.size() < 2 || this.frames.getFirst().fraction() != 0
                || this.frames.getLast().fraction() != 1) {
            throw new IllegalArgumentException("A timeline must span [0, 1]");
        }
        for (int i = 1; i < this.frames.size(); i++) {
            if (this.frames.get(i).fraction() <= this.frames.get(i - 1).fraction()) {
                throw new IllegalArgumentException("Unordered key frames");
            }
        }
    }

    /// Shares validated frames when adding cues.
    private Timeline(@Unmodifiable List<KeyFrame> frames, @Unmodifiable List<Cue> cues) {
        this.frames = frames;
        this.cues = cues;
    }

    /// Snapshots a sequence of key frames.
    public static Timeline of(KeyFrame... frames) {
        return new Timeline(List.of(frames));
    }

    /// Adds a cue fired on each crossing in either direction, including seeks.
    public Timeline cue(float fraction, Runnable action) {
        return withCue(fraction, false, action);
    }

    /// Adds a cue fired only on the first crossing per controller.
    public Timeline cueOnce(float fraction, Runnable action) {
        return withCue(fraction, true, action);
    }

    /// Preserves registration order for simultaneous forward cues.
    private Timeline withCue(float fraction, boolean once, Runnable action) {
        checkFraction(fraction);
        var copy = new ArrayList<>(cues);
        copy.add(new Cue(fraction, once, Objects.requireNonNull(action)));
        copy.sort(Comparator.comparingDouble(Cue::fraction));
        return new Timeline(frames, List.copyOf(copy));
    }

    /// Validates an absolute normalized time.
    static void checkFraction(float fraction) {
        if (!(fraction >= 0 && fraction <= 1)) throw new IllegalArgumentException("Invalid time fraction");
    }

    /// Samples a normalized time without firing any cues.
    public float sample(float fraction) {
        checkFraction(fraction);
        int lo = 0, hi = frames.size() - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (frames.get(mid).fraction() <= fraction) lo = mid;
            else hi = mid;
        }
        KeyFrame a = frames.get(lo), b = frames.get(hi);
        if (fraction == a.fraction()) return a.value();
        if (fraction == b.fraction()) return b.value();
        float t = b.easing().apply((fraction - a.fraction()) / (b.fraction() - a.fraction()));
        return (float) (a.value() + ((double) b.value() - a.value()) * t);
    }

    /// Number of crossing flags required for a playback instance.
    int cueCount() {
        return cues.size();
    }

    /// Excludes the source endpoint to avoid refiring on an exact key-frame hit.
    void cross(float from, float to, boolean[] fired, Animation owner) {
        if (from == to) return;
        boolean forward = from < to;
        for (int i = 0; i < cues.size(); i++) {
            int index = forward ? i : cues.size() - 1 - i;
            Cue cue = cues.get(index);
            if (fired[index]) continue;
            boolean reached = forward ? from < cue.fraction && cue.fraction <= to
                    : to <= cue.fraction && cue.fraction < from;
            if (reached) {
                fired[index] = cue.once;
                owner.dispatch(cue.action);
            }
        }
    }
}
