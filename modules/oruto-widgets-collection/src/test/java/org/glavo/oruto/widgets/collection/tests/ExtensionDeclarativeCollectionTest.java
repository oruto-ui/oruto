package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.widgets.collection.TreeDataSource;
import org.glavo.oruto.widgets.collection.VirtualGrid;
import org.glavo.oruto.widgets.collection.VirtualGridWidget;
import org.glavo.oruto.widgets.collection.VirtualTree;
import org.glavo.oruto.widgets.collection.VirtualTreeWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 112C repeat materialization for declarative {@link VirtualGrid} and {@link VirtualTree}.
@NotNullByDefault
final class ExtensionDeclarativeCollectionTest {
    @Test
    void virtualGridAndVirtualTreeMaterializeIndependently() {
        var items = Signal.of(List.of("a", "b", "c"));
        var gridSpec = VirtualGrid.of(items, s -> s, (sig, _) -> Text.of(sig), 80f, 40f)
                .gap(4f, 6f)
                .fixedColumns(2);
        var g1 = assertInstanceOf(VirtualGridWidget.class, gridSpec.materialize());
        var g2 = assertInstanceOf(VirtualGridWidget.class, gridSpec.materialize());
        assertNotSame(g1, g2);

        var source = new TreeDataSource<String>() {
            @Override public List<String> roots() { return List.of("root"); }
            @Override public Object keyOf(String item) { return item; }
            @Override public boolean hasChildren(String item) { return false; }
            @Override public List<String> childrenOf(String item) { return List.of(); }
        };
        var treeSpec = VirtualTree.of(source).rowHeight(28f).overscanExtent(64f);
        var t1 = assertInstanceOf(VirtualTreeWidget.class, treeSpec.materialize());
        var t2 = assertInstanceOf(VirtualTreeWidget.class, treeSpec.materialize());
        assertNotSame(t1, t2);
    }
}
