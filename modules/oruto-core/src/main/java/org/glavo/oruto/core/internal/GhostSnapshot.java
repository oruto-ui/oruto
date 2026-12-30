package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.*;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Freezes a departing branch at a single sample, sharing only immutable display lists and resources.
@NotNullByDefault
public final class GhostSnapshot {
    /// Negative identities are disjoint from live widgets and their positive role tags.
    private long next = Long.MIN_VALUE;

    /// Freezes {@code source} and all of its descendants at {@code pose}, eliminating live composition slots.
    public static SceneNode freezeSubtree(SceneNode source, EvaluatedPose pose) {
        return new GhostSnapshot().freeze(source, pose);
    }

    /// Allocates a unique identity even when several generations of the same widget overlap.
    long id() { return next++; }

    /// Retains only the source path. Ordinary exits remain inside the original ancestor clips.
    @Nullable SceneNode capture(SceneNode root, SceneNode source, EvaluatedPose pose,
                                @Nullable CompositionBinding exit) {
        if (root == source) {
            SceneNode frozen = freeze(source, pose);
            if (exit == null) return frozen;
            if (exit.clipTrack() != null) {
                frozen = new ClipNode(id(), new RectClip(frozen.localBounds()),
                        frozen, exit.clipTrack().slotId());
            }
            if (exit.transformTrack() != null) {
                frozen = new TransformNode(id(), Affine.IDENTITY, frozen, exit.transformTrack().slotId());
            }
            if (exit.opacityTrack() != null) {
                frozen = new LayerNode(id(), LayerSpec.opacity(1), frozen, exit.opacityTrack().slotId());
            }
            return frozen;
        }
        return switch (root) {
            case DisplayListNode ignored -> null;
            case GroupNode group -> {
                @Nullable SceneNode match = null;
                for (var item : group.children()) {
                    match = capture(item, source, pose, exit);
                    if (match != null) break;
                }
                yield match;
            }
            case TransformNode transform -> {
                @Nullable var child = capture(transform.child(), source, pose, exit);
                yield child == null ? null : new TransformNode(id(), transform.effectiveTransform(pose), child);
            }
            case LayerNode layer -> {
                @Nullable var child = capture(layer.child(), source, pose, exit);
                yield child == null ? null : layer(layer, child, pose);
            }
            case ClipNode clip -> {
                @Nullable var child = capture(clip.child(), source, pose, exit);
                yield child == null || exit == null ? child : new ClipNode(id(), clip.effectiveClip(pose), child);
            }
            case ScrollNode scroll -> {
                @Nullable var child = capture(scroll.child(), source, pose, exit);
                if (child == null) yield null;
                var v = scroll.viewport();
                yield exit == null ? new TransformNode(id(), Affine.translate(
                        (float) (v.x() - scroll.scrollX()), (float) (v.y() - scroll.scrollY())), child)
                        : new ScrollNode(id(), v, scroll.scrollX(), scroll.scrollY(), child);
            }
        };
    }

    /// Bakes every descendant slot so that a remounted source cannot modify its earlier snapshot.
    private SceneNode freeze(SceneNode node, EvaluatedPose pose) {
        return switch (node) {
            case DisplayListNode n -> new DisplayListNode(id(), n.offset(), n.displayList());
            case GroupNode n -> {
                var children = new ArrayList<SceneNode>(n.children().size());
                for (var child : n.children()) children.add(freeze(child, pose));
                yield new GroupNode(id(), children);
            }
            case TransformNode n -> new TransformNode(id(), n.effectiveTransform(pose), freeze(n.child(), pose));
            case ClipNode n -> new ClipNode(id(), n.effectiveClip(pose), freeze(n.child(), pose));
            case LayerNode n -> layer(n, freeze(n.child(), pose), pose);
            case ScrollNode n -> new ScrollNode(id(), n.viewport(), n.scrollX(), n.scrollY(), freeze(n.child(), pose));
        };
    }

    /// Preserves blend and backdrop behavior while freezing opacity.
    private LayerNode layer(LayerNode layer, SceneNode child, EvaluatedPose pose) {
        var spec = layer.spec();
        return new LayerNode(id(), new LayerSpec(layer.effectiveOpacity(pose), spec.blendMode(), spec.bounds(),
                spec.backdropBlurRadius()), child);
    }
}
