package org.glavo.oruto.widgets.docking;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.widgets.SplitOrientation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure immutable docking workspace snapshot with normalized tree-editing operations.
@NotNullByDefault
public record DockLayout(@Nullable DockNode root, @Unmodifiable List<DockFloatingWindow> floatingWindows) {
    /// Empty layout with no docked or floating panels.
    public static final DockLayout EMPTY = new DockLayout(null, List.of());
    /// Monotonic suffix generator for synthesized group, split, and floating window identifiers.
    private static final AtomicLong IDS = new AtomicLong(1);

    /// Validates floating windows and forbids duplicate panel IDs across the layout.
    public DockLayout {
        floatingWindows = List.copyOf(Objects.requireNonNull(floatingWindows, "floatingWindows"));
        var seen = new LinkedHashSet<String>();
        if (root != null) collectPanelIds(root, seen, true);
        for (var fw : floatingWindows) {
            collectPanelIds(fw.root(), seen, true);
        }
    }

    /// Generates a unique synthetic ID with the supplied prefix.
    private static String nextId(String prefix) {
        return prefix + "-" + IDS.getAndIncrement();
    }

    /// Returns an immutable set of all panel IDs in root and floating windows.
    public @Unmodifiable Set<String> allPanelIds() {
        var out = new LinkedHashSet<String>();
        if (root != null) collectPanelIds(root, out, false);
        for (var fw : floatingWindows) collectPanelIds(fw.root(), out, false);
        return Set.copyOf(out);
    }

    /// Returns the group ID currently containing {@code panelId}, or {@code null} if absent.
    public @Nullable String findGroupContaining(String panelId) {
        if (root != null) {
            String found = findGroup(root, panelId);
            if (found != null) return found;
        }
        for (var fw : floatingWindows) {
            String found = findGroup(fw.root(), panelId);
            if (found != null) return found;
        }
        return null;
    }

    /// Moves or adds {@code panelId} into {@code targetGroupId} along {@code zone}.
    public DockLayout dockPanel(String panelId, String targetGroupId, DockZone zone) {
        Objects.requireNonNull(panelId, "panelId");
        Objects.requireNonNull(targetGroupId, "targetGroupId");
        Objects.requireNonNull(zone, "zone");
        var stripped = removePanel(panelId);
        if (stripped.root == null && stripped.floatingWindows.isEmpty()) {
            return new DockLayout(new DockNode.DockTabGroupNode(targetGroupId, List.of(panelId), panelId), List.of());
        }
        boolean[] inserted = {false};
        @Nullable DockNode nextRoot = stripped.root == null ? null
                : insertIntoNode(stripped.root, panelId, targetGroupId, zone, inserted);
        var nextFloating = new ArrayList<DockFloatingWindow>(stripped.floatingWindows.size());
        for (var fw : stripped.floatingWindows) {
            if (!inserted[0]) {
                DockNode updated = insertIntoNode(fw.root(), panelId, targetGroupId, zone, inserted);
                nextFloating.add(updated == fw.root() ? fw : new DockFloatingWindow(fw.windowId(), fw.logicalBounds(), updated));
            } else {
                nextFloating.add(fw);
            }
        }
        if (!inserted[0]) {
            if (nextRoot == null) {
                nextRoot = new DockNode.DockTabGroupNode(nextId("group"), List.of(panelId), panelId);
            } else {
                var newLeaf = new DockNode.DockTabGroupNode(nextId("group"), List.of(panelId), panelId);
                nextRoot = new DockNode.DockSplitNode(nextId("split"), SplitOrientation.HORIZONTAL,
                        List.of(0.5f, 0.5f), List.of(nextRoot, newLeaf));
            }
        }
        return new DockLayout(nextRoot, nextFloating);
    }

    /// Removes {@code panelId} from root or floating windows, collapsing empty groups and 1-child splits.
    public DockLayout removePanel(String panelId) {
        Objects.requireNonNull(panelId, "panelId");
        @Nullable DockNode nextRoot = root == null ? null : removeFromNode(root, panelId);
        var nextFloating = new ArrayList<DockFloatingWindow>(floatingWindows.size());
        for (var fw : floatingWindows) {
            @Nullable DockNode updated = removeFromNode(fw.root(), panelId);
            if (updated != null) {
                nextFloating.add(updated == fw.root() ? fw : new DockFloatingWindow(fw.windowId(), fw.logicalBounds(), updated));
            }
        }
        return new DockLayout(nextRoot, nextFloating);
    }

