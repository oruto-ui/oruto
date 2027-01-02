package org.glavo.oruto.scene3d.gltf;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.scene3d.CameraNode3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.LightNode3D;
import org.glavo.oruto.scene3d.Object3D;
import org.glavo.oruto.scene3d.animation.AnimationClip3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable result of loading a glTF 2.0 or GLB asset via {@link GLTF2Loader}.
@NotNullByDefault
public record GLTF2Asset(
        Group3D defaultScene,
        @Unmodifiable List<Group3D> scenes,
        @Unmodifiable List<AnimationClip3D> animations,
        @Unmodifiable List<CameraNode3D> cameras,
        @Unmodifiable List<LightNode3D> lights,
        @Unmodifiable Map<String, Object3D> nodesByName
) {
    /// Validates non-null components and snapshots every collection immutably.
    public GLTF2Asset {
        Objects.requireNonNull(defaultScene, "defaultScene");
        scenes = List.copyOf(Objects.requireNonNull(scenes, "scenes"));
        animations = List.copyOf(Objects.requireNonNull(animations, "animations"));
        cameras = List.copyOf(Objects.requireNonNull(cameras, "cameras"));
        lights = List.copyOf(Objects.requireNonNull(lights, "lights"));
        nodesByName = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(nodesByName, "nodesByName")));
    }
}
