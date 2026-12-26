package org.glavo.oruto.spi.a11y;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// UI-thread view of the current published semantic tree.
@SuppressWarnings("exports")
@NotNullByDefault
public interface AccessibilityBridgeHandler {
    /// Starts projection on first demand.
    void onClientAttached();

    /// Releases the subscription.
    void onClientDetached();

    /// Returns the current root if published.
    @Nullable A11yNodeSnapshot root();

    /// Resolves a live node.
    @Nullable A11yNodeSnapshot node(long id);

    /// Looks up the topmost accessible target.
    @Nullable A11yNodeSnapshot hitTest(float logicalX, float logicalY);

    /// Returns the focus owner if any.
    @Nullable Long focusedNodeId();

    /// Invokes the primary action.
    boolean invokeDefaultAction(long nodeId);

    /// Requests keyboard focus.
    boolean setFocus(long nodeId);

    /// Replaces editable text.
    boolean setTextValue(long nodeId, String text);

    /// Adjusts a numeric control.
    boolean setNumericValue(long nodeId, double value);

    /// Brings an indexed item into view.
    boolean realizeVirtualItem(long listNodeId, int index);

    /// Resolves an already realized item by its logical index.
    default @Nullable A11yNodeSnapshot virtualItem(long listNodeId, int index) {
        return null;
    }
}