    /// Detaches {@code panelId} into a new floating window at {@code logicalBounds}.
    public DockLayout floatPanel(String panelId, Rect logicalBounds) {
        Objects.requireNonNull(panelId, "panelId");
        Objects.requireNonNull(logicalBounds, "logicalBounds");
        var stripped = removePanel(panelId);
        var fw = new DockFloatingWindow(nextId("float"), logicalBounds,
                new DockNode.DockTabGroupNode(nextId("group"), List.of(panelId), panelId));
        var nextFloating = new ArrayList<DockFloatingWindow>(stripped.floatingWindows.size() + 1);
        nextFloating.addAll(stripped.floatingWindows);
        nextFloating.add(fw);
        return new DockLayout(stripped.root, nextFloating);
    }

    /// Reorders a tab inside {@code groupId} from {@code fromIndex} to {@code toIndex}.
    public DockLayout reorderTab(String groupId, int fromIndex, int toIndex) {
        return mapNode(node -> {
            if (node instanceof DockNode.DockTabGroupNode g && g.groupId().equals(groupId)) {
                var list = new ArrayList<>(g.panelIds());
                if (fromIndex < 0 || fromIndex >= list.size() || toIndex < 0 || toIndex >= list.size() || fromIndex == toIndex) {
                    return g;
                }
                String moved = list.remove(fromIndex);
                list.add(toIndex, moved);
                return new DockNode.DockTabGroupNode(g.groupId(), list, g.activePanelId());
            }
            return node;
        });
    }

    /// Selects {@code panelId} as the active tab inside {@code groupId}.
    public DockLayout selectTab(String groupId, String panelId) {
        return mapNode(node -> {
            if (node instanceof DockNode.DockTabGroupNode g && g.groupId().equals(groupId)
                    && g.panelIds().contains(panelId) && !g.activePanelId().equals(panelId)) {
                return new DockNode.DockTabGroupNode(g.groupId(), g.panelIds(), panelId);
            }
            return node;
        });
    }

    /// Updates split weights for {@code splitId}.
    public DockLayout resizeSplit(String splitId, List<Float> newWeights) {
        Objects.requireNonNull(newWeights, "newWeights");
        return mapNode(node -> {
            if (node instanceof DockNode.DockSplitNode s && s.splitId().equals(splitId)
                    && s.children().size() == newWeights.size()) {
                return new DockNode.DockSplitNode(s.splitId(), s.orientation(), newWeights, s.children());
            }
            return node;
        });
    }

    /// Updates the persisted logical bounds of floating window {@code windowId}.
    public DockLayout updateFloatingBounds(String windowId, Rect newBounds) {
        Objects.requireNonNull(windowId, "windowId");
        Objects.requireNonNull(newBounds, "newBounds");
        var next = new ArrayList<DockFloatingWindow>(floatingWindows.size());
        boolean changed = false;
        for (var fw : floatingWindows) {
            if (fw.windowId().equals(windowId) && !fw.logicalBounds().equals(newBounds)) {
                next.add(new DockFloatingWindow(fw.windowId(), newBounds, fw.root()));
                changed = true;
            } else {
                next.add(fw);
            }
        }
        return changed ? new DockLayout(root, next) : this;
    }

    /// Applies a bottom-up transformation across root and all floating window trees.
    private DockLayout mapNode(java.util.function.UnaryOperator<DockNode> fn) {
        @Nullable DockNode nextRoot = root == null ? null : rewrite(root, fn);
        var nextFloating = new ArrayList<DockFloatingWindow>(floatingWindows.size());
        for (var fw : floatingWindows) {
            DockNode updated = rewrite(fw.root(), fn);
            nextFloating.add(updated == fw.root() ? fw : new DockFloatingWindow(fw.windowId(), fw.logicalBounds(), updated));
        }
        return new DockLayout(nextRoot, nextFloating);
    }

    /// Recursively rewrites nodes bottom-up.
    private static DockNode rewrite(DockNode node, java.util.function.UnaryOperator<DockNode> fn) {
        DockNode current = node;
        if (node instanceof DockNode.DockSplitNode s) {
            var nextChildren = new ArrayList<DockNode>(s.children().size());
            boolean changed = false;
            for (var child : s.children()) {
                var updated = rewrite(child, fn);
                nextChildren.add(updated);
                if (updated != child) changed = true;
            }
            if (changed) current = new DockNode.DockSplitNode(s.splitId(), s.orientation(), s.weights(), nextChildren);
        }
        return fn.apply(current);
    }

