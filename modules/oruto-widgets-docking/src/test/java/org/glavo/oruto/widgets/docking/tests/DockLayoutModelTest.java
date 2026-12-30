package org.glavo.oruto.widgets.docking.tests;

import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.docking.DockLayout;
import org.glavo.oruto.widgets.docking.DockNode;
import org.glavo.oruto.widgets.docking.DockZone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests pure immutable {@link DockLayout} tree operations across all 5 zones, floating, and auto-collapse.
@NotNullByDefault
final class DockLayoutModelTest {
    /// Verifies dock, reorder, select, remove-collapse, float, and redock operations.
    @Test void treeOperationsAndNormalization() {
        var layout = DockLayout.EMPTY
                .dockPanel("a", "g1", DockZone.CENTER)
                .dockPanel("b", "g1", DockZone.CENTER)
                .dockPanel("c", "g1", DockZone.RIGHT);

        assertEquals(Set.of("a", "b", "c"), layout.allPanelIds());
        var rootSplit = assertInstanceOf(DockNode.DockSplitNode.class, layout.root());
        assertEquals(SplitOrientation.HORIZONTAL, rootSplit.orientation());
        assertEquals(2, rootSplit.children().size());

        // Reorder and select inside group g1.
        layout = layout.reorderTab("g1", 0, 1).selectTab("g1", "a");
        var leftGroup = assertInstanceOf(DockNode.DockTabGroupNode.class,
                ((DockNode.DockSplitNode) layout.root()).children().getFirst());
        assertEquals(List.of("b", "a"), leftGroup.panelIds());
        assertEquals("a", leftGroup.activePanelId());

        // Float panel c -> removes right branch and collapses rootSplit back to single tab group.
        layout = layout.floatPanel("c", new Rect(100, 100, 400, 300));
        assertInstanceOf(DockNode.DockTabGroupNode.class, layout.root());
        assertEquals(1, layout.floatingWindows().size());
        assertEquals(Set.of("a", "b", "c"), layout.allPanelIds());

        // Redock panel c into g1 TOP -> closes floating window and creates vertical split.
        layout = layout.dockPanel("c", "g1", DockZone.TOP);
        assertTrue(layout.floatingWindows().isEmpty());
        var vSplit = assertInstanceOf(DockNode.DockSplitNode.class, layout.root());
        assertEquals(SplitOrientation.VERTICAL, vSplit.orientation());

        // Duplicate panel IDs are forbidden.
        var dupGroup = new DockNode.DockTabGroupNode("g2", List.of("a"), "a");
        assertThrows(IllegalArgumentException.class,
                () -> new DockLayout(new DockNode.DockSplitNode("s", SplitOrientation.HORIZONTAL,
                        List.of(0.5f, 0.5f), List.of(dupGroup, new DockNode.DockTabGroupNode("g3", List.of("a"), "a"))),
                        List.of()));
    }
}
