package org.glavo.oruto.scene3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable lighting rig combining up to {@value #MAX_PUNCTUAL_LIGHTS} active punctual lights
/// ({@link DirectionalLight3D}, {@link PointLight3D}, {@link SpotLight3D}), a {@link HemisphereLight3D} ambient fill,
/// optional {@link Environment3D} image-based lighting, {@link Fog3D}, and {@link ToneMapping3D}.
///
/// Preserves full source compatibility with the legacy 6-argument directional + hemisphere constructor and
/// {@link #STUDIO_DEFAULT}.
@NotNullByDefault
public final class LightRig3D {
    /// Maximum number of active punctual lights evaluated per shaded fragment.
    public static final int MAX_PUNCTUAL_LIGHTS = 4;

    /// Balanced studio three-quarter warm key light with cool sky and subtle warm ground bounce.
    public static final LightRig3D STUDIO_DEFAULT = new LightRig3D(
            new Vec3(0.55f, 0.72f, 0.42f).normalized(),
            Color.srgb(1.0f, 0.97f, 0.92f),
            1.15f,
            Color.srgb(0.62f, 0.72f, 0.90f),
            Color.srgb(0.28f, 0.25f, 0.23f),
            0.48f);

    /// Active punctual lights (0..{@value #MAX_PUNCTUAL_LIGHTS}), excluding hemisphere lights.
    private final @Unmodifiable List<Light3D> punctualLights;
    /// Sky-to-ground hemisphere ambient light fill.
    private final HemisphereLight3D hemisphere;
    /// Optional prefiltered image-based lighting environment.
    private final @Nullable Environment3D environment;
    /// Distance fog configuration.
    private final Fog3D fog;
    /// Tone-mapping operator applied prior to premultiplied sRGB output.
    private final ToneMapping3D toneMapping;
    /// Legacy primary key direction (derived from first directional light or {@link Vec3#UNIT_Y}).
    private final Vec3 keyDirection;
    /// Legacy primary key color (derived from first directional light or {@link Color#WHITE}).
    private final Color keyColor;
    /// Legacy primary key intensity (derived from first directional light or {@code 0}).
    private final float keyIntensity;

    /// Legacy 6-argument constructor creating one non-shadow-casting directional light and a hemisphere fill.
    public LightRig3D(Vec3 keyDirection, Color keyColor, float keyIntensity,
                      Color ambientSky, Color ambientGround, float ambientIntensity) {
        this(
                List.of(new DirectionalLight3D(
                        Light3D.normalizeOrDefault(keyDirection, Vec3.UNIT_Y),
                        Objects.requireNonNull(keyColor, "keyColor"),
                        Math.max(0f, keyIntensity),
                        false)),
                new HemisphereLight3D(
                        Objects.requireNonNull(ambientSky, "ambientSky"),
                        Objects.requireNonNull(ambientGround, "ambientGround"),
                        Math.max(0f, ambientIntensity)),
                null,
                Fog3D.NONE,
                ToneMapping3D.NONE);
    }

    /// Full immutable constructor.
    private LightRig3D(List<Light3D> punctualLights,
                       HemisphereLight3D hemisphere,
                       @Nullable Environment3D environment,
                       Fog3D fog,
                       ToneMapping3D toneMapping) {
        List<Light3D> copy = List.copyOf(punctualLights);
        if (copy.size() > MAX_PUNCTUAL_LIGHTS) {
            throw new IllegalArgumentException(
                    "At most " + MAX_PUNCTUAL_LIGHTS + " punctual lights supported, got " + copy.size());
        }
        @Nullable DirectionalLight3D primary = null;
        for (Light3D light : copy) {
            if (light instanceof HemisphereLight3D) {
                throw new IllegalArgumentException(
                        "HemisphereLight3D must be passed via hemisphere(), not punctualLights");
            }
            if (primary == null && light instanceof DirectionalLight3D dir) {
                primary = dir;
            }
        }
        this.punctualLights = copy;
        this.hemisphere = Objects.requireNonNull(hemisphere, "hemisphere");
        this.environment = environment;
        this.fog = Objects.requireNonNull(fog, "fog");
        this.toneMapping = Objects.requireNonNull(toneMapping, "toneMapping");
        if (primary != null) {
            this.keyDirection = primary.direction();
            this.keyColor = primary.color();
            this.keyIntensity = primary.intensity();
        } else {
            this.keyDirection = Vec3.UNIT_Y;
            this.keyColor = Color.WHITE;
            this.keyIntensity = 0f;
        }
    }

    /// Creates a new fluent {@link Builder} initialized to an empty rig with {@link HemisphereLight3D#NONE}.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns a copy builder pre-populated with this rig's lights, environment, fog, and tone mapping.
    public Builder toBuilder() {
        Builder b = new Builder();
        for (Light3D light : punctualLights) {
            b.addLight(light);
        }
        b.hemisphere(hemisphere)
                .environment(environment)
                .fog(fog)
                .toneMapping(toneMapping);
        return b;
    }

    /// Direction toward the primary directional key light (or {@link Vec3#UNIT_Y} when none is present).
    public Vec3 keyDirection() { return keyDirection; }

    /// Color of the primary directional key light (or {@link Color#WHITE} when none is present).
    public Color keyColor() { return keyColor; }

    /// Intensity of the primary directional key light (or {@code 0} when none is present).
    public float keyIntensity() { return keyIntensity; }

    /// Sky tint of the hemisphere ambient fill.
    public Color ambientSky() { return hemisphere.skyColor(); }

    /// Ground bounce tint of the hemisphere ambient fill.
    public Color ambientGround() { return hemisphere.groundColor(); }

    /// Intensity of the hemisphere ambient fill.
    public float ambientIntensity() { return hemisphere.intensity(); }

    /// Unmodifiable list of active punctual lights (size {@code 0..4}).
    public @Unmodifiable List<Light3D> punctualLights() { return punctualLights; }

    /// Sky-to-ground hemisphere ambient light.
    public HemisphereLight3D hemisphere() { return hemisphere; }

    /// Optional prefiltered image-based lighting environment.
    public @Nullable Environment3D environment() { return environment; }

    /// Distance fog configuration.
    public Fog3D fog() { return fog; }

    /// Tone-mapping operator applied prior to sRGB output.
    public ToneMapping3D toneMapping() { return toneMapping; }

    /// Returns a copy of this rig using {@code nextEnvironment}.
    public LightRig3D withEnvironment(@Nullable Environment3D nextEnvironment) {
        if (Objects.equals(environment, nextEnvironment)) return this;
        return new LightRig3D(punctualLights, hemisphere, nextEnvironment, fog, toneMapping);
    }

    /// Returns a copy of this rig using {@code nextFog}.
    public LightRig3D withFog(Fog3D nextFog) {
        Objects.requireNonNull(nextFog, "nextFog");
        if (fog.equals(nextFog)) return this;
        return new LightRig3D(punctualLights, hemisphere, environment, nextFog, toneMapping);
    }

    /// Returns a copy of this rig using {@code nextToneMapping}.
    public LightRig3D withToneMapping(ToneMapping3D nextToneMapping) {
        Objects.requireNonNull(nextToneMapping, "nextToneMapping");
        if (toneMapping == nextToneMapping) return this;
        return new LightRig3D(punctualLights, hemisphere, environment, fog, nextToneMapping);
    }

    /// Returns a copy of this rig whose {@link #punctualLights()} are populated from up to
    /// {@value #MAX_PUNCTUAL_LIGHTS} visible {@link LightNode3D} descendants inside {@code root}.
    ///
    /// Returns {@code this} unchanged when {@code root} contains no visible light nodes.
    public LightRig3D withSceneLights(@Nullable Group3D root) {
        if (root == null || !root.visible()) {
            return this;
        }
        List<Light3D> collected = new ArrayList<>(MAX_PUNCTUAL_LIGHTS);
        List<Object3D> nodeStack = new ArrayList<>();
        List<Mat4> worldStack = new ArrayList<>();
        nodeStack.add(root);
        worldStack.add(Mat4.IDENTITY);

        while (!nodeStack.isEmpty() && collected.size() < MAX_PUNCTUAL_LIGHTS) {
            int last = nodeStack.size() - 1;
            Object3D current = nodeStack.remove(last);
            Mat4 parentWorld = worldStack.remove(last);
            if (!current.visible()) continue;

            Mat4 world = parentWorld.multiply(current.localTransform().toMatrix());
            if (current instanceof LightNode3D lightNode) {
                collected.add(toLight3D(lightNode, world));
                if (collected.size() >= MAX_PUNCTUAL_LIGHTS) break;
            }
            List<Object3D> children = current.children();
            for (int i = children.size() - 1; i >= 0; i--) {
                Object3D child = children.get(i);
                if (!child.visible()) continue;
                nodeStack.add(child);
                worldStack.add(world);
            }
        }
        if (collected.isEmpty()) {
            return this;
        }
        return new LightRig3D(collected, hemisphere, environment, fog, toneMapping);
    }

    /// Converts a scene-graph {@link LightNode3D} and its world matrix into a {@link Light3D}.
    private static Light3D toLight3D(LightNode3D node, Mat4 world) {
        float range = node.range() > 0f ? node.range() : 1000f;
        return switch (node.kind()) {
            // glTF directional lights emit along local -Z, so the vector toward the light is world +Z.
            case DIRECTIONAL -> new DirectionalLight3D(
                    world.transformDirection(Vec3.UNIT_Z), node.color(), node.intensity(), node.castShadow());
            case POINT -> new PointLight3D(
                    world.transformPoint(Vec3.ZERO), node.color(), node.intensity(), range);
            case SPOT -> new SpotLight3D(
                    world.transformPoint(Vec3.ZERO),
                    world.transformDirection(new Vec3(0f, 0f, -1f)),
                    node.color(), node.intensity(), range,
                    node.innerConeRadians(), node.outerConeRadians());
        };
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof LightRig3D other)) return false;
        return punctualLights.equals(other.punctualLights)
                && hemisphere.equals(other.hemisphere)
                && Objects.equals(environment, other.environment)
                && fog.equals(other.fog)
                && toneMapping == other.toneMapping;
    }

    @Override
    public int hashCode() {
        return Objects.hash(punctualLights, hemisphere, environment, fog, toneMapping);
    }

    @Override
    public String toString() {
        return "LightRig3D[punctualLights=" + punctualLights.size()
                + ", hemisphere=" + hemisphere
                + ", environment=" + (environment != null ? environment.kind() : "none")
                + ", fog=" + fog.mode()
                + ", toneMapping=" + toneMapping + "]";
    }

    /// Fluent builder producing immutable {@link LightRig3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Accumulated punctual lights (max {@value #MAX_PUNCTUAL_LIGHTS}).
        private final List<Light3D> lights = new ArrayList<>(MAX_PUNCTUAL_LIGHTS);
        /// Hemisphere ambient fill.
        private HemisphereLight3D hemisphere = HemisphereLight3D.NONE;
        /// Optional prefiltered IBL environment.
        private @Nullable Environment3D environment;
        /// Distance fog settings.
        private Fog3D fog = Fog3D.NONE;
        /// Tone-mapping operator.
        private ToneMapping3D toneMapping = ToneMapping3D.NONE;

        /// Default constructor.
        private Builder() {}

        /// Appends a directional, point, or spot light (at most {@value #MAX_PUNCTUAL_LIGHTS}).
        /// Passing a {@link HemisphereLight3D} updates {@link #hemisphere(HemisphereLight3D)}.
        public Builder addLight(Light3D light) {
            Objects.requireNonNull(light, "light");
            if (light instanceof HemisphereLight3D hemi) {
                this.hemisphere = hemi;
                return this;
            }
            if (lights.size() >= MAX_PUNCTUAL_LIGHTS) {
                throw new IllegalStateException("Cannot add more than " + MAX_PUNCTUAL_LIGHTS + " punctual lights");
            }
            lights.add(light);
            return this;
        }

        /// Sets the hemisphere ambient fill.
        public Builder hemisphere(HemisphereLight3D value) {
            this.hemisphere = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Convenience overload setting hemisphere sky color, ground color, and intensity.
        public Builder hemisphere(Color skyColor, Color groundColor, float intensity) {
            this.hemisphere = new HemisphereLight3D(skyColor, groundColor, intensity);
            return this;
        }

        /// Attaches or clears an image-based lighting environment.
        public Builder environment(@Nullable Environment3D value) {
            this.environment = value;
            return this;
        }

        /// Sets distance fog parameters.
        public Builder fog(Fog3D value) {
            this.fog = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Sets the tone-mapping operator.
        public Builder toneMapping(ToneMapping3D value) {
            this.toneMapping = Objects.requireNonNull(value, "value");
            return this;
        }

        /// Builds the immutable {@link LightRig3D}.
        public LightRig3D build() {
            return new LightRig3D(lights, hemisphere, environment, fog, toneMapping);
        }
    }
}
