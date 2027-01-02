package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Transform3D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable transform container grouping child {@link Object3D} nodes into hierarchical assemblies.
@NotNullByDefault
public record Group3D(String id, Transform3D localTransform, boolean visible, boolean pickable,
                      @Nullable Object userData, @Unmodifiable List<Object3D> children) implements Object3D {
    /// Validates non-null core fields and snapshots {@code children} immutably.
    public Group3D {
        Objects.requireNonNull(id);
        Objects.requireNonNull(localTransform);
        children = List.copyOf(children);
    }

    /// Creates a visible, pickable empty group at the identity transform.
    public static Group3D empty(String id) {
        return new Group3D(id, Transform3D.IDENTITY, true, true, null, List.of());
    }

    /// Creates a visible, pickable group at the identity transform.
    public static Group3D of(String id, List<Object3D> children) {
        return new Group3D(id, Transform3D.IDENTITY, true, true, null, children);
    }

    /// Creates a visible, pickable group with the given local transform.
    public static Group3D of(String id, Transform3D transform, List<Object3D> children) {
        return new Group3D(id, transform, true, true, null, children);
    }

    /// Creates a fluent builder for a {@link Group3D}.
    public static Builder builder(String id) {
        return new Builder(Objects.requireNonNull(id));
    }

    /// Returns a copy with an updated local transform.
    public Group3D withTransform(Transform3D next) {
        return new Group3D(id, next, visible, pickable, userData, children);
    }

    /// Returns a copy with updated visibility.
    public Group3D withVisible(boolean next) {
        return new Group3D(id, localTransform, next, pickable, userData, children);
    }

    /// Returns a copy with updated pickability.
    public Group3D withPickable(boolean next) {
        return new Group3D(id, localTransform, visible, next, userData, children);
    }

    /// Returns a copy with updated children.
    public Group3D withChildren(List<Object3D> next) {
        return new Group3D(id, localTransform, visible, pickable, userData, next);
    }

    /// Fluent builder producing immutable {@link Group3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Group identifier.
        private final String id;
        /// Local transform.
        private Transform3D transform = Transform3D.IDENTITY;
        /// Visibility flag.
        private boolean visible = true;
        /// Pickability flag.
        private boolean pickable = true;
        /// Optional payload.
        private @Nullable Object userData;
        /// Accumulated children.
        private final List<Object3D> children = new ArrayList<>();

        /// Starts a builder for {@code id}.
        private Builder(String id) {
            this.id = id;
        }

        /// Sets the local transform.
        public Builder transform(Transform3D value) {
            this.transform = Objects.requireNonNull(value);
            return this;
        }

        /// Sets visibility for this group and its subtree.
        public Builder visible(boolean value) {
            this.visible = value;
            return this;
        }

        /// Sets pickability for this group and its subtree.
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

        /// Builds the immutable {@link Group3D}.
        public Group3D build() {
            return new Group3D(id, transform, visible, pickable, userData, children);
        }
    }
}