    /// Inserts {@code panelId} relative to {@code targetGroupId}.
    private static DockNode insertIntoNode(DockNode node, String panelId, String targetGroupId, DockZone zone, boolean[] inserted) {
        if (inserted[0]) return node;
        if (node instanceof DockNode.DockTabGroupNode g) {
            if (!g.groupId().equals(targetGroupId)) return g;
            inserted[0] = true;
            if (zone == DockZone.CENTER) {
                var nextIds = new ArrayList<>(g.panelIds());
                nextIds.add(panelId);
                return new DockNode.DockTabGroupNode(g.groupId(), nextIds, panelId);
            }
            var newGroup = new DockNode.DockTabGroupNode(nextId("group"), List.of(panelId), panelId);
            var orientation = (zone == DockZone.LEFT || zone == DockZone.RIGHT)
                    ? SplitOrientation.HORIZONTAL : SplitOrientation.VERTICAL;
            var children = (zone == DockZone.LEFT || zone == DockZone.TOP)
                    ? List.<DockNode>of(newGroup, g) : List.<DockNode>of(g, newGroup);
            return new DockNode.DockSplitNode(nextId("split"), orientation, List.of(0.5f, 0.5f), children);
        }
        var s = (DockNode.DockSplitNode) node;
        var nextChildren = new ArrayList<DockNode>(s.children().size());
        boolean changed = false;
        for (var child : s.children()) {
            var updated = insertIntoNode(child, panelId, targetGroupId, zone, inserted);
            nextChildren.add(updated);
            if (updated != child) changed = true;
        }
        return changed ? new DockNode.DockSplitNode(s.splitId(), s.orientation(), s.weights(), nextChildren) : s;
    }

    /// Removes {@code panelId} from {@code node}, collapsing empty groups and single-child splits.
    private static @Nullable DockNode removeFromNode(DockNode node, String panelId) {
        if (node instanceof DockNode.DockTabGroupNode g) {
            if (!g.panelIds().contains(panelId)) return g;
            var nextIds = new ArrayList<>(g.panelIds());
            nextIds.remove(panelId);
            if (nextIds.isEmpty()) return null;
            String nextActive = g.activePanelId().equals(panelId) ? nextIds.getFirst() : g.activePanelId();
            return new DockNode.DockTabGroupNode(g.groupId(), nextIds, nextActive);
        }
        var s = (DockNode.DockSplitNode) node;
        var nextChildren = new ArrayList<DockNode>(s.children().size());
        var nextWeights = new ArrayList<Float>(s.weights().size());
        boolean changed = false;
        for (int i = 0; i < s.children().size(); i++) {
            var child = s.children().get(i);
            var updated = removeFromNode(child, panelId);
            if (updated == null) {
                changed = true;
            } else {
                nextChildren.add(updated);
                nextWeights.add(s.weights().get(i));
                if (updated != child) changed = true;
            }
        }
        if (nextChildren.isEmpty()) return null;
        if (nextChildren.size() == 1) return nextChildren.getFirst();
        return changed ? new DockNode.DockSplitNode(s.splitId(), s.orientation(), nextWeights, nextChildren) : s;
    }

    /// Finds the group ID containing {@code panelId}.
    private static @Nullable String findGroup(DockNode node, String panelId) {
        if (node instanceof DockNode.DockTabGroupNode g) {
            return g.panelIds().contains(panelId) ? g.groupId() : null;
        }
        for (var child : ((DockNode.DockSplitNode) node).children()) {
            String found = findGroup(child, panelId);
            if (found != null) return found;
        }
        return null;
    }

    /// Collects panel IDs recursively, optionally asserting uniqueness.
    private static void collectPanelIds(DockNode node, Set<String> out, boolean rejectDuplicates) {
        if (node instanceof DockNode.DockTabGroupNode g) {
            for (String id : g.panelIds()) {
                if (!out.add(id) && rejectDuplicates) {
                    throw new IllegalArgumentException("Duplicate panelId in DockLayout: " + id);
                }
            }
        } else {
            for (var child : ((DockNode.DockSplitNode) node).children()) {
                collectPanelIds(child, out, rejectDuplicates);
            }
        }
    }
}
