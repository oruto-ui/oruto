package org.glavo.oruto.core.scroll;

import java.util.Objects;
import org.glavo.oruto.core.animation.SpringSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Intercepts natural ballistic scroll resting positions and optionally redirects them with a custom spring.
@FunctionalInterface
@NotNullByDefault
public interface InertiaModifier {
    /// Returns a replacement outcome, or {@code null} to keep the unmodified ballistic resting offset.
    @Nullable InertiaOutcome modify(ScrollMetrics metrics, double startOffset,
                                    double naturalTargetOffset, double releaseVelocity);

    /// Redirects any natural resting target landing in `[minTarget, maxTarget]` to {@code snappedTarget}.
    static InertiaModifier restingRange(double minTarget, double maxTarget,
                                        double snappedTarget, @Nullable SpringSpec spring) {
        if (!Double.isFinite(minTarget) || !Double.isFinite(maxTarget) || minTarget > maxTarget
                || !Double.isFinite(snappedTarget)) {
            throw new IllegalArgumentException("Invalid resting range");
        }
        return (metrics, start, natural, velocity) ->
                natural >= minTarget && natural <= maxTarget
                        ? new InertiaOutcome(snappedTarget, spring) : null;
    }

    /// Chains modifiers so the first non-null outcome wins.
    static InertiaModifier chain(InertiaModifier... modifiers) {
        Objects.requireNonNull(modifiers, "modifiers");
        var copy = modifiers.clone();
        for (var mod : copy) Objects.requireNonNull(mod, "modifier");
        return (metrics, start, natural, velocity) -> {
            for (var mod : copy) {
                @Nullable InertiaOutcome out = mod.modify(metrics, start, natural, velocity);
                if (out != null) return out;
            }
            return null;
        };
    }
}
