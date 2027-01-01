package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.swing.OrutoPanel;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.surface.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javax.swing.SwingUtilities;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Common panel and popup scheduling, input and retained presentation.
@NotNullByDefault
public abstract class SwingSurface implements Surface, CursorCapability, DropTargetCapability {
    /// Owning event queue.
    final SwingEventLoop loop;
    /// Allocates components for this surface family.
    final Function<SwingSurface, OrutoPanel> panels;
    /// Unique surface identifier.
    private final long id;
    /// Swing peer for this view.
    private final OrutoPanel panel;
    /// Presentation buffer pair or direct EDT image.
    private final SwingPixelStore pixels = new SwingPixelStore(this::repaint);
    /// Native composition connection.
    private final SwingIME ime;
    /// Component event subscriptions.
    private final SwingInputMapper input;
    /// Coalesces UI requests from all producers.
    /// Shared frame-pacing wakeup coordinator.
    private final PacedWakeupController pacingController = new PacedWakeupController();
    /// Current logical and device-pixel dimensions.
    private volatile SurfaceMetrics metrics;
    /// Availability visible to asynchronous producers.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Attached Oruto session.
    private @Nullable SurfaceEventListener listener;
    /// Cancels a pending capped paint.
    private @Nullable Runnable cancelPaint;
    /// Earliest next paced repaint.
    private long nextPaint;
    /// A resize event can precede the Swing paint that needs the new backing extent.
    private boolean resizePending;
    /// Avoids scheduling a redundant repaint during synchronous drawing.
    private boolean painting;
    /// Offscreen components remain usable until first attached to a native peer.
    private boolean attached;
    /// Current top-level ancestor, if displayable.
    private @Nullable Window ancestor;
    /// Pauses presentation when the containing frame is minimized.
    private final WindowStateListener windowState = event -> visibility();
    /// Tracks attachment and visibility across reparenting.
    private final HierarchyListener hierarchy = event -> {
        if ((event.getChangeFlags() & (HierarchyEvent.SHOWING_CHANGED | HierarchyEvent.DISPLAYABILITY_CHANGED
                | HierarchyEvent.PARENT_CHANGED)) != 0) visibility();
    };
    /// Detects per-monitor scale changes outside a paint callback.
    private final PropertyChangeListener graphics = event -> resize();
    /// Keeps logical dimensions current between paint callbacks.
    private final ComponentAdapter component = new ComponentAdapter() {
        /// Refreshes layout during interactive resizing.
        @Override public void componentResized(ComponentEvent event) { resize(); }
        /// Resumes an explicitly shown component.
        @Override public void componentShown(ComponentEvent event) { visibility(); }
        /// Stops visual work for a hidden component.
        @Override public void componentHidden(ComponentEvent event) { visibility(); }
    };

    /// Installs a focusable panel or non-activating popup canvas.
    SwingSurface(SwingEventLoop loop, long id, Size size, Function<SwingSurface, OrutoPanel> panels, boolean focusable) {
        this.loop = loop;
        this.id = id;
        this.panels = panels;
        metrics = dimensions(size, 1);
        panel = panels.apply(this);
        ime = new SwingIME(panel);
        panel.setFocusable(focusable);
        panel.enableInputMethods(true);
        panel.setPreferredSize(new Dimension(Math.round(size.width()), Math.round(size.height())));
        panel.setSize(panel.getPreferredSize());
        input = new SwingInputMapper(this);
        panel.addInputMethodListener(ime);
        panel.addComponentListener(component);
        panel.addHierarchyListener(hierarchy);
        panel.addPropertyChangeListener("graphicsConfiguration", graphics);
        refreshDisplayInterval();
    }

