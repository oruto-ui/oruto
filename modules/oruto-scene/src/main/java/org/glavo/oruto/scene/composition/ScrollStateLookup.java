package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// Zero-allocation lookup mapping a {@link org.glavo.oruto.scene.tree.ScrollNode} ID and channel to its live value.
@FunctionalInterface
@NotNullByDefault
public interface ScrollStateLookup {
    /// Lookup returning `0f` for every scroll node.
    ScrollStateLookup EMPTY = (id, field) -> 0f;

    /// Returns the live scroll offset for {@code scrollNodeId}, or `0f` when absent.
    float get(long scrollNodeId, ScrollSourceField field);
}
