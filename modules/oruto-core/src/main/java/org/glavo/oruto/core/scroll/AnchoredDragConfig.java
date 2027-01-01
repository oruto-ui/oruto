package org.glavo.oruto.core.scroll;

import java.util.Objects;
import org.glavo.oruto.base.reactive.FloatUnaryOperator;
import org.glavo.oruto.core.animation.SpringSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Physics and threshold parameters governing {@link AnchoredDragState} settling and boundary resistance.
@NotNullByDefault
public record AnchoredDragConfig(
        FloatUnaryOperator positionalThreshold,
        float velocityThreshold,
        SpringSpec springSpec,
        float rubberBandFactor
) {
    /// Standard default configuration: 50% distance threshold, 450 dp/s velocity threshold,
    /// damped sheet spring, and 0.25 rubber-band damping beyond allowed bounds.
    public static final AnchoredDragConfig DEFAULT = new AnchoredDragConfig(
            distance -> distance * 0.5f,
            450f,
            new SpringSpec(360f, 34f, 1f, 0.5f),
            0.25f);

    /// Validates all parameters are non-null, finite, and within sensible ranges.
    public AnchoredDragConfig {
        Objects.requireNonNull(positionalThreshold, "positionalThreshold");
        Objects.requireNonNull(springSpec, "springSpec");
        if (!Float.isFinite(velocityThreshold) || velocityThreshold < 0f) {
            throw new IllegalArgumentException("velocityThreshold must be finite and >= 0: " + velocityThreshold);
        }
        if (!Float.isFinite(rubberBandFactor) || rubberBandFactor < 0f || rubberBandFactor > 1f) {
            throw new IllegalArgumentException("rubberBandFactor must be in [0, 1]: " + rubberBandFactor);
        }
    }

    /// Returns a copy using {@code spec} for settling transitions.
    public AnchoredDragConfig withSpring(SpringSpec spec) {
        return new AnchoredDragConfig(positionalThreshold, velocityThreshold, spec, rubberBandFactor);
    }

    /// Returns a copy using {@code threshold} as the velocity threshold in dp/s.
    public AnchoredDragConfig withVelocityThreshold(float threshold) {
        return new AnchoredDragConfig(positionalThreshold, threshold, springSpec, rubberBandFactor);
    }

    /// Returns a copy using {@code factor} for boundary rubber-band resistance.
    public AnchoredDragConfig withRubberBandFactor(float factor) {
        return new AnchoredDragConfig(positionalThreshold, velocityThreshold, springSpec, factor);
    }
}
