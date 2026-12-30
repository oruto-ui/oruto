package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.collection.*;
import java.util.*;
import java.util.stream.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Tree disclosure and deep projection regressions.
@NotNullByDefault
final class VirtualTreeTest {
    /// A deep single-child source with no recursive construction.
    @NotNullByDefault
    private static final class Chain implements TreeDataSource<Integer> {
        /// First item.
        @Override public List<Integer> roots() { return List.of(0); }
        /// Stable numeric identity.
        @Override public Object keyOf(Integer item) { return item; }
        /// Only the last entry is a leaf.
        @Override public boolean hasChildren(Integer item) { return item < 49_999; }
        /// Next item.
        @Override public List<Integer> childrenOf(Integer item) { return List.of(item + 1); }
    }

    /// Disclosure arrows alternate between opening and entering a branch.
    @Test void disclosure() {
        try (var host = HeadlessTestPlatform.create(new Size(240, 160), 1, Color.WHITE)) {
            var tree = new VirtualTreeWidget<>(new Chain());
            host.mount(tree);
            host.pressKey(PhysicalKey.TAB, 0, null);
            host.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(0, tree.selection().activeKey());
            assertEquals(2, tree.visibleRows().size());
            assertEquals(1, host.findAll(n -> n.role() == SemanticRole.TREE).size());
            var root = host.findByRoleAndName(SemanticRole.TREE_ITEM, "0");
            assertNotNull(root);
            assertNotEquals(0, root.flags() & SemanticFlag.EXPANDED.mask());
            host.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(1, tree.selection().activeKey());
            host.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals(0, tree.selection().activeKey());
            host.pressKey(PhysicalKey.LEFT, 0, null);
            assertEquals(1, tree.visibleRows().size());
            assertEquals(0, host.findByRoleAndName(SemanticRole.TREE_ITEM, "0").flags()
                    & SemanticFlag.EXPANDED.mask());
        }
    }

    /// A chain deeper than the JVM stack still mounts just its visible rows.
    @Test void deepTree() {
        try (var host = HeadlessTestPlatform.create(new Size(240, 160), 1, Color.WHITE)) {
            var tree = new VirtualTreeWidget<>(new Chain());
            tree.expandedKeys().set(IntStream.range(0, 49_999).boxed().collect(Collectors.toUnmodifiableSet()));
            host.mount(tree);
            assertEquals(50_000, tree.visibleRows().size());
            var guard = tree.realizedItem(0).mountGuard();
            tree.scrollTo(1_000_000);
            host.commit();
            assertFalse(guard.isAlive());
            assertEquals(7, tree.children().size());
        }
    }

    /// Collapsing clears hidden selected descendants and switching themes triggers a fresh repaint.
    @Test void collapseClearsHiddenSelectionAndThemeRepaints() {
        var theme = org.glavo.oruto.base.reactive.Signal.of(org.glavo.oruto.theme.Themes.light());
        try (var host = HeadlessTestPlatform.create(new Size(240, 160), 1, Color.WHITE)) {
            var tree = new VirtualTreeWidget<>(new Chain());
            host.mount(tree, org.glavo.oruto.core.environment.Environment.empty()
                    .with(org.glavo.oruto.theme.Theme.KEY, org.glavo.oruto.theme.Theme.dynamic(theme)));
            tree.setExpanded(0, true);
            host.commit();
            tree.selection().selectSingle(1);
            assertTrue(tree.selection().selectedKeys().peek().contains(1));
            tree.setExpanded(0, false);
            host.commit();
            assertFalse(tree.selection().selectedKeys().peek().contains(1));
            long version = host.runtime().commitVersion();
            theme.set(org.glavo.oruto.theme.Themes.dark());
            host.commit();
            assertTrue(host.runtime().commitVersion() > version);
        }
    }

    /// Selecting a tree row updates both painted dirty state and SemanticFlag.SELECTED immediately.
    @Test void selectionRepaintsAndUpdatesSemanticFlagLive() {
        try (var host = HeadlessTestPlatform.create(new Size(240, 160), 1, Color.WHITE)) {
            var tree = new VirtualTreeWidget<>(new Chain());
            host.mount(tree);
            tree.setExpanded(0, true);
            host.commit();
            long before = host.runtime().commitVersion();
            var firstNode = host.findByRoleAndName(SemanticRole.TREE_ITEM, "0");
            assertNotNull(firstNode);
            assertEquals(0, firstNode.flags() & SemanticFlag.SELECTED.mask());
            tree.selection().selectSingle(0);
            host.commit();
            assertTrue(host.runtime().commitVersion() > before);
            firstNode = host.findByRoleAndName(SemanticRole.TREE_ITEM, "0");
            assertNotNull(firstNode);
            assertNotEquals(0, firstNode.flags() & SemanticFlag.SELECTED.mask());
        }
    }
}
