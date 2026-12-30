package org.glavo.oruto.canvas;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dynamic 2D R-Tree supporting fast frustum culling, point hit-testing, and O(1) {@link #totalBounds()}.
@NotNullByDefault
public final class SpatialIndex<T> {
    /// Maximum entries per node before splitting.
    private static final int MAX_ENTRIES = 16;

    /// Internal tree node storing either child nodes or leaf entries.
    @NotNullByDefault
    private static final class Node<T> {
        /// Whether this node directly stores items.
        final boolean leaf;
        /// Child nodes (non-empty when `!leaf`).
        final ArrayList<Node<T>> children;
        /// Leaf items (non-empty when `leaf`).
        final ArrayList<T> items;
        /// Per-entry bounding boxes aligned with {@link #children} or {@link #items}.
        final ArrayList<Rect> bounds;
        /// Parent link for incremental bounding-box updates and splits.
        @Nullable Node<T> parent;
        /// Cached union of all entry bounds.
        Rect total = Rect.EMPTY;

        /// Allocates an empty leaf or internal node.
        Node(boolean leaf) {
            this.leaf = leaf;
            this.children = leaf ? new ArrayList<>(0) : new ArrayList<>(MAX_ENTRIES + 1);
            this.items = leaf ? new ArrayList<>(MAX_ENTRIES + 1) : new ArrayList<>(0);
            this.bounds = new ArrayList<>(MAX_ENTRIES + 1);
        }

        /// Current entry count.
        int size() {
            return bounds.size();
        }

        /// Recomputes {@link #total} from direct entries.
        void recomputeBounds() {
            int n = bounds.size();
            if (n == 0) {
                total = Rect.EMPTY;
                return;
            }
            var first = bounds.getFirst();
            float minX = first.x(), minY = first.y(), maxX = first.maxX(), maxY = first.maxY();
            for (int i = 1; i < n; i++) {
                var r = bounds.get(i);
                if (r.x() < minX) minX = r.x();
                if (r.y() < minY) minY = r.y();
                if (r.maxX() > maxX) maxX = r.maxX();
                if (r.maxY() > maxY) maxY = r.maxY();
            }
            total = new Rect(minX, minY, maxX - minX, maxY - minY);
        }
    }

    /// Root node of the R-Tree.
    private Node<T> root = new Node<>(true);
    /// Total indexed item count.
    private int size;

    /// Creates an empty 2D spatial index.
    public SpatialIndex() {}

    /// Returns the number of indexed items.
    public int size() {
        return size;
    }

    /// Returns the cached union bounds of all indexed items in O(1).
    public Rect totalBounds() {
        return root.total;
    }

    /// Clears all indexed entries.
    public void clear() {
        root = new Node<>(true);
        size = 0;
    }

    /// Inserts {@code item} with its world bounding box {@code box}.
    public void insert(T item, Rect box) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(box, "box");
        Node<T> leaf = chooseLeaf(root, box);
        leaf.items.add(item);
        leaf.bounds.add(box);
        size++;
        adjustAndSplit(leaf);
    }

    /// Removes {@code item} matching {@code box}, returning {@code true} if found.
    public boolean remove(T item, Rect box) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(box, "box");
        boolean removed = removeFrom(root, item, box);
        if (removed) {
            size--;
            while (!root.leaf && root.size() == 1) {
                root = root.children.getFirst();
                root.parent = null;
            }
            if (root.size() == 0) {
                root = new Node<>(true);
            }
        }
        return removed;
    }

    /// Updates an item's bounding box cleanly.
    public void update(T item, Rect oldBounds, Rect newBounds) {
        remove(item, oldBounds);
        insert(item, newBounds);
    }

    /// Appends every item whose bounding box intersects {@code queryBounds} into {@code out}.
    public void queryRect(Rect queryBounds, List<T> out) {
        if (size == 0 || queryBounds.isEmpty()) return;
        queryRectNode(root, queryBounds, out);
    }

    /// Appends every item whose bounding box contains `(x, y)` into {@code out}.
    public void queryPoint(float x, float y, List<T> out) {
        if (size == 0) return;
        queryPointNode(root, x, y, out);
    }

    /// Recursive rectangle intersection query avoiding intermediate allocations.
    private static <T> void queryRectNode(Node<T> node, Rect q, List<T> out) {
        if (!rectsIntersect(node.total, q)) return;
        int n = node.bounds.size();
        if (node.leaf) {
            for (int i = 0; i < n; i++) {
                if (rectsIntersect(node.bounds.get(i), q)) {
                    out.add(node.items.get(i));
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                if (rectsIntersect(node.bounds.get(i), q)) {
                    queryRectNode(node.children.get(i), q, out);
                }
            }
        }
    }

    /// Recursive point containment query avoiding intermediate allocations.
    private static <T> void queryPointNode(Node<T> node, float x, float y, List<T> out) {
        if (!containsPoint(node.total, x, y)) return;
        int n = node.bounds.size();
        if (node.leaf) {
            for (int i = 0; i < n; i++) {
                if (containsPoint(node.bounds.get(i), x, y)) {
                    out.add(node.items.get(i));
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                if (containsPoint(node.bounds.get(i), x, y)) {
                    queryPointNode(node.children.get(i), x, y, out);
                }
            }
        }
    }

    /// Recursively removes one matching leaf entry and repairs ancestor bounds.
    private static <T> boolean removeFrom(Node<T> node, T item, Rect box) {
        if (!rectsIntersect(node.total, box) && !node.total.equals(box)) return false;
        int n = node.bounds.size();
        if (node.leaf) {
            for (int i = 0; i < n; i++) {
                if (node.items.get(i) == item || node.items.get(i).equals(item)) {
                    int last = n - 1;
                    node.items.set(i, node.items.get(last));
                    node.bounds.set(i, node.bounds.get(last));
                    node.items.remove(last);
                    node.bounds.remove(last);
                    node.recomputeBounds();
                    return true;
                }
            }
            return false;
        }
        for (int i = 0; i < n; i++) {
            if (!rectsIntersect(node.bounds.get(i), box) && !node.bounds.get(i).equals(box)) continue;
            var child = node.children.get(i);
            if (removeFrom(child, item, box)) {
                if (child.size() == 0) {
                    int last = n - 1;
                    node.children.set(i, node.children.get(last));
                    node.bounds.set(i, node.bounds.get(last));
                    node.children.remove(last);
                    node.bounds.remove(last);
                } else {
                    node.bounds.set(i, child.total);
                }
                node.recomputeBounds();
                return true;
            }
        }
        return false;
    }

    /// Selects the leaf requiring minimum area enlargement for {@code box}.
    private static <T> Node<T> chooseLeaf(Node<T> node, Rect box) {
        Node<T> cur = node;
        while (!cur.leaf) {
            int best = 0;
            float bestEnlarge = Float.POSITIVE_INFINITY;
            float bestArea = Float.POSITIVE_INFINITY;
            int n = cur.bounds.size();
            for (int i = 0; i < n; i++) {
                var r = cur.bounds.get(i);
                float area = r.width() * r.height();
                float enlarge = enlargement(r, box);
                if (enlarge < bestEnlarge || (enlarge == bestEnlarge && area < bestArea)) {
                    bestEnlarge = enlarge;
                    bestArea = area;
                    best = i;
                }
            }
            cur = cur.children.get(best);
        }
        return cur;
    }

    /// Propagates bounding-box growth and splits overflowing nodes upward to the root.
    private void adjustAndSplit(Node<T> start) {
        Node<T> cur = start;
        while (true) {
            cur.recomputeBounds();
            if (cur.size() <= MAX_ENTRIES) {
                var parent = cur.parent;
                if (parent == null) return;
                int idx = parent.children.indexOf(cur);
                if (idx >= 0) parent.bounds.set(idx, cur.total);
                cur = parent;
                continue;
            }
            Node<T> sibling = split(cur);
            var parent = cur.parent;
            if (parent == null) {
                var newRoot = new Node<T>(false);
                newRoot.children.add(cur);
                newRoot.bounds.add(cur.total);
                newRoot.children.add(sibling);
                newRoot.bounds.add(sibling.total);
                cur.parent = newRoot;
                sibling.parent = newRoot;
                newRoot.recomputeBounds();
                root = newRoot;
                return;
            }
            int idx = parent.children.indexOf(cur);
            if (idx >= 0) parent.bounds.set(idx, cur.total);
            parent.children.add(sibling);
            parent.bounds.add(sibling.total);
            sibling.parent = parent;
            cur = parent;
        }
    }

    /// Splits an overflowing node along its widest centroid span into two balanced halves.
    private static <T> Node<T> split(Node<T> node) {
        int n = node.bounds.size();
        float minCX = Float.POSITIVE_INFINITY, maxCX = Float.NEGATIVE_INFINITY;
        float minCY = Float.POSITIVE_INFINITY, maxCY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            var r = node.bounds.get(i);
            float cx = r.centerX(), cy = r.centerY();
            if (cx < minCX) minCX = cx;
            if (cx > maxCX) maxCX = cx;
            if (cy < minCY) minCY = cy;
            if (cy > maxCY) maxCY = cy;
        }
        boolean splitX = (maxCX - minCX) >= (maxCY - minCY);
        float pivot = splitX ? (minCX + maxCX) * 0.5f : (minCY + maxCY) * 0.5f;

        var right = new Node<T>(node.leaf);
        var leftBounds = new ArrayList<Rect>(n);
        var leftItems = node.leaf ? new ArrayList<T>(n) : null;
        var leftChildren = node.leaf ? null : new ArrayList<Node<T>>(n);

        for (int i = 0; i < n; i++) {
            var r = node.bounds.get(i);
            float coord = splitX ? r.centerX() : r.centerY();
            boolean goRight = coord > pivot;
            if (goRight) {
                right.bounds.add(r);
                if (node.leaf) right.items.add(node.items.get(i));
                else {
                    var c = node.children.get(i);
                    c.parent = right;
                    right.children.add(c);
                }
            } else {
                leftBounds.add(r);
                if (node.leaf) leftItems.add(node.items.get(i));
                else leftChildren.add(node.children.get(i));
            }
        }
        // Guarantee neither side is empty even when all centroids coincide.
        if (leftBounds.isEmpty()) {
            int last = right.bounds.size() - 1;
            leftBounds.add(right.bounds.remove(last));
            if (node.leaf) leftItems.add(right.items.remove(last));
            else {
                var c = right.children.remove(last);
                c.parent = node;
                leftChildren.add(c);
            }
        } else if (right.bounds.isEmpty()) {
            int last = leftBounds.size() - 1;
            right.bounds.add(leftBounds.remove(last));
            if (node.leaf) right.items.add(leftItems.remove(last));
            else {
                var c = leftChildren.remove(last);
                c.parent = right;
                right.children.add(c);
            }
        }
        node.bounds.clear();
        node.bounds.addAll(leftBounds);
        if (node.leaf) {
            node.items.clear();
            node.items.addAll(leftItems);
        } else {
            node.children.clear();
            node.children.addAll(leftChildren);
        }
        node.recomputeBounds();
        right.recomputeBounds();
        return right;
    }

    /// Computes area enlargement required to include {@code add} inside {@code base}.
    private static float enlargement(Rect base, Rect add) {
        float minX = Math.min(base.x(), add.x());
        float minY = Math.min(base.y(), add.y());
        float maxX = Math.max(base.maxX(), add.maxX());
        float maxY = Math.max(base.maxY(), add.maxY());
        return (maxX - minX) * (maxY - minY) - (base.width() * base.height());
    }

    /// Inclusive-boundary rectangle intersection check (handles zero-size point boxes cleanly).
    private static boolean rectsIntersect(Rect a, Rect b) {
        return a.x() <= b.maxX() && a.maxX() >= b.x() && a.y() <= b.maxY() && a.maxY() >= b.y();
    }

    /// Inclusive point containment check.
    private static boolean containsPoint(Rect r, float x, float y) {
        return x >= r.x() && x <= r.maxX() && y >= r.y() && y <= r.maxY();
    }
}
