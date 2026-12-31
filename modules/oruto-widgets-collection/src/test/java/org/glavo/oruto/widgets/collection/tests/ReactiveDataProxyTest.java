package org.glavo.oruto.widgets.collection.tests;

import java.util.Comparator;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.collection.GroupedListProxy;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.collection.SortFilterProxy;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.TreeDataSource;
import org.glavo.oruto.widgets.collection.VirtualGridWidget;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.glavo.oruto.widgets.collection.VirtualTreeWidget;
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

    /// GroupedListProxy.of(ListDeltaSource) emits targeted non-reset deltas on single-group collapse toggles.
    @Test void groupedListDeltaSourceEmitsTargetedCollapseDeltas() {
        var model = new ListDataModel<>(List.of(
                new Row("1", "UI", "Button", 1, true),
                new Row("2", "Core", "Signal", 2, true),
                new Row("3", "UI", "Menu", 3, true)), Row::id);
        var grouped = GroupedListProxy.of(model, Row::group, Comparator.naturalOrder());
        assertEquals(5, grouped.snapshot().size());
        long rev0 = grouped.revision();

        grouped.toggleGroup("UI");
        var collapsed = grouped.deltaSignal().peek();
        assertTrue(collapsed.toRevision() > rev0);
        assertFalse(collapsed.isReset(), "Single-group collapse must emit targeted delta, not Reset");
        assertTrue(collapsed.changes().stream().anyMatch(c -> c instanceof ListChange.Removed<?>));
        assertEquals(3, collapsed.snapshot().size());

        grouped.toggleGroup("UI");
        var expanded = grouped.deltaSignal().peek();
        assertFalse(expanded.isReset(), "Single-group expand must emit targeted delta, not Reset");
        assertTrue(expanded.changes().stream().anyMatch(c -> c instanceof ListChange.Inserted<?>));
        assertEquals(5, expanded.snapshot().size());

        // Single-item insert within an existing group emits Replaced(header) + Inserted(row).
        model.append(new Row("4", "UI", "Dialog", 4, true));
        var inserted = grouped.deltaSignal().peek();
        assertFalse(inserted.isReset(), "Single-group insert must emit targeted delta, not Reset");
        assertTrue(inserted.changes().stream().anyMatch(c -> c instanceof ListChange.Inserted<?>));
        assertEquals(6, inserted.snapshot().size());

        // Single-item replace within an existing group emits Replaced(row).
        model.set(3, new Row("4", "UI", "Modal", 4, true));
        var replaced = grouped.deltaSignal().peek();
        assertFalse(replaced.isReset(), "Single-group replace must emit targeted delta, not Reset");
        assertTrue(replaced.changes().stream().anyMatch(c -> c instanceof ListChange.Replaced<?>));

        // Single-item update within an existing group emits Updated(row).
        model.notifyUpdated(3);
        var updated = grouped.deltaSignal().peek();
        assertFalse(updated.isReset(), "Single-group update must emit targeted delta, not Reset");
        assertTrue(updated.changes().stream().anyMatch(c -> c instanceof ListChange.Updated<?>));

        // Single-item remove leaving the group non-empty emits Replaced(header) + Removed(row).
        model.remove(3);
        var removed = grouped.deltaSignal().peek();
        assertFalse(removed.isReset(), "Single-group remove must emit targeted delta, not Reset");
        assertTrue(removed.changes().stream().anyMatch(c -> c instanceof ListChange.Removed<?>));
        assertEquals(5, removed.snapshot().size());
    }

    /// VirtualTreeWidget expands and collapses cleanly while reacting to TreeProjection delta updates.
    @Test void virtualTreeExpandCollapseDeltaUpdatesRows() {
        TreeDataSource<String> model = new TreeDataSource<>() {
            @Override public List<String> roots() { return List.of("root", "sibling"); }
            @Override public Object keyOf(String node) { return node; }
            @Override public boolean hasChildren(String node) { return "root".equals(node); }
            @Override public List<String> childrenOf(String node) {
                return "root".equals(node) ? List.of("child-1", "child-2") : List.of();
            }
        };
        try (var host = HeadlessTestPlatform.create(new Size(240, 200), 1f, Color.WHITE)) {
            var tree = new VirtualTreeWidget<>(model);
            host.mount(tree);
            assertEquals(2, tree.visibleRows().size());
            var rootRow = tree.realizedItem(0);
            var siblingRow = tree.realizedItem(1);
            assertNotNull(rootRow);
            assertNotNull(siblingRow);

            tree.setExpanded("root", true);
            host.commit();
            assertEquals(4, tree.visibleRows().size());
            assertSame(rootRow, tree.realizedItem(0));
            assertSame(siblingRow, tree.realizedItem(3));

            tree.setExpanded("root", false);
            host.commit();
            assertEquals(2, tree.visibleRows().size());
            assertSame(rootRow, tree.realizedItem(0));
            assertSame(siblingRow, tree.realizedItem(1));
        }
    }

    /// Per Slice 126B, directional navigation enters a focusable VirtualFocusHost when it has no
    /// realized focusable child items so gamepad/keyboard users can reach virtualized lists and tables.
    @Test void focusManagerEntersVirtualFocusHostWithoutRealizedFocusableChildren() {
        var rows = Signal.of(List.of(new Row("1", "A", "One", 1, true)));
        var table = new VirtualTableWidget<>(rows, Row::id,
                List.of(new TableColumn<>("name", "Name", 100f, 60f, 200f, true, null,
                        (r, _) -> BoxWidget.create().width(100f).height(24f)))).fixedSize(160f, 120f);
        var grid = new VirtualGridWidget<>(rows, Row::id, (r, _) -> BoxWidget.create().width(40f).height(40f),
                40f, 40f, 4f, 4f, 0, 32f, 32, new SelectionModel<>(SelectionMode.SINGLE))
                .fixedSize(160f, 120f);
        var before = org.glavo.oruto.core.control.Button.of("Before").fixedSize(60f, 32f);
        var after = org.glavo.oruto.core.control.Button.of("After").fixedSize(60f, 32f);
        var root = FlexWidget.create(FlexDirection.INLINE).gap(8f).children(before, table, grid, after);
        try (var host = HeadlessTestPlatform.create(new Size(500, 160), 1f, Color.WHITE)) {
            host.mount(root);
            var fm = host.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(before), true));
            assertTrue(fm.moveFocusDirection(FocusDirection.RIGHT));
            assertSame(table, fm.currentFocus().widget());
        }
    }
}
