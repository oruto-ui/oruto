package org.glavo.oruto.core.animation;

import java.util.HashSet;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Composes standalone tracks at their natural durations under one playback rate.
/// Each track can belong to only one group. Bind the outermost group to a UI scope.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AnimationGroup extends Animation {
    /// Tracks in declaration order, including nested groups.
    private final Animation @Unmodifiable [] children;
    /// Start times relative to the beginning of the group.
    private final long @Unmodifiable [] offsets;

    /// Takes ownership only after all children and times have been validated.
    private AnimationGroup(long duration, Animation[] children, long[] offsets) {
        super(duration);
        this.children = children;
        this.offsets = offsets;
        for (var child : children) child.joinGroup(this);
    }

    /// Starts each child when the previous child ends.
    public static AnimationGroup sequence(Animation... children) {
        return compose(children, true, 0);
    }

    /// Starts every child together.
    public static AnimationGroup parallel(Animation... children) {
        return compose(children, false, 0);
    }

    /// Starts successive children a fixed nonnegative interval apart.
    public static AnimationGroup stagger(long intervalNanos, Animation... children) {
        if (intervalNanos < 0) throw new IllegalArgumentException("Negative stagger interval");
        return compose(children, false, intervalNanos);
    }

    /// Validates exclusive ownership and rejects overflow of the group duration.
    private static AnimationGroup compose(Animation[] input, boolean sequence, long spacing) {
        if (input.length == 0) throw new IllegalArgumentException("Empty animation group");
        Animation[] children = input.clone();
        long[] offsets = new long[children.length];
        long duration = 0;
        var seen = new HashSet<Animation>();
        for (int i = 0; i < children.length; i++) {
            Animation child = Objects.requireNonNull(children[i]);
            if (!seen.add(child)) throw new IllegalArgumentException("Duplicate group child");
            child.requireStandalone();
            offsets[i] = sequence ? duration : Math.multiplyExact(spacing, i);
            duration = Math.max(duration, Math.addExact(offsets[i], child.durationNanos()));
        }
        return new AnimationGroup(duration, children, offsets);
    }

    /// Scrubs all tracks, traversing sequential cues in playback order.
    @Override
    void sample(double previous, double now, Animation owner, boolean notify) {
        for (int i = 0; i < children.length; i++) {
            int index = previous <= now ? i : children.length - 1 - i;
            children[index].drive(now - offsets[index], owner, notify);
        }
    }
}
