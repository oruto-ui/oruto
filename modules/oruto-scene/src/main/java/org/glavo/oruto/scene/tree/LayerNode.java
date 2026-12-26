package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.LayerSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Composites a child as one isolated layer.
@SuppressWarnings("exports")
@NotNullByDefault
public record LayerNode(long nodeId, LayerSpec spec, SceneNode child, long compositionSlot) implements SceneNode {
    /// Constructs a static decorator.
    public LayerNode(long nodeId, LayerSpec spec, SceneNode child) {
        this(nodeId, spec, child, 0);
    }

    /// Returns the sampled alpha or the static layer opacity.
    public float effectiveOpacity(@Nullable EvaluatedPose pose) {
        int i = compositionSlot == 0 || pose == null ? -1 : pose.indexOf(compositionSlot);
        return i >= 0 && pose.isOpacity(i) ? pose.opacity(i) : spec.opacity();
    }

    /// Requires complete node data.
    public LayerNode {
        Objects.requireNonNull(spec);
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
        @Nullable Rect limit = spec.bounds();
        return limit == null ? box : box.intersect(limit);
    }
}
