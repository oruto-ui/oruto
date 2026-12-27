package org.glavo.oruto.platform.swing;

import org.glavo.oruto.app.AppContext;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.platform.swing.internal.SwingEventLoop;
import org.glavo.oruto.platform.swing.internal.SwingSurface;
import java.awt.Graphics;
import java.awt.im.InputMethodRequests;
import java.util.function.Function;
import javax.swing.JComponent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A Swing component backed by an Oruto surface. Removing it from a container only suspends
/// presentation. Call [#dispose()] on the EDT when it will no longer be reused.
@NotNullByDefault
@SuppressWarnings({"exports", "serial"})
public final class OrutoPanel extends JComponent implements AutoCloseable {
    /// Swing presentation and input endpoint.
    private final SwingSurface surface;
    /// Application-managed window when mounted through the embedding facade.
    private @Nullable ManagedWindow window;
    /// Shared application state.
    private @Nullable AppContext context;
    /// Private context for the standalone factory only.
    private @Nullable OrutoSwingContext owned;

    /// Creates an opaque component whose traversal keys belong to Oruto.
    OrutoPanel(SwingSurface surface) {
        this.surface = surface;
        setOpaque(true);
        setFocusTraversalKeysEnabled(false);
    }

    /// Mounts a single panel with an independently owned application lifetime.
    public static OrutoPanel standalone(AppLaunchConfig config, Function<AppContext, Widget> rootBuilder) {
        var context = OrutoSwingContext.create(config);
        try {
            var panel = context.createPanel(rootBuilder);
            panel.owned = context;
            return panel;
        } catch (RuntimeException | Error failure) {
            try (context) { throw failure; }
        }
    }

    /// Binds this component after successful window adoption.
    void bind(ManagedWindow window, AppContext context) {
        this.window = window;
        this.context = context;
    }

    /// Returns the window managed by the embedding facade.
    public ManagedWindow managedWindow() {
        if (window == null) throw new IllegalStateException("Panel has no managed window");
        return window;
    }

    /// Returns the context associated by the embedding facade.
    public AppContext context() {
        if (context == null) throw new IllegalStateException("Panel has no application context");
        return context;
    }

    /// Positions the native candidate window at the Oruto insertion caret.
    @Override public InputMethodRequests getInputMethodRequests() { return surface.ime(); }

    /// Synchronizes the logical viewport and draws the latest completed image.
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        surface.paint(graphics);
    }

    /// Permanently retires this panel and any privately owned context.
    public void dispose() { close(); }

    /// Shared application contexts and sibling panels remain live.
    @Override public void close() {
        SwingEventLoop.check();
        if (owned != null) owned.close();
        else if (window != null) window.close();
        else surface.close();
    }
}
