package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.base.geometry.Rect;
import java.util.List;
import java.util.AbstractList;
import java.util.RandomAccess;
import java.util.HashSet;
import java.util.Set;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.base.resource.FontResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered children in a shared coordinate system.
@NotNullByDefault
public record GroupNode(long nodeId, @Unmodifiable List<SceneNode> children) implements SceneNode {
    /// Snapshots children in paint order.
    public GroupNode {
        if (!(children instanceof Children)) children = new Children(List.copyOf(children));
    }

    /// Immutable child snapshot with the resource footprint of the retained branch.
    @NotNullByDefault
    static final class Children extends AbstractList<SceneNode> implements RandomAccess {
        /// Direct children in paint order.
        private final @Unmodifiable List<SceneNode> nodes;
        /// Images referenced at any depth.
        final @Unmodifiable Set<ImageResourceId> images;
        /// Fonts referenced at any depth.
        final @Unmodifiable Set<FontResourceId> fonts;
        /// Whether a descendant reads its backdrop.
        final boolean glass;
        /// Whether a descendant draws an external surface (3D viewport, video, etc.).
        final boolean externalSurfaces;
        /// Cumulative mesh triangle count across descendants.
        final int meshTriangles;
        /// Conservative cumulative backdrop-effect area in logical square units.
        final double backdropArea;
        /// Aggregated {@link org.glavo.oruto.scene.SceneColorFlags} across descendants.
        final int colorFlags;
        /// Maximum conservative peak luminance across descendants (`>= 1.0`).
        final float peakLuminance;

        /// Aggregates only the immediate child summaries.
        Children(@Unmodifiable List<SceneNode> nodes) {
            this.nodes = nodes;
            var imageIds = new HashSet<ImageResourceId>();
            var fontIds = new HashSet<FontResourceId>();
            var acc = new Scene.Summary();
            for (var node : nodes) Scene.collect(node, imageIds, fontIds, acc);
            images = Set.copyOf(imageIds);
            fonts = Set.copyOf(fontIds);
            glass = acc.glass;
            externalSurfaces = acc.externalSurfaces;
            meshTriangles = acc.meshTriangles;
            backdropArea = acc.backdropArea;
            colorFlags = acc.colorFlags;
            peakLuminance = acc.peakLuminance;
        }

        /// Returns a child by paint index.
        @Override public SceneNode get(int index) { return nodes.get(index); }

        /// Number of direct children.
        @Override public int size() { return nodes.size(); }
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        return localBounds(null);
    }

    /// Returns the conservative extent under sampled transforms.
    @Override
    public Rect localBounds(@Nullable EvaluatedPose pose) {
        Rect result = Rect.EMPTY;
        for (var child : children) {
            result = result.union(child.localBounds(pose));
        }
        return result;
    }
}
