package org.glavo.oruto.widgets.collection.tests;

import java.util.Comparator;
import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.widgets.collection.GroupedListProxy;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.collection.SortFilterProxy;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests composable {@link SortFilterProxy} pipelines and {@link GroupedListProxy} collapsible grouping.
@NotNullByDefault
final class ReactiveDataProxyTest {
    /// Sample record with stable business key.
    private record Row(String id, String group, String name, int score, boolean active) {}

    /// Chained SortFilterProxy updates reactively while preserving business-key SelectionModel state.
    @Test void chainedSortFilterPreservesBusinessKeySelection() {
        var source = Signal.of(List.of(
                new Row("r1", "A", "Alpha", 30, true),
                new Row("r2", "A", "Beta", 90, false),
                new Row("r3", "B", "Gamma", 70, true),
                new Row("r4", "B", "Delta", 50, true)));

        var activeOnly = SortFilterProxy.of(source).filter(Row::active);
        var sorted = SortFilterProxy.of(activeOnly.itemsSignal())
                .sortBy(Comparator.comparingInt(Row::score).reversed());

        var selection = new SelectionModel<String>(SelectionMode.SINGLE);
        selection.selectSingle("r4");

        assertEquals(List.of("r3", "r4", "r1"), sorted.items().stream().map(Row::id).toList());
        assertEquals("r4", selection.activeKey());

        // Toggle filter and update source -> proxy updates while business-key selection stays valid.
        activeOnly.filter(null);
        assertEquals(List.of("r2", "r3", "r4", "r1"), sorted.items().stream().map(Row::id).toList());
        assertEquals("r4", selection.activeKey());

        sorted.searchable(Row::name).search("am");
        assertEquals(List.of("r3"), sorted.items().stream().map(Row::id).toList());
    }

    /// GroupedListProxy emits headers and rows, reacting to toggleGroup, collapseAll, and expandAll.
    @Test void groupedListCollapseAndExpand() {
        var source = Signal.of(List.of(
                new Row("1", "UI", "Button", 1, true),
                new Row("2", "Core", "Signal", 2, true),
                new Row("3", "UI", "Menu", 3, true)));
        var grouped = new GroupedListProxy<>(source, Row::group, Comparator.naturalOrder());

        // 2 headers + 3 rows = 5 entries
        assertEquals(5, grouped.items().size());
        var first = assertInstanceOf(GroupedListProxy.GroupHeader.class, grouped.items().getFirst());
        assertEquals("Core", first.key());
        assertEquals(1, first.count());

        grouped.toggleGroup("UI");
        assertTrue(grouped.isCollapsed("UI"));
        assertEquals(3, grouped.items().size()); // Core header + Core row + UI header

        grouped.collapseAll();
        assertEquals(2, grouped.items().size());

        grouped.expandAll();
        assertEquals(5, grouped.items().size());
    }
}