    /// Embedded Swing component.
    public final OrutoPanel panel() { return panel; }
    /// Whether primary presses may take keyboard focus.
    final boolean focusable() { return panel.isFocusable(); }
    /// Current input method connection.
    public final SwingIME ime() { return ime; }
    /// Current event sink.
    final @Nullable SurfaceEventListener listener() { return listener; }
    /// Stable identity for this mount.
    @Override public final long surfaceId() { return id; }
    /// The backing panel is never rebound.
    @Override public final long surfaceGeneration() { return 1; }
    /// Current extent and device scale.
    @Override public final SurfaceMetrics metrics() { return metrics; }
    /// Presentation availability.
    @Override public final SurfaceLifecycleState lifecycleState() { return state; }
    /// Software publication never waits for the EDT to process an event.
    @Override public final boolean supportsIndependentPresentation() { return true; }
    /// Installs or detaches a UI writer.
    @Override public final void setEventListener(@Nullable SurfaceEventListener sink) { listener = sink; }
    /// Configures pacing for new wakeups.
    @Override public final void setFramePacing(FramePacingConfig config) { pacingController.setFramePacing(config); }
    /// Live frame interval of the active Swing monitor in nanoseconds.
    private volatile long displayIntervalNanos = 16_666_667L;

    /// Default refresh cadence for independent composition.
    @Override public final long compositionIntervalNanos() {
        return pacingController.compositionIntervalNanos(displayIntervalNanos);
    }

    /// Updates [displayIntervalNanos] from the panel's current graphics device display mode.
    private void refreshDisplayInterval() {
        @Nullable var config = panel.getGraphicsConfiguration();
        if (config == null) return;
        int rate = config.getDevice().getDisplayMode().getRefreshRate();
        displayIntervalNanos = rate > 0 ? Math.max(1_000_000L, Math.round(1_000_000_000.0 / rate)) : 16_666_667L;
    }

    /// Exposes software rendering, text composition, cursor and drop services.
    @Override public final <C> @Nullable C queryCapability(Class<C> type) {
        if (type == SoftwarePresentCapability.class) return type.cast(pixels);
        if (type == IMEInputCapability.class) return type.cast(ime);
        if (type == CursorCapability.class || type == DropTargetCapability.class) return type.cast(this);
        return null;
    }

    /// Maps physical damage outwards to whole Swing user-space pixels.
    private void repaint(IntRect area) {
        if (painting || state != SurfaceLifecycleState.ACTIVE) return;
        float scale = metrics.scaleFactor();
        int x = (int) Math.floor(area.x() / scale);
        int y = (int) Math.floor(area.y() / scale);
        panel.repaint(x, y, (int) Math.ceil(area.right() / scale) - x, (int) Math.ceil(area.bottom() / scale) - y);
    }

    /// Rounds each physical axis independently, as required by the software presenter.
    private static SurfaceMetrics dimensions(Size size, float scale) {
        return new SurfaceMetrics(size, new IntSize(Math.round(size.width() * scale),
                Math.round(size.height() * scale)), scale, Rect.EMPTY);
    }

    /// Checks the current device transform before dispatching a paint.
    final void resize() {
        if (state == SurfaceLifecycleState.CLOSED || panel.getWidth() <= 0 || panel.getHeight() <= 0) return;
        refreshDisplayInterval();
        @Nullable var config = panel.getGraphicsConfiguration();
        float scale = config == null ? 1 : (float) config.getDefaultTransform().getScaleX();
        if (metrics.logicalSize().width() == panel.getWidth() && metrics.logicalSize().height() == panel.getHeight()
                && metrics.scaleFactor() == scale) return;
        metrics = dimensions(new Size(panel.getWidth(), panel.getHeight()), scale);
        resizePending = true;
        if (listener != null) listener.onMetricsChanged(metrics);
    }

    /// Commits pending work before the blit so an inline resize never exposes the old extent.
    public final void paint(Graphics graphics) {
        if (state != SurfaceLifecycleState.ACTIVE) return;
        painting = true;
        try {
            resize();
            // A showing panel follows the host cadence except during a synchronous resize.
            if (listener != null && (resizePending || !panel.isShowing() && pacingController.isRedrawPending())) {
                resizePending = false;
                listener.onPaintRequested();
            }
            pixels.draw(graphics, panel.getWidth(), panel.getHeight());
        } finally {
            painting = false;
        }
    }

