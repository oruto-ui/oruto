package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import java.awt.EventQueue;
import java.beans.PropertyChangeListener;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.UIManager;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tracks Swing look-and-feel changes until the owning host detaches.
@NotNullByDefault
public final class SwingAppearance implements SystemAppearanceCapability, AutoCloseable {
    /// Last published settings.
    private SystemAppearance current = detect();
    /// Session observer.
    private @Nullable Consumer<SystemAppearance> listener;
    /// Rejects a queued notification after disposal.
    private boolean closed;
    /// Swing exposes one global property listener list.
    private final PropertyChangeListener changes = event -> {
        if ("lookAndFeel".equals(event.getPropertyName())) {
            if (EventQueue.isDispatchThread()) set(detect());
            else EventQueue.invokeLater(() -> set(detect()));
        }
    };

    /// Begins observing the current look and feel.
    public SwingAppearance() { UIManager.addPropertyChangeListener(changes); }

    /// Infers the color scheme from the panel background.
    private static SystemAppearance detect() {
        @Nullable var color = UIManager.getColor("Panel.background");
        boolean dark = color != null && .2126 * color.getRed() + .7152 * color.getGreen() + .0722 * color.getBlue() < 127.5;
        return new SystemAppearance(dark ? ColorScheme.DARK : ColorScheme.LIGHT, false, false, null, 1.0f, true, false);
    }

    /// Applies an explicit host snapshot.
    public void set(SystemAppearance next) {
        SwingEventLoop.check();
        if (closed || current.equals(next)) return;
        current = Objects.requireNonNull(next);
        if (listener != null) listener.accept(next);
    }

    /// Current look and feel or host override.
    @Override public SystemAppearance currentAppearance() { return current; }

    /// Replaces the application observer.
    @Override public void setListener(@Nullable Consumer<SystemAppearance> listener) { this.listener = listener; }

    /// Detaches the global observer.
    @Override public void close() {
        closed = true;
        UIManager.removePropertyChangeListener(changes);
        listener = null;
    }
}
