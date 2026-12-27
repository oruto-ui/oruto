package org.glavo.oruto.core.animation;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.internal.TransitionTiming;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.TransitionSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Visual state at the start of entry or the end of exit. Slides combine fixed offsets
/// in logical units with fractions of the measured width and height. Scale uses the center.
/// A null timing inherits the transaction or defaults to a smooth spring.
@SuppressWarnings("exports")
@NotNullByDefault
public record PresenceTransition(@Nullable Float opacityFrom, float slideX, float slideY,
                                 float slideFractionX, float slideFractionY, @Nullable Float scaleFrom,
                                 @Nullable Edge clipEdge, @Nullable TransitionSpec transition) {
    /// No visual change in either direction.
    public static final PresenceTransition NONE = new PresenceTransition(null, 0, 0, 0, 0, null, null, null);

    /// Requires finite offsets, unit opacity and a finite nonnegative scale.
    public PresenceTransition {
        if (opacityFrom != null && !(opacityFrom >= 0 && opacityFrom <= 1)) {
            throw new IllegalArgumentException("Invalid presence opacity");
        }
        if (!Float.isFinite(slideX) || !Float.isFinite(slideY)
                || !Float.isFinite(slideFractionX) || !Float.isFinite(slideFractionY)) {
            throw new IllegalArgumentException("Non-finite presence offset");
        }
        if (scaleFrom != null && (!Float.isFinite(scaleFrom) || scaleFrom < 0)) {
            throw new IllegalArgumentException("Invalid presence scale");
        }
    }

    /// Fades between transparent and the widget's normal opacity.
    public static PresenceTransition fade() {
        return new PresenceTransition(0f, 0, 0, 0, 0, null, null, null);
    }

    /// Slides toward the specified physical edge by a distance in logical units.
    public static PresenceTransition slide(Edge edge, float distance) {
        if (distance < 0) throw new IllegalArgumentException("Negative slide distance");
        return offset(edge, distance, 0);
    }

    /// Slides by one full widget width or height.
    public static PresenceTransition slideRelative(Edge edge) {
        return offset(edge, 0, 1);
    }

    /// Applies the sign and axis of the physical edge.
    private static PresenceTransition offset(Edge edge, float distance, float fraction) {
        return switch (edge) {
            case TOP -> new PresenceTransition(null, 0, -distance, 0, -fraction, null, null, null);
            case BOTTOM -> new PresenceTransition(null, 0, distance, 0, fraction, null, null, null);
            case LEFT -> new PresenceTransition(null, -distance, 0, -fraction, 0, null, null, null);
            case RIGHT -> new PresenceTransition(null, distance, 0, fraction, 0, null, null, null);
        };
    }

    /// Scales uniformly about the widget's center.
    public static PresenceTransition scale(float scale) {
        return new PresenceTransition(null, 0, 0, 0, 0, scale, null, null);
    }

    /// Reveals the widget from an edge on entry and collapses toward that edge on exit.
    public static PresenceTransition clipReveal(Edge edge) {
        return new PresenceTransition(null, 0, 0, 0, 0, null, Objects.requireNonNull(edge), null);
    }

    /// Adds slide offsets and takes the later non-null value for each other channel and timing.
    public PresenceTransition combinedWith(PresenceTransition other) {
        return new PresenceTransition(other.opacityFrom == null ? opacityFrom : other.opacityFrom,
                slideX + other.slideX, slideY + other.slideY, slideFractionX + other.slideFractionX,
                slideFractionY + other.slideFractionY, other.scaleFrom == null ? scaleFrom : other.scaleFrom,
                other.clipEdge == null ? clipEdge : other.clipEdge,
                other.transition == null ? transition : other.transition);
    }

    /// Overrides the transaction timing for all channels.
    public PresenceTransition withTransition(TransitionSpec spec) {
        return new PresenceTransition(opacityFrom, slideX, slideY, slideFractionX, slideFractionY,
                scaleFrom, clipEdge, Objects.requireNonNull(spec));
    }

    /// Uses the same spring for all channels.
    public PresenceTransition withSpring(SpringSpec spring) {
        return withTransition(new SpringTransition(spring));
    }

    /// Builds one-shot tracks in the supplied coordinate space using this descriptor's timing.
    public CompositionBinding binding(Rect bounds, long nowNanos, boolean entering) {
        return TransitionTiming.of(transition, nowNanos).presence(this, bounds, entering);
    }

    /// Longest channel duration without an ambient transaction, using unit bounds for relative effects.
    public long maxDurationNanos() {
        return maxDurationNanos(new Rect(0, 0, 1, 1));
    }

    /// Exact duration for these measured bounds without an ambient transaction.
    public long maxDurationNanos(Rect bounds) {
        return TransitionTiming.of(transition, 0).duration(this, bounds);
    }
}
