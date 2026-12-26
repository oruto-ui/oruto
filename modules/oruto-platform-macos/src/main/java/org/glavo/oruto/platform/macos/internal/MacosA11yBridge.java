package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.a11y.*;
import java.util.List;

/// A semantic projection exists only after an accessibility query.
@NotNullByDefault
public final class MacosA11yBridge implements AccessibilityCapability, AutoCloseable {
    /// Mounted handler, independent of native demand.
    private @Nullable AccessibilityBridgeHandler handler;
    /// Active projection subscription.
    private boolean active;
    /// Platform notification hook.
    private final Runnable changed;
    /// Installs the event sink without attaching.
    public MacosA11yBridge(Runnable changed) { this.changed = changed; }
    /// Detaches the prior handler.
    @Override public void setHandler(@Nullable AccessibilityBridgeHandler next) {
        if (handler == next) return;
        @Nullable var previous = handler;
        handler = next;
        boolean detach = active;
        active = false;
        if (detach && previous != null) previous.onClientDetached();
    }
    /// Called by native child or hit-test queries only.
    public @Nullable AccessibilityBridgeHandler query() {
        if (!active && handler != null) { active = true; handler.onClientAttached(); }
        return handler;
    }
    /// Resolves an indexed item, including unrealized rows.
    public @Nullable A11yNodeSnapshot child(long id, int index) {
        if (!active || handler == null || index < 0) return null;
        @Nullable var item = handler.virtualItem(id,index);
        if (item != null) return item;
        @Nullable var node = handler.node(id);
        if (node != null && index < node.childIds().size()) return handler.node(node.childIds().get(index));
        return handler.realizeVirtualItem(id,index) ? handler.virtualItem(id,index) : null;
    }
    /// Reports tree updates only to active clients.
    @Override public void notifyTreeUpdated(long version, @Unmodifiable List<Long> ids, @Nullable Long focus) {
        if (active) changed.run();
    }
    /// Drops the projection subscription.
    @Override public void close() { setHandler(null); }
}
