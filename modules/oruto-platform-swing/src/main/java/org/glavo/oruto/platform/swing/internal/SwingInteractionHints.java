package org.glavo.oruto.platform.swing.internal;

import java.awt.AWTError;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.beans.PropertyChangeListener;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tracks AWT/Swing desktop interaction properties until the owning host detaches.
@NotNullByDefault
public final class SwingInteractionHints implements InteractionHintsCapability, AutoCloseable {
    /// AWT desktop property storing multi-click interval in milliseconds.
    public static final String MULTI_CLICK_INTERVAL_PROPERTY = "awt.multiClickInterval";
    /// AWT desktop property storing drag motion threshold in pixels.
    public static final String DRAG_THRESHOLD_PROPERTY = "DnD.gestureMotionThreshold";

    /// Last published interaction hints snapshot.
    private InteractionHints current = detect();
    /// Active session observer.
    private @Nullable Consumer<InteractionHints> listener;
    /// Rejects queued updates after host closure.
    private boolean closed;
    /// Shared listener registered on the AWT toolkit, if available.
    private final @Nullable Toolkit toolkit;
    /// Observes relevant desktop property changes without polling.
    private final PropertyChangeListener changes = event -> {
        if (EventQueue.isDispatchThread()) set(detect());
        else EventQueue.invokeLater(() -> set(detect()));
    };

    /// Begins observing toolkit interaction properties when running with a non-headless toolkit.
    public SwingInteractionHints() {
        @Nullable Toolkit resolved = null;
        if (!GraphicsEnvironment.isHeadless()) {
            try {
                resolved = Toolkit.getDefaultToolkit();
                resolved.addPropertyChangeListener(MULTI_CLICK_INTERVAL_PROPERTY, changes);
                resolved.addPropertyChangeListener(DRAG_THRESHOLD_PROPERTY, changes);
            } catch (HeadlessException | AWTError ignored) {
                resolved = null;
            }
        }
        toolkit = resolved;
    }

    /// Maps raw AWT desktop property values into a normalized {@link InteractionHints} snapshot.
    public static InteractionHints mapDesktopProperties(@Nullable Object multiClickInterval,
                                                        @Nullable Object dragThreshold) {
        InteractionHints result = InteractionHints.DEFAULT;
        if (multiClickInterval instanceof Number number && number.intValue() > 0) {
            result = result.withDoubleClickInterval(
                    InteractionHints.clampDoubleClickInterval(Duration.ofMillis(number.intValue())));
        }
        if (dragThreshold instanceof Number number) {
            float value = number.floatValue();
            if (Float.isFinite(value) && value >= 0f) {
                result = result.withMouseDragDistanceDp(value);
            }
        }
        return result;
    }

    /// Reads current AWT desktop properties, falling back cleanly under headless environments.
    private static InteractionHints detect() {
        if (GraphicsEnvironment.isHeadless()) return InteractionHints.DEFAULT;
        try {
            Toolkit tk = Toolkit.getDefaultToolkit();
            return mapDesktopProperties(
                    tk.getDesktopProperty(MULTI_CLICK_INTERVAL_PROPERTY),
                    tk.getDesktopProperty(DRAG_THRESHOLD_PROPERTY));
        } catch (HeadlessException | AWTError ignored) {
            return InteractionHints.DEFAULT;
        }
    }

    /// Applies an explicit host snapshot.
    public void set(InteractionHints next) {
        SwingEventLoop.check();
        if (closed || current.equals(next)) return;
        current = Objects.requireNonNull(next);
        if (listener != null) listener.accept(next);
    }

    /// Returns the latest observed interaction hints.
    @Override
    public InteractionHints currentHints() {
        return current;
    }

    /// Replaces or clears the session observer.
    @Override
    public void setListener(@Nullable Consumer<InteractionHints> listener) {
        this.listener = listener;
    }

    /// Detaches all AWT desktop property listeners.
    @Override
    public void close() {
        closed = true;
        if (toolkit != null) {
            toolkit.removePropertyChangeListener(MULTI_CLICK_INTERVAL_PROPERTY, changes);
            toolkit.removePropertyChangeListener(DRAG_THRESHOLD_PROPERTY, changes);
        }
        listener = null;
    }
}
