package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable scene-graph node rendering many transformed (and optionally tinted) copies of one shared {@link Mesh3D}.
@NotNullByDefault
public final class InstancedMeshNode3D implements Object3D {
    /// Logical node identifier.
    private final String id;
    /// Shared mesh geometry.
    private final Mesh3D mesh;
    /// Shared surface material.
    private final Material3D material;
    /// Immutable per-instance matrices and optional linear RGBA tints.
    private final InstanceBuffer3D instances;
    /// Precomputed aggregate local-space bounding box enclosing all instances.
    private final AABB localBounds;
    /// Local-space TRS transform applied on top of all instance matrices.
    private final Transform3D localTransform;
    /// Visibility flag.
    private final boolean visible;
    /// Pickability flag.
    private final boolean pickable;
    /// Optional application-defined payload.
    private final @Nullable Object userData;
    /// Immutable child nodes.
    private final @Unmodifiable List<Object3D> children;

    /// Constructs an immutable instanced mesh node and precomputes its aggregate local bounds.
    public InstancedMeshNode3D(String id, Mesh3D mesh, Material3D material, InstanceBuffer3D instances,
                               Transform3D localTransform, boolean visible, boolean pickable,
                               @Nullable Object userData, List<Object3D> children) {
        this.id = Objects.requireNonNull(id);
        this.mesh = Objects.requireNonNull(mesh);
        this.material = Objects.requireNonNull(material);
        this.instances = Objects.requireNonNull(instances);
        this.localTransform = Objects.requireNonNull(localTransform);
        this.visible = visible;
        this.pickable = pickable;
        this.userData = userData;
        this.children = List.copyOf(children);
        this.localBounds = instances.aggregateBoundsFor(mesh.bounds());
    }

    /// Creates a visible, pickable instanced mesh node at the identity transform.
    public static InstancedMeshNode3D of(String id, Mesh3D mesh, Material3D material, InstanceBuffer3D instances) {
        return new InstancedMeshNode3D(id, mesh, material, instances, Transform3D.IDENTITY, true, true, null, List.of());
    }

    /// Creates a visible, pickable instanced mesh node with the given local transform.
    public static InstancedMeshNode3D of(String id, Mesh3D mesh, Material3D material,
                                         InstanceBuffer3D instances, Transform3D transform) {
        return new InstancedMeshNode3D(id, mesh, material, instances, transform, true, true, null, List.of());
    }

    /// Creates a fluent builder for an {@link InstancedMeshNode3D}.
    public static Builder builder(String id, Mesh3D mesh, Material3D material, InstanceBuffer3D instances) {
        return new Builder(Objects.requireNonNull(id), Objects.requireNonNull(mesh),
                Objects.requireNonNull(material), Objects.requireNonNull(instances));
    }

    @Override public String id() { return id; }

    /// Shared mesh geometry.
    public Mesh3D mesh() { return mesh; }

    /// Shared material.
    public Material3D material() { return material; }

    /// Per-instance matrices and optional tint colors.
    public InstanceBuffer3D instances() { return instances; }

    /// Precomputed aggregate local-space bounding box enclosing every instance of {@link #mesh()}.
    public AABB localBounds() { return localBounds; }

    @Override public Transform3D localTransform() { return localTransform; }
    @Override public boolean visible() { return visible; }
    @Override public boolean pickable() { return pickable; }
    @Override public @Nullable Object userData() { return userData; }
    @Override public @Unmodifiable List<Object3D> children() { return children; }

    /// Returns a copy with an updated local transform.
    public InstancedMeshNode3D withTransform(Transform3D next) {
        return new InstancedMeshNode3D(id, mesh, material, instances, next, visible, pickable, userData, children);
    }

    /// Returns a copy with an updated material.
    public InstancedMeshNode3D withMaterial(Material3D next) {
        return new InstancedMeshNode3D(id, mesh, next, instances, localTransform, visible, pickable, userData, children);
    }

    /// Returns a copy with updated visibility.
    public InstancedMeshNode3D withVisible(boolean next) {
        return new InstancedMeshNode3D(id, mesh, material, instances, localTransform, next, pickable, userData, children);
    }

    /// Returns a copy with updated pickability.
    public InstancedMeshNode3D withPickable(boolean next) {
        return new InstancedMeshNode3D(id, mesh, material, instances, localTransform, visible, next, userData, children);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (!(o instanceof InstancedMeshNode3D other)) return false;
        return visible == other.visible
                && pickable == other.pickable
                && id.equals(other.id)
                && mesh.equals(other.mesh)
                && material.equals(other.material)
                && instances.equals(other.instances)
                && localTransform.equals(other.localTransform)
                && Objects.equals(userData, other.userData)
                && children.equals(other.children);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, mesh, material, instances, localTransform, visible, pickable, userData, children);
    }

    @Override
    public String toString() {
        return "InstancedMeshNode3D[id=" + id + ", instanceCount=" + instances.instanceCount() + "]";
    }

    /// Fluent builder producing immutable {@link InstancedMeshNode3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Logical node identifier.
        private final String id;
        /// Shared mesh geometry.
        private final Mesh3D mesh;
        /// Shared surface material.
        private final Material3D material;
        /// Immutable per-instance matrices and optional tint colors.
        private final InstanceBuffer3D instances;
        /// Local TRS transform.
        private Transform3D transform = Transform3D.IDENTITY;
        /// Visibility flag.
        private boolean visible = true;
        /// Pickability flag.
        private boolean pickable = true;
        /// Optional application payload.
        private @Nullable Object userData;
        /// Accumulated child nodes.
        private final List<Object3D> children = new ArrayList<>();

        /// Starts a builder for {@code id}, {@code mesh}, {@code material}, and {@code instances}.
        private Builder(String id, Mesh3D mesh, Material3D material, InstanceBuffer3D instances) {
            this.id = id;
            this.mesh = mesh;
            this.material = material;
            this.instances = instances;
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

        /// Builds the immutable {@link InstancedMeshNode3D}.
        public InstancedMeshNode3D build() {
            return new InstancedMeshNode3D(id, mesh, material, instances, transform, visible, pickable, userData, children);
        }
    }
}
