package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Transform3D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable scene-attached light node inheriting parent transforms from the scene graph.
///
/// Follows the glTF {@code KHR_lights_punctual} convention where directional and spot lights emit along local {@code -Z}.
@NotNullByDefault
public record LightNode3D(String id, LightKind kind, Color color, float intensity, float range,
                          float innerConeRadians, float outerConeRadians, boolean castShadow,
                          Transform3D localTransform, boolean visible, boolean pickable,
                          @Nullable Object userData, @Unmodifiable List<Object3D> children) implements Object3D {
    /// Punctual or directional light classification.
    @NotNullByDefault
    public enum LightKind {
        /// Infinitely distant light with parallel rays along local {@code -Z}.
        DIRECTIONAL,
        /// Omnidirectional point light radiating from the node origin.
        POINT,
        /// Cone-restricted spot light radiating along local {@code -Z}.
        SPOT
    }

    /// Validates light parameters and snapshots {@code children} immutably.
    public LightNode3D {
        Objects.requireNonNull(id);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(color);
        Objects.requireNonNull(localTransform);
        intensity = Math.max(0f, intensity);
        range = Math.max(0f, range);
        innerConeRadians = Math.clamp(innerConeRadians, 0f, (float) (Math.PI * 0.5));
        outerConeRadians = Math.clamp(Math.max(innerConeRadians, outerConeRadians), 0f, (float) (Math.PI * 0.5));
        children = List.copyOf(children);
    }

    /// Creates a directional light node.
    public static LightNode3D directional(String id, Color color, float intensity, Transform3D transform) {
        return new LightNode3D(id, LightKind.DIRECTIONAL, color, intensity, 0f,
                0f, 0f, false, transform, true, false, null, List.of());
    }

    /// Creates a point light node.
    public static LightNode3D point(String id, Color color, float intensity, float range, Transform3D transform) {
        return new LightNode3D(id, LightKind.POINT, color, intensity, range,
                0f, 0f, false, transform, true, false, null, List.of());
    }

    /// Creates a spot light node.
    public static LightNode3D spot(String id, Color color, float intensity, float range,
                                   float innerConeRadians, float outerConeRadians, Transform3D transform) {
        return new LightNode3D(id, LightKind.SPOT, color, intensity, range,
                innerConeRadians, outerConeRadians, false, transform, true, false, null, List.of());
    }

    /// Creates a fluent builder for a {@link LightNode3D}.
    public static Builder builder(String id, LightKind kind) {
        return new Builder(Objects.requireNonNull(id), Objects.requireNonNull(kind));
    }

    /// Fluent builder producing immutable {@link LightNode3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Logical node identifier.
        private final String id;
        /// Light classification.
        private final LightKind kind;
        /// Light color.
        private Color color = Color.WHITE;
        /// Non-negative intensity.
        private float intensity = 1f;
        /// Attenuation range ({@code 0} means infinite).
        private float range;
        /// Spot light inner cone angle in radians.
        private float innerConeRadians;
        /// Spot light outer cone angle in radians.
        private float outerConeRadians = (float) (Math.PI * 0.25);
        /// Whether shadow casting is requested.
        private boolean castShadow;
        /// Local TRS transform.
        private Transform3D transform = Transform3D.IDENTITY;
        /// Visibility flag.
        private boolean visible = true;
        /// Pickability flag.
        private boolean pickable;
        /// Optional application payload.
        private @Nullable Object userData;
        /// Accumulated child nodes.
        private final List<Object3D> children = new ArrayList<>();

        /// Starts a builder for {@code id} and {@code kind}.
        private Builder(String id, LightKind kind) {
            this.id = id;
            this.kind = kind;
        }

        /// Sets the light color.
        public Builder color(Color value) { this.color = Objects.requireNonNull(value); return this; }

        /// Sets the non-negative light intensity.
        public Builder intensity(float value) { this.intensity = value; return this; }

        /// Sets attenuation range ({@code 0} means infinite).
        public Builder range(float value) { this.range = value; return this; }

        /// Sets the spot light inner cone angle in radians.
        public Builder innerConeRadians(float value) { this.innerConeRadians = value; return this; }

        /// Sets the spot light outer cone angle in radians.
        public Builder outerConeRadians(float value) { this.outerConeRadians = value; return this; }

        /// Sets whether this light requests shadow map casting.
        public Builder castShadow(boolean value) { this.castShadow = value; return this; }

        /// Sets the local transform.
        public Builder transform(Transform3D value) { this.transform = Objects.requireNonNull(value); return this; }

        /// Sets visibility.
        public Builder visible(boolean value) { this.visible = value; return this; }

        /// Sets pickability.
        public Builder pickable(boolean value) { this.pickable = value; return this; }

        /// Sets optional application payload.
        public Builder userData(@Nullable Object value) { this.userData = value; return this; }

        /// Appends a single child node.
        public Builder child(Object3D node) { this.children.add(Objects.requireNonNull(node)); return this; }

        /// Appends multiple child nodes.
        public Builder children(List<? extends Object3D> nodes) {
            for (Object3D node : Objects.requireNonNull(nodes)) {
                this.children.add(Objects.requireNonNull(node));
            }
            return this;
        }

        /// Builds the immutable {@link LightNode3D}.
        public LightNode3D build() {
            return new LightNode3D(id, kind, color, intensity, range, innerConeRadians, outerConeRadians,
                    castShadow, transform, visible, pickable, userData, children);
        }
    }
}
