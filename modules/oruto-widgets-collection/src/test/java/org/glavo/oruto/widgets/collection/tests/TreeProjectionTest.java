package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Comparator;
import java.util.List;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.widgets.collection.TreeDataSource;
import org.glavo.oruto.widgets.collection.TreeProjection;
import org.glavo.oruto.widgets.collection.TreeRow;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 111B shared {@link TreeProjection} incremental deltas, sibling sorting, and filtering.
@NotNullByDefault
final class TreeProjectionTest {
    private record Node(String id, List<Node> children) {}

    private static TreeDataSource<Node> source(List<Node> roots) {
        return new TreeDataSource<>() {
            @Override public List<Node> roots() { return roots; }
            @Override public Object keyOf(Node item) { return item.id(); }
            @Override public boolean hasChildren(Node item) { return !item.children().isEmpty(); }
            @Override public List<Node> childrenOf(Node item) { return item.children(); }
        };
    }

    @Test
    void expandCollapseEmitTargetedDeltasWithoutReset() {
        var rootA = new Node("A", List.of(
                new Node("A2", List.of()),
                new Node("A1", List.of())
        ));
        var rootB = new Node("B", List.of());
        var projection = new TreeProjection<>(source(List.of(rootA, rootB)));
        assertEquals(List.of("A", "B"), projection.snapshot().stream().map(TreeRow::key).toList());

        // Expanding emits Inserted (no Reset).
        assertTrue(projection.setExpanded("A", true));
        var expandDelta = projection.deltaSignal().peek();
        assertFalse(expandDelta.isReset());
        assertTrue(expandDelta.changes().stream().anyMatch(c -> c instanceof ListChange.Inserted<?>));
        assertEquals(List.of("A", "A2", "A1", "B"),
                projection.snapshot().stream().map(TreeRow::key).toList());

        // Collapsing emits Removed (no Reset).
        assertTrue(projection.setExpanded("A", false));
        var collapseDelta = projection.deltaSignal().peek();
        assertFalse(collapseDelta.isReset());
        assertTrue(collapseDelta.changes().stream().anyMatch(c -> c instanceof ListChange.Removed<?>));
        assertEquals(List.of("A", "B"), projection.snapshot().stream().map(TreeRow::key).toList());
    }

    @Test
    void siblingSortAndAncestorPreservingFilter() {
        var rootB = new Node("B", List.of(new Node("B2", List.of()), new Node("B1", List.of())));
        var rootA = new Node("A", List.of(new Node("target", List.of())));
        var projection = new TreeProjection<>(source(List.of(rootB, rootA)));
        projection.setExpandedKeys(java.util.Set.of("A", "B"));

        projection.setSiblingComparator(Comparator.comparing(Node::id));
        assertEquals(List.of("A", "target", "B", "B1", "B2"),
                projection.snapshot().stream().map(TreeRow::key).toList());

        // Filter keeps ancestor A of matching leaf "target".
        projection.setFilter(n -> n.id().equals("target"));
        assertEquals(List.of("A", "target"),
                projection.snapshot().stream().map(TreeRow::key).toList());
    }
}
