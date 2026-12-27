package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Constrains a child to a local shape, optionally overridden by a composition slot.
@SuppressWarnings("exports")
@NotNullByDefault
public record ClipNode(long nodeId, ClipShape clip, SceneNode child, long compositionSlot) implements SceneNode {
    /// Constructs a static decorator.
    public ClipNode(long nodeId, ClipShape clip, SceneNode child) {
        this(nodeId, clip, child, 0);
    }

    /// Requires complete node data.
    public ClipNode {
        Objects.requireNonNull(clip);
        Objects.requireNonNull(child);
        if (compositionSlot < 0) throw new IllegalArgumentException("Negative slot");
    }

    /// Encloses the sampled clip, falling back to the static shape's bounds.
    public Rect effectiveClipBounds(@Nullable EvaluatedPose pose) {
        int i = compositionSlot == 0 || pose == null ? -1 : pose.indexOf(compositionSlot);
        return i >= 0 && pose.isClip(i)
                ? new Rect(pose.clipX(i), pose.clipY(i), pose.clipWidth(i), pose.clipHeight(i))
                : clip.bounds();
    }

    /// Returns the sampled clip or the static shape if no clip override is present.
    public ClipShape effectiveClip(@Nullable EvaluatedPose pose) {
        int i = compositionSlot == 0 || pose == null ? -1 : pose.indexOf(compositionSlot);
        return i >= 0 && pose.isClip(i) ? sampledClip(pose, i) : clip;
    }

    /// Builds the shape at a dense clip index in a sampled pose.
    public static ClipShape sampledClip(EvaluatedPose pose, int i) {
        if (!pose.isClip(i)) throw new IllegalArgumentException("Expected a clip slot");
        float x = pose.clipX(i), y = pose.clipY(i), w = pose.clipWidth(i), h = pose.clipHeight(i);
        float radius = pose.clipRadius(i);
        return radius <= 0 ? new RectClip(new Rect(x, y, w, h))
                : new RoundedRectClip(RoundedRect.of(x, y, w, h, radius));
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        return localBounds(null);
    }

    /// Returns the conservative extent under sampled transforms and clips.
    @Override
    public Rect localBounds(@Nullable EvaluatedPose pose) {
        return child.localBounds(pose).intersect(effectiveClipBounds(pose));
    }
}
