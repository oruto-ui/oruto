package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable hierarchical tree node backing a {@link TreemapModel}.
/// Subtree totals are precomputed at construction and node IDs are validated unique across the tree.
@NotNullByDefault
public final class TreemapNode {
    private final String id;
    private final String label;
    private final double totalValue;
    private final @Nullable Color color;
    private final @Unmodifiable List<TreemapNode> children;

    private TreemapNode(String id, String label, double totalValue, @Nullable Color color,
                        List<TreemapNode> children) {
        this.id = Objects.requireNonNull(id, "id");
        this.label = Objects.requireNonNull(label, "label");
        this.totalValue = totalValue;
        this.color = color;
        this.children = List.copyOf(children);
    }

    /// Creates a leaf node with a finite non-negative value.
    public static TreemapNode leaf(String id, String label, double value) {
        return leaf(id, label, value, null);
    }

    /// Creates a leaf node with an explicit color override.
    public static TreemapNode leaf(String id, String label, double value, @Nullable Color color) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException("TreemapNode value must be finite and >= 0: " + value);
        }
        return new TreemapNode(id, label, value, color, List.of());
    }

    /// Creates a branch node summing its children's totals.
    public static TreemapNode branch(String id, String label, List<TreemapNode> children) {
        return branch(id, label, null, children);
    }

    /// Creates a branch node with an explicit color override.
    public static TreemapNode branch(String id, String label, @Nullable Color color, List<TreemapNode> children) {
        Objects.requireNonNull(children, "children");
        double sum = 0.0;
        var directIds = new HashSet<String>(children.size() + 1);
        directIds.add(id);
        for (var child : children) {
            sum += Objects.requireNonNull(child, "child").totalValue;
            if (!directIds.add(child.id)) {
                throw new IllegalArgumentException("Duplicate TreemapNode id: " + child.id);
            }
        }
        return new TreemapNode(id, label, sum, color, children);
    }

    /// Validates that every node ID inside this subtree is globally unique in a single linear pass.
    static void validateUniqueIds(TreemapNode node, Set<String> seen) {
        if (!seen.add(node.id)) {
            throw new IllegalArgumentException("Duplicate TreemapNode id: " + node.id);
        }
        for (var child : node.children) {
            validateUniqueIds(child, seen);
        }
    }

    public String id() { return id; }
    public String label() { return label; }
    public double totalValue() { return totalValue; }
    public @Nullable Color color() { return color; }
    public @Unmodifiable List<TreemapNode> children() { return children; }
    public boolean isLeaf() { return children.isEmpty(); }

    /// Finds a node by ID inside this subtree, or returns null.
    public @Nullable TreemapNode findById(String targetId) {
        if (id.equals(targetId)) return this;
        for (var child : children) {
            @Nullable TreemapNode found = child.findById(targetId);
            if (found != null) return found;
        }
        return null;
    }

    /// Finds the ancestor path from this node down to {@code targetId}, or returns null.
    public @Nullable @Unmodifiable List<TreemapNode> pathTo(String targetId) {
        var path = new java.util.ArrayList<TreemapNode>();
        if (collectPath(this, targetId, path)) return List.copyOf(path);
        return null;
    }

    private static boolean collectPath(TreemapNode current, String targetId, List<TreemapNode> out) {
        out.add(current);
        if (current.id.equals(targetId)) return true;
        for (var child : current.children) {
            if (collectPath(child, targetId, out)) return true;
        }
        out.removeLast();
        return false;
    }
}
