package org.glavo.oruto.widgets.docking;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.widgets.SplitOrientation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable node in a docking layout tree.
@NotNullByDefault
public sealed interface DockNode permits DockNode.DockTabGroupNode, DockNode.DockSplitNode {
    /// Leaf group displaying one or more tabbed panels.
    @NotNullByDefault
    record DockTabGroupNode(
            String groupId,
            @Unmodifiable List<String> panelIds,
            String activePanelId) implements DockNode {
        /// Validates non-empty unique panel IDs and an active member.
        public DockTabGroupNode {
            Objects.requireNonNull(groupId, "groupId");
            panelIds = List.copyOf(Objects.requireNonNull(panelIds, "panelIds"));
            Objects.requireNonNull(activePanelId, "activePanelId");
            if (panelIds.isEmpty()) throw new IllegalArgumentException("DockTabGroupNode requires at least one panel");
            var seen = new HashSet<String>(panelIds.size());
            for (String id : panelIds) {
                if (!seen.add(Objects.requireNonNull(id, "panelId"))) {
                    throw new IllegalArgumentException("Duplicate panelId in group " + groupId + ": " + id);
                }
            }
            if (!seen.contains(activePanelId)) {
                throw new IllegalArgumentException("activePanelId not in group: " + activePanelId);
            }
        }
    }

    /// Branch splitting two or more child nodes with normalized positive weights summing to 1.
    @NotNullByDefault
    record DockSplitNode(
            String splitId,
            SplitOrientation orientation,
            @Unmodifiable List<Float> weights,
            @Unmodifiable List<DockNode> children) implements DockNode {
        /// Validates child count, weight alignment, positivity, and normalizes weights to sum to `1.0f`.
        public DockSplitNode {
            Objects.requireNonNull(splitId, "splitId");
            Objects.requireNonNull(orientation, "orientation");
            Objects.requireNonNull(weights, "weights");
            children = List.copyOf(Objects.requireNonNull(children, "children"));
            if (children.size() < 2) throw new IllegalArgumentException("DockSplitNode requires >= 2 children");
            if (weights.size() != children.size()) {
                throw new IllegalArgumentException("weights.size() != children.size()");
            }
            double sum = 0.0;
            for (float w : weights) {
                if (!Float.isFinite(w) || w <= 0f) {
                    throw new IllegalArgumentException("Split weights must be positive and finite: " + w);
                }
                sum += w;
            }
            var normalized = new Float[weights.size()];
            float running = 0f;
            for (int i = 0; i < weights.size() - 1; i++) {
                float n = (float) (weights.get(i) / sum);
                normalized[i] = n;
                running += n;
            }
            normalized[normalized.length - 1] = Math.max(0.0001f, 1.0f - running);
            weights = List.of(normalized);
        }
    }
}
