package org.glavo.oruto.scene.sync;

import org.glavo.oruto.scene.sync.ScenePatchOp.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.SyncDeliveryMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Computes and combines in-memory patches without encoding drawing commands.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SceneDeltaEngine {
    /// Static operations only.
    private SceneDeltaEngine() {}

    /// Carries a complete target without requiring the receiver to hold its base.
    public static SceneDelta snapshot(long viewGeneration, long baseVersion, Scene target,
                                      List<ReliableRecord> records) {
        return new SceneDelta(viewGeneration, baseVersion, target.commitVersion(),
                SyncDeliveryMode.FULL_SNAPSHOT, target, List.of(), records);
    }

    /// Compares shallow properties, preserving order and distinguishing repeated node IDs.
    public static SceneDelta diff(long viewGeneration, Scene base, Scene target,
                                  List<ReliableRecord> reliableRecords) {
        var edits = new ArrayList<ScenePatchOp>();
        Header before = header(base);
        Header after = header(target);
        if (!before.equals(after)) edits.add(new UpdateSceneHeader(before, after));
        if (!base.compositionTracks().equals(target.compositionTracks())) {
            edits.add(new UpdateCompositionTracks(base.compositionTracks(), target.compositionTracks()));
        }
        if (base.root() != target.root()) {
            var oldTree = new Tree(base);
            var newTree = new Tree(target);
            if (!oldTree.root.equals(newTree.root)) edits.add(new SetRoot(oldTree.root, newTree.root));
            newTree.nodes.forEach((key, data) -> {
                @Nullable NodeData previous = oldTree.nodes.remove(key);
                if (!data.equals(previous)) edits.add(new EditNode(key, previous, data));
            });
            oldTree.nodes.forEach((key, data) -> edits.add(new EditNode(key, data, null)));
        }
        return new SceneDelta(viewGeneration, base.commitVersion(), target.commitVersion(),
                SyncDeliveryMode.INCREMENTAL_DELTA, null, edits, reliableRecords);
    }

    /// Folds consecutive updates for one view, keeping control records in publication order.
    /// A snapshot in either input makes the result independent of the receiver's scene.
    public static SceneDelta coalesce(SceneDelta earlier, SceneDelta later) {
        if (earlier.viewGeneration() != later.viewGeneration() || earlier.targetVersion() != later.baseVersion()) {
            throw new IllegalArgumentException("Scene deltas are not consecutive updates for the same view");
        }
        var records = new ArrayList<>(earlier.reliableRecords());
        records.addAll(later.reliableRecords());
        if (later.fullSnapshot() != null) {
            return snapshot(earlier.viewGeneration(), earlier.baseVersion(), later.fullSnapshot(), records);
        }
        if (earlier.fullSnapshot() != null) {
            return snapshot(earlier.viewGeneration(), earlier.baseVersion(), apply(earlier.fullSnapshot(), later), records);
        }
        @Nullable UpdateSceneHeader header = null;
        @Nullable UpdateCompositionTracks tracks = null;
        @Nullable SetRoot root = null;
        var changes = new LinkedHashMap<NodeKey, EditNode>();
        for (var delta : List.of(earlier, later)) {
            for (var operation : delta.operations()) {
                switch (operation) {
                    case UpdateSceneHeader h ->
                            header = header == null ? h : new UpdateSceneHeader(header.before(), h.after());
                    case UpdateCompositionTracks t ->
                            tracks = tracks == null ? t : new UpdateCompositionTracks(tracks.before(), t.after());
                    case SetRoot r -> root = root == null ? r : new SetRoot(root.before(), r.after());
                    case EditNode edit -> changes.merge(edit.key(), edit, (first, last) ->
                            new EditNode(first.key(), first.before(), last.after()));
                }
            }
        }
        var edits = new ArrayList<ScenePatchOp>();
        if (tracks != null && !tracks.before().equals(tracks.after())) edits.add(tracks);
        if (header != null && !header.before().equals(header.after())) edits.add(header);
        if (root != null && !root.before().equals(root.after())) edits.add(root);
        for (var change : changes.values()) {
            if (!Objects.equals(change.before(), change.after())) edits.add(change);
        }
        return new SceneDelta(earlier.viewGeneration(), earlier.baseVersion(), later.targetVersion(),
                SyncDeliveryMode.COALESCED_DELTA, null, edits, records);
    }

    /// Rebuilds the target from a matching base version, or accepts a full snapshot unconditionally.
    public static Scene apply(Scene base, SceneDelta delta) {
        if (delta.deliveryMode() == SyncDeliveryMode.FULL_SNAPSHOT) {
            return Objects.requireNonNull(delta.fullSnapshot());
        }
        if (base.commitVersion() != delta.baseVersion()) {
            throw new IllegalArgumentException("Unexpected scene base version");
        }
        var tracks = base.compositionTracks();
        Header settings = header(base);
        @Nullable Tree tree = null;
        for (var operation : delta.operations()) {
            if (operation instanceof UpdateCompositionTracks t) {
                tracks = t.after();
                continue;
            }
            if (operation instanceof UpdateSceneHeader h) {
                settings = h.after();
                continue;
            }
            if (tree == null) tree = new Tree(base);
            if (operation instanceof SetRoot root) {
                tree.root = root.after();
            } else if (operation instanceof EditNode edit) {
                if (edit.after() == null) tree.nodes.remove(edit.key());
                else tree.nodes.put(edit.key(), edit.after());
            }
        }
        SceneNode root = tree == null ? base.root() : tree.build(tree.root);
        return Scene.of(delta.targetVersion(), settings.viewportSize(), settings.scaleFactor(),
                settings.backgroundColor(), root, tracks);
    }

    /// Extracts the frame properties independent of content and version.
    private static Header header(Scene scene) {
        return new Header(scene.viewportSize(), scene.scaleFactor(), scene.backgroundColor());
    }

    /// Assigns zero-based occurrences in traversal order for every signed node ID.
    @NotNullByDefault
    private static final class OccurrenceCounter {
        /// Node IDs in occupied slots.
        private long[] keys = new long[16];
        /// Positive occurrence totals, with zero denoting an empty slot.
        private int[] counts = new int[16];
        /// Wraps linear probes.
        private int mask = 15;
        /// Number of distinct node IDs.
        private int size;
        /// Occupancy at which to grow the table.
        private int threshold = 10;

        /// Finds a matching ID or its first available slot.
        private int slot(long id) {
            long h = id * 0x9E3779B97F4A7C15L;
            h ^= h >>> 32;
            int index = (int) (h ^ (h >>> 16)) & mask;
            while (counts[index] != 0 && keys[index] != id) index = (index + 1) & mask;
            return index;
        }

        /// Returns the number of earlier visits with this ID.
        int nextOccurrence(long nodeId) {
            int index = slot(nodeId);
            if (counts[index] != 0) return counts[index]++;
            keys[index] = nodeId;
            counts[index] = 1;
            if (++size >= threshold) rehash();
            return 0;
        }

        /// Preserves occurrence totals when doubling the table.
        private void rehash() {
            var oldKeys = keys;
            var oldCounts = counts;
            keys = new long[Math.multiplyExact(keys.length, 2)];
            counts = new int[keys.length];
            mask = keys.length - 1;
            threshold *= 2;
            for (int i = 0; i < oldKeys.length; i++) {
                if (oldCounts[i] == 0) continue;
                int index = slot(oldKeys[i]);
                keys[index] = oldKeys[i];
                counts[index] = oldCounts[i];
            }
        }
    }

    /// Temporary index of shallow node data. No index survives publication.
    @NotNullByDefault
    private static final class Tree {
        /// Preorder entry point.
        private NodeKey root;
        /// Paint-order traversal produces deterministic patch order.
        private final Map<NodeKey, NodeData> nodes = new LinkedHashMap<>();

        /// Assigns a unique key to every occurrence of a node.
        Tree(Scene scene) {
            root = visit(scene.root(), new OccurrenceCounter());
        }

        /// Numbers repeated IDs before descending into decorators that share their child's ID.
        private NodeKey visit(SceneNode node, OccurrenceCounter counts) {
            var key = new NodeKey(node.nodeId(), counts.nextOccurrence(node.nodeId()));
            NodeData data = switch (node) {
                case GroupNode group -> {
                    var children = new ArrayList<NodeKey>(group.children().size());
                    for (var child : group.children()) children.add(visit(child, counts));
                    yield new Group(children);
                }
                case TransformNode n -> new Transform(n.transform(), n.compositionSlot(), visit(n.child(), counts));
                case ClipNode n -> new Clip(n.clip(), n.compositionSlot(), visit(n.child(), counts));
                case LayerNode n -> new Layer(n.spec(), n.compositionSlot(), visit(n.child(), counts));
                case ScrollNode n -> new Scroll(n.viewport(), n.scrollX(), n.scrollY(), visit(n.child(), counts));
                case DisplayListNode n -> new Picture(n.offset(), n.displayList());
            };
            nodes.put(key, data);
            return key;
        }

        /// Consumes each occurrence exactly once, detecting missing or circular references.
        private SceneNode build(NodeKey key) {
            long id = key.nodeId();
            return switch (nodes.remove(key)) {
                case null -> throw new IllegalArgumentException("Unresolved scene node " + key);
                case Group group -> {
                    var children = new ArrayList<SceneNode>(group.children().size());
                    for (var child : group.children()) children.add(build(child));
                    yield new GroupNode(id, children);
                }
                case Transform n -> new TransformNode(id, n.transform(), build(n.child()), n.compositionSlot());
                case Clip n -> new ClipNode(id, n.clip(), build(n.child()), n.compositionSlot());
                case Layer n -> new LayerNode(id, n.spec(), build(n.child()), n.compositionSlot());
                case Scroll n -> new ScrollNode(id, n.viewport(), n.scrollX(), n.scrollY(), build(n.child()));
                case Picture n -> new DisplayListNode(id, n.offset(), n.displayList());
            };
        }
    }
}
