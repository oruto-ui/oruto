package org.glavo.oruto.core;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// A captured generation for delayed UI callbacks.
@SuppressWarnings("exports")
@NotNullByDefault
public final class MountGuard {
    /// Node whose lifetime was captured.
    private final Widget widget;
    /// Generation at capture time.
    private final MountId id;

    /// Captures the active binding.
    public MountGuard(Widget widget) {
        if (!widget.isMounted()) throw new IllegalStateException("No live mount");
        this.widget = widget;
        id = widget.mountId();
    }

    /// Captured identity.
    public MountId mountId() {
        return id;
    }

    /// False after disposal, including reuse of the same widget.
    public boolean isAlive() {
        return widget.isMounted() && widget.mountId().equals(id);
    }
}
