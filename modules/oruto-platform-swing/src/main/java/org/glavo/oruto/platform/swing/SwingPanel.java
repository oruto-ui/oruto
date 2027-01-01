package org.glavo.oruto.platform.swing;

import java.awt.Graphics;
import java.awt.im.InputMethodRequests;
import javax.swing.JComponent;
import org.glavo.oruto.platform.swing.internal.SwingEventLoop;
import org.glavo.oruto.platform.swing.internal.SwingSurface;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure Swing component backed by an Oruto {@link SwingSurface} with no {@code oruto-app} dependency.
@NotNullByDefault
@SuppressWarnings("serial")
public final class SwingPanel extends JComponent implements AutoCloseable {
    /// Swing presentation and input endpoint.
    private final SwingSurface surface;

    /// Creates an opaque component whose traversal keys belong to Oruto.
    SwingPanel(SwingSurface surface) {
        this.surface = surface;
        setOpaque(true);
        setFocusTraversalKeysEnabled(false);
    }

    /// Positions the native candidate window at the Oruto insertion caret.
    @Override public InputMethodRequests getInputMethodRequests() { return surface.ime(); }

    /// Synchronizes the logical viewport and draws the latest completed image.
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        surface.paint(graphics);
    }

    /// Releases the backing Swing surface on the EDT.
    @Override public void close() {
        SwingEventLoop.check();
        surface.close();
    }
}
