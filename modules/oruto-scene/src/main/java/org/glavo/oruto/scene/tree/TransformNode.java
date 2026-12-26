package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Maps child coordinates into the parent with a local affine transform.
@SuppressWarnings("exports")
@NotNullByDefault
public record TransformNode(long nodeId, Affine transform, SceneNode child, long compositionSlot) implements SceneNode {
    /// Constructs a static decorator.
    public TransformNode(long nodeId, Affine transform, SceneNode child) {
        this(nodeId, transform, child, 0);
    }

    /// Returns the override for bounds computations, or the static matrix.
    public Affine effectiveTransform(@Nullable EvaluatedPose pose) {
        int i = compositionSlot == 0 || pose == null ? -1 : pose.indexOf(compositionSlot);
        return i >= 0 && pose.isTransform(i)
                ? new Affine(pose.m00(i), pose.m01(i), pose.m02(i), pose.m10(i), pose.m11(i), pose.m12(i))
                : transform;
    }

    /// Requires complete node data.
    public TransformNode {
        Objects.requireNonNull(transform);
        if (compositionSlot < 0) throw new IllegalArgumentException("Negative slot");
        Objects.requireNonNull(child);
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        return localBounds(null);
    }

    /// Returns the conservative extent under sampled transforms.
    @Override
    public Rect localBounds(@Nullable EvaluatedPose pose) {
        var box = child.localBounds(pose);
        if (box.isEmpty()) return Rect.EMPTY;
        int i = compositionSlot == 0 || pose == null ? -1 : pose.indexOf(compositionSlot);
        if (i < 0 || !pose.isTransform(i)) return transform.transformBounds(box);
        // Project axis intervals directly for implicit GPU layer bounds.
        float ax = pose.m00(i) * box.x(), bx = pose.m00(i) * box.maxX();
        float ay = pose.m01(i) * box.y(), by = pose.m01(i) * box.maxY();
        float cx = pose.m10(i) * box.x(), dx = pose.m10(i) * box.maxX();
        float cy = pose.m11(i) * box.y(), dy = pose.m11(i) * box.maxY();
        return Rect.ofLTRB(Math.min(ax, bx) + Math.min(ay, by) + pose.m02(i),
                Math.min(cx, dx) + Math.min(cy, dy) + pose.m12(i),
                Math.max(ax, bx) + Math.max(ay, by) + pose.m02(i),
                Math.max(cx, dx) + Math.max(cy, dy) + pose.m12(i));
    }
}
