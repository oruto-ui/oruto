package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.ValueLayout;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.collection.ColumnPin;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.TableColumnGroup;
import org.glavo.oruto.widgets.collection.TreeDataSource;
import org.glavo.oruto.widgets.collection.TreeRow;
import org.glavo.oruto.widgets.collection.VirtualTreeTable;
import org.glavo.oruto.widgets.collection.VirtualTreeTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 111B {@link VirtualTreeTableWidget}, keyboard expand/collapse, selection pruning,
/// sibling sorting, grouped headers, and repeat materialization.
@NotNullByDefault
final class VirtualTreeTableTest {
    private record Node(String id, int size, List<Node> children) {}

    private static TreeDataSource<Node> sampleTree() {
        var c2 = new Node("c2", 200, List.of());
        var c1 = new Node("c1", 100, List.of());
        var dir = new Node("dir", 0, List.of(c2, c1));
        var file = new Node("file", 50, List.of());
        return new TreeDataSource<>() {
            @Override public List<Node> roots() { return List.of(dir, file); }
            @Override public Object keyOf(Node item) { return item.id(); }
            @Override public boolean hasChildren(Node item) { return !item.children().isEmpty(); }
            @Override public List<Node> childrenOf(Node item) { return item.children(); }
        };
    }

    /// Editors receive the source item and participate in table commit and cancellation.
    @Test void wrappedColumnPreservesEditor() {
        var commits = new AtomicInteger();
        var col = new TableColumn<Node>("name", "Name", 160f, 80f, 300f, true, null,
                (item, _) -> TextWidget.bind(() -> item.get().id())).withEditor(context -> {
            assertEquals("c2", context.rowValue().id());
            assertEquals("c2", context.rowKey());
            assertEquals("name", context.columnId());
            assertEquals(1, context.rowIndex());
            context.onCommit(commits::incrementAndGet);
            return TextWidget.of(context.rowValue().id());
        });
        var tree = (VirtualTreeTableWidget<?>) VirtualTreeTable.of(sampleTree(), List.of(col)).materialize();
        try (var h = HeadlessTestPlatform.create(new Size(240, 200), 1f, Color.WHITE)) {
            h.mount(tree, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            tree.setExpanded("dir", true);
            h.commit();
            assertTrue(tree.table().startEditing("c2", "name"));
            h.commit();
            tree.table().commitEdit();
            assertEquals(1, commits.get());
            h.commit();
            assertTrue(tree.table().startEditing("c2", "name"));
            tree.table().cancelEdit();
            assertEquals(1, commits.get());
        }
    }

    /// The indented prefix contains a visible vertical stroke only when guides are enabled.
    @Test void treeGuidesPaintVerticalStrokes() {
        var col = new TableColumn<Node>("name", "Name", 160f, 80f, 300f, true, null,
                (item, _) -> TextWidget.bind(() -> item.get().id()));
        var spec = VirtualTreeTable.of(sampleTree(), List.of(col)).indentStep(17f);
        for (boolean enabled : new boolean[]{false, true}) {
            var tree = (VirtualTreeTableWidget<?>) spec.showTreeGuides(enabled).materialize();
            try (var h = HeadlessTestPlatform.create(new Size(240, 200), 1f, Color.WHITE)) {
                h.mount(tree, Environment.empty().with(Theme.KEY, Themes.light()).with(TextWidget.FONTS, TestFonts.chain()));
                tree.setExpanded("dir", true);
                h.commit();
                try (var pixels = h.renderPixels(SceneRenderResources.EMPTY)) {
                    // The first child follows a 32px header and a 32px root row, with a 10px cell inset.
                    for (int y = 74; y <= 85; y++) {
                        long offset = pixels.rowOffset(y) + 18 * 4L;
                        var data = pixels.segment();
                        assertEquals(enabled, data.get(ValueLayout.JAVA_BYTE, offset)
                                != data.get(ValueLayout.JAVA_BYTE, offset + 4));
                    }
                }
            }
        }
    }

    @Test
    void expandCollapseKeyboardSelectionPruningSiblingSortAndSpec() {
        var nameCol = new TableColumn<Node>("name", "Name", 160f, 80f, 300f, true,
                Comparator.comparing(Node::id), (item, _) -> TextWidget.bind(() -> item.get().id()))
                .withPin(ColumnPin.LEFT);
        var sizeCol = new TableColumn<Node>("size", "Size", 100f, 60f, 200f, true,
                Comparator.comparingInt(Node::size), (item, _) -> TextWidget.bind(() -> String.valueOf(item.get().size())));
        var statsGroup = TableColumnGroup.of("stats", "Stats", sizeCol);

        var spec = VirtualTreeTable.of(sampleTree(), List.of(nameCol, statsGroup))
                .indentStep(18f)
                .showTreeGuides(true);

        @SuppressWarnings("unchecked")
        var t1 = (VirtualTreeTableWidget<Node>) assertInstanceOf(VirtualTreeTableWidget.class, spec.materialize());
        @SuppressWarnings("unchecked")
        var t2 = (VirtualTreeTableWidget<Node>) assertInstanceOf(VirtualTreeTableWidget.class, spec.materialize());
        assertNotSame(t1, t2);

        try (var h = HeadlessTestPlatform.create(new Size(400f, 260f), 1f, Color.WHITE)) {
            h.mount(t1, Environment.empty()
                    .with(Theme.KEY, Themes.light())
                    .with(TextWidget.FONTS, TestFonts.chain()));

            assertEquals(List.of("dir", "file"),
                    t1.visibleRows().stream().map(r -> ((TreeRow<?>) r).key()).toList());

            // Focus tree-table and press Right on "dir" to expand.
            t1.selection().selectSingle("dir");
            h.runtime().focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(t1.table(), null), false);
            h.pressKey(PhysicalKey.RIGHT, 0, null);
            h.runtime().commitFrame(2L);
            assertEquals(List.of("dir", "c2", "c1", "file"),
                    t1.visibleRows().stream().map(r -> ((TreeRow<?>) r).key()).toList());

            // Sort siblings ascending by id without breaking hierarchy.
            t1.sortSiblings(Comparator.comparing(Node::id));
            h.runtime().commitFrame(3L);
            assertEquals(List.of("dir", "c1", "c2", "file"),
                    t1.visibleRows().stream().map(r -> ((TreeRow<?>) r).key()).toList());

            // Select child "c1", press Left -> jumps to parent "dir", then Left again -> collapses and prunes child selection.
            t1.selection().selectSingle("c1");
            h.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals("dir", t1.selection().activeKey());

            t1.selection().selectSingle("c1");
            t1.setExpanded("dir", false);
            h.runtime().commitFrame(4L);
            assertEquals(List.of("dir", "file"),
                    t1.visibleRows().stream().map(r -> ((TreeRow<?>) r).key()).toList());
            assertFalse(t1.selection().selectedKeys().peek().contains("c1"),
                    "Collapsing parent must prune hidden descendant selection");
        }
    }
}
