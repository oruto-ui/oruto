package org.glavo.oruto.app.swing;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.FocusEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.im.InputMethodRequests;
import java.util.function.Function;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import org.glavo.oruto.app.AppContext;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.platform.swing.SwingPanel;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A Swing component backed by an Oruto application window. Removing it from a container only suspends
/// presentation. Call [#dispose()] on the EDT when it will no longer be reused.
@NotNullByDefault
@SuppressWarnings("serial")
public final class OrutoPanel extends JComponent implements AutoCloseable {
    /// Underlying pure Swing surface component from {@code oruto-platform-swing}.
    private final SwingPanel peer;
    /// Application-managed window when mounted through the embedding facade.
    private @Nullable ManagedWindow window;
    /// Shared application state.
    private @Nullable AppContext context;
    /// Private context for the standalone factory only.
    private @Nullable OrutoSwingContext owned;

    /// Wraps {@code peer} so lifecycle ownership stays in {@code oruto-app-swing}.
    OrutoPanel(SwingPanel peer) {
        this.peer = peer;
        setOpaque(true);
        setFocusTraversalKeysEnabled(false);
        enableEvents(AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.MOUSE_WHEEL_EVENT_MASK
                | AWTEvent.KEY_EVENT_MASK | AWTEvent.FOCUS_EVENT_MASK | AWTEvent.INPUT_METHOD_EVENT_MASK);
        setLayout(new BorderLayout());
        add(peer, BorderLayout.CENTER);
        setPreferredSize(peer.getPreferredSize());
        setSize(peer.getSize());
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

    /// Returns the wrapped pure {@link SwingPanel} peer.
    public SwingPanel peer() {
        return peer;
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
    @Override public InputMethodRequests getInputMethodRequests() { return peer.getInputMethodRequests(); }

    /// Delegates size changes cleanly to the wrapped peer.
    @Override public Dimension getPreferredSize() { return peer.getPreferredSize(); }

    /// Keeps the wrapped peer sized synchronously so offscreen resizes reflect immediately on paint.
    @Override public void setBounds(int x, int y, int width, int height) {
        super.setBounds(x, y, width, height);
        peer.setBounds(0, 0, width, height);
    }

    /// Ensures visibility changes reach the wrapped peer immediately even before container realization.
    @Override public void setVisible(boolean visible) {
        super.setVisible(visible);
        peer.setVisible(visible);
    }

    /// Forwards synthetic events dispatched directly onto this facade to the underlying surface peer.
    @Override protected void processEvent(AWTEvent event) {
        if (event.getSource() == this) {
            if (event instanceof MouseEvent mouseEvent) {
                peer.dispatchEvent(SwingUtilities.convertMouseEvent(this, mouseEvent, peer));
                return;
            }
            if (event instanceof KeyEvent keyEvent) {
                peer.dispatchEvent(new KeyEvent(peer, keyEvent.getID(), keyEvent.getWhen(),
                        keyEvent.getModifiersEx(), keyEvent.getKeyCode(), keyEvent.getKeyChar(),
                        keyEvent.getKeyLocation()));
                return;
            }
            if (event instanceof FocusEvent focusEvent) {
                peer.dispatchEvent(new FocusEvent(peer, focusEvent.getID(), focusEvent.isTemporary(),
                        focusEvent.getOppositeComponent(), focusEvent.getCause()));
                return;
            }
            if (event instanceof InputMethodEvent imeEvent) {
                peer.dispatchEvent(new InputMethodEvent(peer, imeEvent.getID(), imeEvent.getWhen(),
                        imeEvent.getText(), imeEvent.getCommittedCharacterCount(), imeEvent.getCaret(),
                        imeEvent.getVisiblePosition()));
                return;
            }
        }
        super.processEvent(event);
    }

    /// Permanently retires this panel and any privately owned context.
    public void dispose() { close(); }

    /// Shared application contexts and sibling panels remain live.
    @Override public void close() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Must be called on the Swing Event Dispatch Thread");
        }
        if (owned != null) owned.close();
        else if (window != null) window.close();
        else peer.close();
    }
}
