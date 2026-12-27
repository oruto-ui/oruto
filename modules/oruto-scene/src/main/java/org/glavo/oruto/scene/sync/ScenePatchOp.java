package org.glavo.oruto.scene.sync;

import org.glavo.oruto.scene.composition.CompositionTrackTable;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.LayerSpec;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// One independent edit in a scene patch. All child references resolve against the final
/// node map, so insertions, removals and reparenting can be applied in any order.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface ScenePatchOp {
    /// Replaces all animation descriptors independently of node edits.
    @NotNullByDefault
    record UpdateCompositionTracks(CompositionTrackTable before, CompositionTrackTable after) implements ScenePatchOp {}

    /// Frame metadata shared by all nodes.
    @NotNullByDefault
    record Header(Size viewportSize, float scaleFactor, Color backgroundColor) {}

    /// Replaces frame metadata. The commit version travels in the delta envelope.
    @NotNullByDefault
    record UpdateSceneHeader(Header before, Header after) implements ScenePatchOp {}

    /// Zero-based preorder occurrence disambiguates repeated IDs, including nested decorators.
    @NotNullByDefault
    record NodeKey(long nodeId, int occurrence) {}

    /// Selects a different root of the resulting tree.
    @NotNullByDefault
    record SetRoot(NodeKey before, NodeKey after) implements ScenePatchOp {}

    /// Adds (absent before), removes (absent after), or replaces a single shallow node.
    /// Retaining its previous attributes lets consecutive inverse edits cancel exactly.
    @NotNullByDefault
    record EditNode(NodeKey key, @Nullable NodeData before, @Nullable NodeData after) implements ScenePatchOp {}

    /// Local node properties with immediate child keys only.
    @NotNullByDefault
    sealed interface NodeData {}

    /// Ordered child references in paint order.
    @NotNullByDefault
    record Group(@Unmodifiable List<NodeKey> children) implements NodeData {
        /// Preserves the given order independently of subsequent caller edits.
        public Group {
            children = List.copyOf(children);
        }
    }

    /// Local affine mapping.
    @NotNullByDefault
    record Transform(Affine transform, long compositionSlot, NodeKey child) implements NodeData {
        /// Describes a static decorator.
        public Transform(Affine transform, NodeKey child) {
            this(transform, 0, child);
        }
    }

    /// Local clipping shape.
    @NotNullByDefault
    record Clip(ClipShape clip, long compositionSlot, NodeKey child) implements NodeData {
        /// Describes a static decorator.
        public Clip(ClipShape clip, NodeKey child) {
            this(clip, 0, child);
        }
    }

    /// Isolated compositing parameters.
    @NotNullByDefault
    record Layer(LayerSpec spec, long compositionSlot, NodeKey child) implements NodeData {
        /// Describes a static decorator.
        public Layer(LayerSpec spec, NodeKey child) {
            this(spec, 0, child);
        }
    }

    /// Viewport and double-precision content origin.
    @NotNullByDefault
    record Scroll(Rect viewport, double scrollX, double scrollY, NodeKey child) implements NodeData {}

    /// An immutable drawing fragment and its local placement.
    @NotNullByDefault
    record Picture(Point offset, DisplayList displayList) implements NodeData {}
}
