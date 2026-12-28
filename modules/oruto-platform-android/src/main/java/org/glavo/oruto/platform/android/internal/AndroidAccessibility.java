package org.glavo.oruto.platform.android.internal;

import java.util.List;
import org.glavo.oruto.platform.android.AccessibilityUpdate;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.a11y.AccessibilityBridgeHandler;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Forwards accessibility tree invalidations to [AndroidHostBridge] without allocating when detached.
@NotNullByDefault
public final class AndroidAccessibility implements AccessibilityCapability {
    /// Outgoing accessibility bridge.
    private final AndroidHostBridge bridge;
    /// Active semantic source supplied by `WindowHostSession`.
    private @Nullable AccessibilityBridgeHandler handler;

    /// Creates an accessibility adapter backed by [bridge].
    public AndroidAccessibility(AndroidHostBridge bridge) {
        this.bridge = bridge;
    }

    /// Installs or clears the semantic tree handler.
    @Override
    public void setHandler(@Nullable AccessibilityBridgeHandler next) {
        handler = next;
    }

    /// Returns the active semantic handler for Android queries, or null when detached.
    public @Nullable AccessibilityBridgeHandler handler() {
        return handler;
    }

    /// Activates semantic tree projection when TalkBack or another client attaches.
    public void onClientAttached() {
        if (handler != null) handler.onClientAttached();
    }

    /// Stops semantic tree projection when accessibility clients detach.
    public void onClientDetached() {
        if (handler != null) handler.onClientDetached();
    }

    /// Publishes an incremental accessibility update to the Android bridge.
    @Override
    public void notifyTreeUpdated(long commitVersion, @Unmodifiable List<Long> changedIds, @Nullable Long focusedNodeId) {
        bridge.updateAccessibilityTree(new AccessibilityUpdate(commitVersion, changedIds, focusedNodeId));
    }
}
