package org.glavo.oruto.widgets.collection;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Computes header nesting depth, row-span / col-span geometry, and dynamic bounds for
/// flat or multi-level {@link TableColumnGroup} headers.
@NotNullByDefault
public final class GroupedHeaderLayout<T> {
    /// Placement descriptor for one group header cell spanning descendant leaf columns.
    @NotNullByDefault
    public record GroupSpan(
            String id,
            String title,
            int tier,
            int rowSpan,
            @Unmodifiable List<Integer> leafIndices,
            ColumnPin pin
    ) {}

    /// Original source nodes (flat leaves or nested groups).
    private final @Unmodifiable List<TableColumnNode<T>> roots;
    /// Flattened leaf columns in preorder.
    private final @Unmodifiable List<TableColumn<T>> leaves;
    /// Total number of header tiers (1 for flat tables).
    private final int depth;
    /// Tier index at which each flattened leaf column begins (0 for top-level leaves).
    private final int[] leafTiers;
    /// Precomputed group header descriptors in preorder.
    private final @Unmodifiable List<GroupSpan> groups;

    /// Builds a grouped header layout from {@code nodes}.
    public GroupedHeaderLayout(List<? extends TableColumnNode<T>> nodes) {
        this.roots = List.copyOf(Objects.requireNonNull(nodes, "nodes"));
        var leafList = new ArrayList<TableColumn<T>>();
        var tierList = new ArrayList<Integer>();
        var groupList = new ArrayList<GroupSpan>();
        int maxDepth = computeDepth(roots);
        this.depth = Math.max(1, maxDepth);
        collect(roots, 0, null, leafList, tierList, groupList);
        this.leaves = List.copyOf(leafList);
        this.leafTiers = tierList.stream().mapToInt(Integer::intValue).toArray();
        this.groups = List.copyOf(groupList);
    }

    private static <T> int computeDepth(List<? extends TableColumnNode<T>> nodes) {
        int max = 1;
        for (var node : nodes) {
            if (node instanceof TableColumnGroup<T> group) {
                max = Math.max(max, 1 + computeDepth(group.children()));
            }
        }
        return max;
    }

    private static <T> List<Integer> collect(
            List<? extends TableColumnNode<T>> nodes,
            int tier,
            @Nullable ColumnPin inheritedPin,
            List<TableColumn<T>> leaves,
            List<Integer> leafTiers,
            List<GroupSpan> groups
    ) {
        var covered = new ArrayList<Integer>();
        for (var node : nodes) {
            switch (node) {
                case TableColumn<T> leaf -> {
                    if (inheritedPin != null && leaf.pin() != inheritedPin) {
                        throw new IllegalArgumentException("Column '" + leaf.id() + "' pin conflicts with group pin " + inheritedPin);
                    }
                    int idx = leaves.size();
                    leaves.add(leaf);
                    leafTiers.add(tier);
                    covered.add(idx);
                }
                case TableColumnGroup<T> group -> {
                    @Nullable ColumnPin effectivePin = group.pin() != null ? group.pin() : inheritedPin;
                    if (group.pin() != null && inheritedPin != null && group.pin() != inheritedPin) {
                        throw new IllegalArgumentException("Group '" + group.id() + "' pin conflicts with ancestor pin " + inheritedPin);
                    }
                    var childIndices = collect(group.children(), tier + 1, effectivePin, leaves, leafTiers, groups);
                    ColumnPin resolvedPin = effectivePin != null ? effectivePin : leaves.get(childIndices.getFirst()).pin();
                    // Verify all descendant leaves sit in the same zone even when pin is implicit.
                    for (int leafIdx : childIndices) {
                        if (leaves.get(leafIdx).pin() != resolvedPin) {
                            throw new IllegalArgumentException(
                                    "Group '" + group.id() + "' spans conflicting pin zones");
                        }
                    }
                    groups.add(new GroupSpan(group.id(), group.title(), tier, 1, List.copyOf(childIndices), resolvedPin));
                    covered.addAll(childIndices);
                }
            }
        }
        return covered;
    }

    /// Original source root nodes.
    public @Unmodifiable List<TableColumnNode<T>> roots() { return roots; }

    /// Flattened leaf columns in preorder.
    public @Unmodifiable List<TableColumn<T>> leaves() { return leaves; }

    /// Total header tier count ({@code 1} for flat tables).
    public int depth() { return depth; }

    /// Starting header tier for leaf {@code leafIndex}.
    public int leafTier(int leafIndex) { return leafTiers[leafIndex]; }

    /// Row span for leaf {@code leafIndex} so shallower leaves stretch to the bottom header tier.
    public int leafRowSpan(int leafIndex) { return depth - leafTiers[leafIndex]; }

    /// All group header descriptors (empty for flat tables).
    public @Unmodifiable List<GroupSpan> groups() { return groups; }

    /// Computes the dynamic viewport-local bounds for {@code group}, or {@code null} when all
    /// descendant leaf columns are currently hidden.
    public @Nullable Rect computeGroupBounds(GroupSpan group, TableColumnLayout<T> layout,
                                             float viewportWidth, double scrollX, float tierHeight) {
        float minX = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        boolean anyVisible = false;
        for (int leafIdx : group.leafIndices()) {
            if (!layout.isColumnVisible(layout.column(leafIdx).id())) continue;
            float left = layout.leafViewportLeft(leafIdx, viewportWidth, scrollX);
            float right = left + layout.columnWidth(layout.column(leafIdx).id());
            minX = Math.min(minX, left);
            maxX = Math.max(maxX, right);
            anyVisible = true;
        }
        if (!anyVisible || maxX <= minX) return null;
        return new Rect(minX, group.tier() * tierHeight, maxX - minX, group.rowSpan() * tierHeight);
    }
}
