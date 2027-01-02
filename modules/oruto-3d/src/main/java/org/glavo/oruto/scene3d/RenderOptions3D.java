package org.glavo.oruto.scene3d;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable per-frame rendering options controlling viewport inspection shading mode,
/// optional infinite reference ground grid, and depth-cleared overlay nodes (such as {@code TransformGizmo3D}).
@NotNullByDefault
public record RenderOptions3D(
        Viewport3DShadingMode shadingMode,
        @Nullable InfiniteGrid3D infiniteGrid,
        @Unmodifiable List<Node3D> overlayNodes
) {
    /// Default rendering options: {@link Viewport3DShadingMode#SHADED}, no grid, and no overlay nodes.
    public static final RenderOptions3D DEFAULT = new RenderOptions3D(
            Viewport3DShadingMode.SHADED, null, List.of());

    /// Validates required non-null components and stores an unmodifiable defensive copy of {@code overlayNodes}.
    public RenderOptions3D {
        Objects.requireNonNull(shadingMode, "shadingMode");
        Objects.requireNonNull(overlayNodes, "overlayNodes");
        overlayNodes = List.copyOf(overlayNodes);
    }

    /// Returns a copy configured with {@code mode}.
    public RenderOptions3D withShadingMode(Viewport3DShadingMode mode) {
        return new RenderOptions3D(Objects.requireNonNull(mode, "mode"), infiniteGrid, overlayNodes);
    }

    /// Returns a copy configured with {@code grid} (or {@code null} to disable the ground grid).
    public RenderOptions3D withInfiniteGrid(@Nullable InfiniteGrid3D grid) {
        return new RenderOptions3D(shadingMode, grid, overlayNodes);
    }

    /// Returns a copy configured with depth-cleared {@code nodes} (such as transform gizmo handles).
    public RenderOptions3D withOverlayNodes(@Unmodifiable List<Node3D> nodes) {
        return new RenderOptions3D(shadingMode, infiniteGrid, Objects.requireNonNull(nodes, "nodes"));
    }

    /// Returns {@code true} when an {@link InfiniteGrid3D} is attached and marked visible.
    public boolean hasVisibleGrid() {
        return infiniteGrid != null && infiniteGrid.visible();
    }
}
