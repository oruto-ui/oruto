package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable configuration for an anti-aliased infinite reference ground grid rendered at {@code y = planeY}.
@NotNullByDefault
public record InfiniteGrid3D(
        boolean visible,
        float planeY,
        float minorStep,
        float majorStep,
        float fadeRadius,
        Color minorColor,
        Color majorColor,
        Color axisXColor,
        Color axisZColor
) {
    /// Default studio ground grid at {@code y = 0} with {@code 1 m} minor and {@code 10 m} major spacing.
    public static final InfiniteGrid3D DEFAULT = builder().build();

    /// Validates positive finite grid dimensions and non-null colors.
    public InfiniteGrid3D {
        if (!Float.isFinite(planeY)) {
            throw new IllegalArgumentException("planeY must be finite: " + planeY);
        }
        if (!(minorStep > 0f) || !Float.isFinite(minorStep)) {
            throw new IllegalArgumentException("minorStep must be positive and finite: " + minorStep);
        }
        if (!(majorStep >= minorStep) || !Float.isFinite(majorStep)) {
            throw new IllegalArgumentException("majorStep must be finite and >= minorStep: " + majorStep);
        }
        if (!(fadeRadius > 0f) || !Float.isFinite(fadeRadius)) {
            throw new IllegalArgumentException("fadeRadius must be positive and finite: " + fadeRadius);
        }
        Objects.requireNonNull(minorColor, "minorColor");
        Objects.requireNonNull(majorColor, "majorColor");
        Objects.requireNonNull(axisXColor, "axisXColor");
        Objects.requireNonNull(axisZColor, "axisZColor");
    }

    /// Creates a fluent builder initialized from the default studio grid parameters.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns a copy with updated visibility.
    public InfiniteGrid3D withVisible(boolean value) {
        return new InfiniteGrid3D(value, planeY, minorStep, majorStep, fadeRadius,
                minorColor, majorColor, axisXColor, axisZColor);
    }

    /// Fluent builder producing immutable {@link InfiniteGrid3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Visibility flag.
        private boolean visible = true;
        /// World Y elevation of the grid plane.
        private float planeY;
        /// Minor line spacing in world units.
        private float minorStep = 1f;
        /// Major line spacing in world units.
        private float majorStep = 10f;
        /// Radial fade distance from origin in world units.
        private float fadeRadius = 48f;
        /// Minor grid line color.
        private Color minorColor = Color.argb8(0x3894A3B8);
        /// Major grid line color.
        private Color majorColor = Color.argb8(0x70CBD5E1);
        /// X axis highlight line color.
        private Color axisXColor = Color.argb8(0xCCEF4444);
        /// Z axis highlight line color.
        private Color axisZColor = Color.argb8(0xCC3B82F6);

        /// Creates a builder with default studio settings.
        private Builder() {}

        /// Sets whether the grid is visible.
        public Builder visible(boolean value) {
            this.visible = value;
            return this;
        }

        /// Sets the world Y elevation of the ground plane.
        public Builder planeY(float value) {
            this.planeY = value;
            return this;
        }

        /// Sets the minor grid spacing in world units.
        public Builder minorStep(float value) {
            this.minorStep = value;
            return this;
        }

        /// Sets the major grid spacing in world units.
        public Builder majorStep(float value) {
            this.majorStep = value;
            return this;
        }

        /// Sets the radial distance over which the grid fades to transparent.
        public Builder fadeRadius(float value) {
            this.fadeRadius = value;
            return this;
        }

        /// Sets the minor grid line color.
        public Builder minorColor(Color value) {
            this.minorColor = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Sets the major grid line color.
        public Builder majorColor(Color value) {
            this.majorColor = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Sets the X axis line color.
        public Builder axisXColor(Color value) {
            this.axisXColor = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Sets the Z axis line color.
        public Builder axisZColor(Color value) {
            this.axisZColor = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Builds the immutable {@link InfiniteGrid3D}.
        public InfiniteGrid3D build() {
            return new InfiniteGrid3D(visible, planeY, minorStep, majorStep, fadeRadius,
                    minorColor, majorColor, axisXColor, axisZColor);
        }
    }
}
