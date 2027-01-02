package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable scene-graph node rendering a single {@link Mesh3D} with a {@link Material3D} and optional children.
@NotNullByDefault
public record MeshNode3D(String id, Mesh3D mesh, Material3D material, Transform3D localTransform,
                         boolean visible, boolean pickable, @Nullable Object userData,
                         @Unmodifiable List<Object3D> children) implements Object3D {
    /// Validates non-null core fields and snapshots {@code children} immutably.
    public MeshNode3D {
        Objects.requireNonNull(id);
        Objects.requireNonNull(mesh);
        Objects.requireNonNull(material);
        Objects.requireNonNull(localTransform);
        children = List.copyOf(children);
    }

    /// Creates a visible, pickable leaf mesh node at the identity transform.
    public static MeshNode3D of(String id, Mesh3D mesh, Material3D material) {
        return new MeshNode3D(id, mesh, material, Transform3D.IDENTITY, true, true, null, List.of());
    }

    /// Creates a visible, pickable leaf mesh node with the given local transform.
    public static MeshNode3D of(String id, Mesh3D mesh, Material3D material, Transform3D transform) {
        return new MeshNode3D(id, mesh, material, transform, true, true, null, List.of());
    }

    /// Creates a fluent builder for a {@link MeshNode3D}.
    public static Builder builder(String id, Mesh3D mesh, Material3D material) {
        return new Builder(Objects.requireNonNull(id), Objects.requireNonNull(mesh), Objects.requireNonNull(material));
    }

    /// Returns a copy with an updated local transform.
    public MeshNode3D withTransform(Transform3D next) {
        return new MeshNode3D(id, mesh, material, next, visible, pickable, userData, children);
    }

    /// Returns a copy with an updated material.
    public MeshNode3D withMaterial(Material3D next) {
        return new MeshNode3D(id, mesh, next, localTransform, visible, pickable, userData, children);
    }

    /// Returns a copy with updated visibility.
    public MeshNode3D withVisible(boolean next) {
        return new MeshNode3D(id, mesh, material, localTransform, next, pickable, userData, children);
    }

    /// Returns a copy with updated pickability.
    public MeshNode3D withPickable(boolean next) {
        return new MeshNode3D(id, mesh, material, localTransform, visible, next, userData, children);
    }

    /// Fluent builder producing immutable {@link MeshNode3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Node identifier.
        private final String id;
        /// Rendered mesh geometry.
        private final Mesh3D mesh;
        /// Surface material.
        private final Material3D material;
        /// Local transform.
        private Transform3D transform = Transform3D.IDENTITY;
        /// Visibility flag.
        private boolean visible = true;
        /// Pickability flag.
        private boolean pickable = true;
        /// Optional payload.
        private @Nullable Object userData;
        /// Accumulated child nodes.
        private final List<Object3D> children = new ArrayList<>();

        /// Starts a builder for {@code id}, {@code mesh}, and {@code material}.
        private Builder(String id, Mesh3D mesh, Material3D material) {
            this.id = id;
            this.mesh = mesh;
            this.material = material;
        }

        /// Sets the local transform.
        public Builder transform(Transform3D value) {
            this.transform = Objects.requireNonNull(value);
            return this;
        }

        /// Sets visibility for this node and its subtree.
        public Builder visible(boolean value) {
            this.visible = value;
            return this;
        }

        /// Sets pickability for this node and its subtree.
        public Builder pickable(boolean value) {
            this.pickable = value;
            return this;
        }

        /// Sets optional application payload.
        public Builder userData(@Nullable Object value) {
            this.userData = value;
            return this;
        }

        /// Appends a single child node.
        public Builder child(Object3D node) {
            this.children.add(Objects.requireNonNull(node));
            return this;
        }

        /// Appends multiple child nodes in order.
        public Builder children(List<? extends Object3D> nodes) {
            for (Object3D node : Objects.requireNonNull(nodes)) {
                this.children.add(Objects.requireNonNull(node));
            }
            return this;
        }

        /// Builds the immutable {@link MeshNode3D}.
        public MeshNode3D build() {
            return new MeshNode3D(id, mesh, material, transform, visible, pickable, userData, children);
        }
    }
}
