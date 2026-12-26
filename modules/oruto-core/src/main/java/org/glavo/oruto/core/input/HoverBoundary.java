package org.glavo.oruto.core.input;

import org.jetbrains.annotations.*;
/// Observes pointer transitions across a whole subtree.
@NotNullByDefault
@SuppressWarnings("exports")
public interface HoverBoundary {
    /// Called only when entering or leaving the subtree.
    void onHoverWithin(boolean hovered);
}
