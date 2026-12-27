package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.swing.OrutoPanel;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.*;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.NotNullByDefault;

/// A managed window embedded in a Swing component hierarchy.
@NotNullByDefault
public final class SwingWindowSurface extends SwingSurface implements WindowSurface {
    /// Allocator shared by all panels on this host.
    private final LongSupplier ids;
    /// Removes this surface from host tracking.
    private final Consumer<SwingWindowSurface> detach;
    /// Child presentations retired with this panel.
    final Set<SwingPopupSurface> children = new LinkedHashSet<>();

    /// Creates an offscreen-ready panel with the descriptor's preferred size.
    public SwingWindowSurface(SwingEventLoop loop, LongSupplier ids, WindowDescriptor descriptor,
                              Function<SwingSurface, OrutoPanel> panels, Consumer<SwingWindowSurface> detach) {
        super(loop, ids.getAsLong(), descriptor.initialLogicalSize(), panels, true);
        this.ids = ids;
        this.detach = detach;
        setTitle(descriptor.title());
    }

    /// Names the component without changing the enclosing application's frame title.
    @Override public void setTitle(String title) { panel().setName(title); }

    /// Opens a non-activating child or an offscreen canvas when no display is available.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
        SwingEventLoop.check();
        if (lifecycleState() == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Panel closed");
        var popup = new SwingPopupSurface(this, ids.getAsLong(), anchor, logicalSize);
        children.add(popup);
        return popup;
    }

    /// Retires anchored children before releasing the component.
    @Override public void close() {
        SwingEventLoop.check();
        if (lifecycleState() == SurfaceLifecycleState.CLOSED) return;
        detach.accept(this);
        try {
            for (var popup : List.copyOf(children)) popup.close();
        } finally {
            super.close();
        }
    }
}