    /// Attaches a frame-state observer only while the component is displayable.
    private void visibility() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        attached |= panel.isDisplayable();
        @Nullable var window = panel.isDisplayable() ? SwingUtilities.getWindowAncestor(panel) : null;
        if (ancestor != window) {
            if (ancestor != null) ancestor.removeWindowStateListener(windowState);
            ancestor = window;
            if (ancestor != null) ancestor.addWindowStateListener(windowState);
        }
        boolean minimized = window instanceof Frame frame && (frame.getExtendedState() & Frame.ICONIFIED) != 0;
        boolean visible = panel.isVisible() && (!attached || panel.isShowing()) && !minimized;
        var next = visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
        if (state == next) return;
        state = next;
        if (!visible) {
            cancelWakeup();
            input.cancel();
        }
        if (listener != null) listener.onLifecycleChanged(next);
    }

    /// Updates the component and its presentation eligibility together.
    public final void setVisible(boolean visible) {
        panel.setVisible(visible);
        visibility();
    }

    /// Coalesces requests from UI and producer threads into one EDT opportunity.
    @Override public final void requestWakeup() {
        if (state != SurfaceLifecycleState.ACTIVE || !pacingController.requestWakeup()) return;
        loop.post(() -> {
            if (!pacingController.isRedrawPending() || cancelPaint != null) return;
            if (pacingController.framePacing().mode() != FramePacingMode.UNCAPPED && nextPaint > System.nanoTime()) {
                cancelPaint = loop.scheduleAt(nextPaint, this::dispatch);
            } else dispatch();
        });
    }

    /// Allows the listener to request another frame only if it still has work.
    private void dispatch() {
        cancelPaint = null;
        pacingController.clearPending();
        if (state != SurfaceLifecycleState.ACTIVE || listener == null) return;
        resizePending = false;
        long now = System.nanoTime();
        pacingController.markPresented(now);
        nextPaint = now + compositionIntervalNanos();
        listener.onPaintRequested();
    }

    /// Removes any pending paced frame from the shared alarm queue.
    private void cancelWakeup() {
        if (cancelPaint != null) cancelPaint.run();
        cancelPaint = null;
        pacingController.clearPending();
    }

    /// Uses a transparent custom cursor for hidden feedback on graphical desktops.
    @Override public final void setCursor(CursorShape shape) {
        if (shape == CursorShape.NONE && !GraphicsEnvironment.isHeadless()) {
            var toolkit = Toolkit.getDefaultToolkit();
            var size = toolkit.getBestCursorSize(16, 16);
            if (size.width > 0 && size.height > 0) {
                var image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
                panel.setCursor(toolkit.createCustomCursor(image, new Point(), "Hidden"));
                return;
            }
        }
        panel.setCursor(Cursor.getPredefinedCursor(SwingKeyMapper.cursor(shape)));
    }

    /// Enables native drops only on a graphical desktop.
    @Override public final void setDropHandler(@Nullable DropTargetHandler handler) {
        if (GraphicsEnvironment.isHeadless()) return;
        panel.setDropTarget(null);
        if (handler != null) new SwingDropTarget(panel, handler);
    }

    /// Removes subscriptions and releases both retained images.
    @Override public void close() {
        SwingEventLoop.check();
        if (state == SurfaceLifecycleState.CLOSED) return;
        state = SurfaceLifecycleState.CLOSED;
        cancelWakeup();
        if (ancestor != null) ancestor.removeWindowStateListener(windowState);
        ancestor = null;
        input.detach();
        panel.removeInputMethodListener(ime);
        panel.removeComponentListener(component);
        panel.removeHierarchyListener(hierarchy);
        panel.removePropertyChangeListener("graphicsConfiguration", graphics);
        panel.setDropTarget(null);
        ime.setListener(null);
        ime.setActive(false, IMEInputMode.TEXT);
        pixels.close();
        @Nullable var sink = listener;
        listener = null;
        if (sink != null) sink.onLifecycleChanged(state);
    }
}
