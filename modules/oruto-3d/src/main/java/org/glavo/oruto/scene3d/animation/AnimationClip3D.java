package org.glavo.oruto.scene3d.animation;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable collection of keyframe {@link AnimationChannel3D} tracks forming a named animation clip.
@NotNullByDefault
public record AnimationClip3D(String name, float durationSeconds,
                              @Unmodifiable List<AnimationChannel3D> channels) {
    /// Validates non-null name, finite non-negative duration, and snapshots {@code channels} immutably.
    public AnimationClip3D {
        Objects.requireNonNull(name, "name");
        if (!Float.isFinite(durationSeconds) || durationSeconds < 0f) {
            throw new IllegalArgumentException("durationSeconds must be finite and non-negative: " + durationSeconds);
        }
        channels = List.copyOf(channels);
    }

    /// Creates a clip whose duration equals the maximum {@link AnimationChannel3D#endTime()} across {@code channels}
    /// (or {@code 0f} when empty).
    public static AnimationClip3D of(String name, List<AnimationChannel3D> channels) {
        Objects.requireNonNull(name, "name");
        List<AnimationChannel3D> copy = List.copyOf(channels);
        float maxEnd = 0f;
        for (int i = 0; i < copy.size(); i++) {
            float end = copy.get(i).endTime();
            if (end > maxEnd) {
                maxEnd = end;
            }
        }
        return new AnimationClip3D(name, maxEnd, copy);
    }
}
