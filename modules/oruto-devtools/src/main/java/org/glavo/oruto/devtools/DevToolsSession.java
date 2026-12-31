package org.glavo.oruto.devtools;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.devtools.reload.HotReloadCoordinator;
import org.glavo.oruto.devtools.ui.*;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.text.*;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.*;

/// One inspector per UI runtime. Attach before mounting and close on the UI thread.
@NotNullByDefault
public final class DevToolsSession implements AutoCloseable {
    /// Runtime detached on close.
    private @Nullable UIRuntime ui;
    /// Factory retained until close.
    private @Nullable Supplier<Widget> factory;
    /// Rendering adapter.
    private final DevToolsPresenter presenter;
    /// Startup preferences.
    private final DevToolsConfig config;
    /// Workspace settings.
    private final DevToolsState state = new DevToolsState();
    /// Shared bounded history.
    private final DevToolsTelemetry telemetry = new DevToolsTelemetry();
    /// Animation time mapping.
    private final DevToolsClock clock = new DevToolsClock();
    /// Root and app lifetime.
    private @Nullable Dock dock;
    /// Input generation under the pointer.
    private @Nullable MountId hover;
    /// Scoped publication subscription.
    private @Nullable AutoCloseable observer;
    /// Last application projection, independent of inspector-only paints.
    private @Nullable SceneNode previous;
    /// Host lifecycle test.
    private @Nullable Runnable hibernate;
    /// Simulator direction.
    private @Nullable TextDirection direction;
    /// Simulator block axis.
    private @Nullable WritingMode writing;
    /// Optional accessibility overrides.
    private @Nullable Boolean contrast, reduced;

    /// Installs shortcuts without subscribing to publications.
    private DevToolsSession(UIRuntime ui, SurfacePresenter base, Supplier<Widget> factory, DevToolsConfig config) {
        this.ui = ui;
        this.factory = factory;
        this.config = config;
        presenter = new DevToolsPresenter(base, telemetry);
        presenter.enabled(false);
        var controller = new DevToolsController(this);
            ui.inputDispatcher().setKeyFilter(controller::key);
            ui.inputDispatcher().setPointerFilter(controller::pointer);
    }

    /// Defers construction until the host asks for the root.
    public static DevToolsSession attach(UIRuntime ui, SurfacePresenter base, Supplier<Widget> factory) {
        return attach(ui, base, factory, DevToolsConfig.DEFAULT);
    }

    /// Attaches with custom startup settings.
    public static DevToolsSession attach(UIRuntime ui, SurfacePresenter base, Supplier<Widget> factory, DevToolsConfig config) {
        return new DevToolsSession(ui, base, factory, config);
    }

    /// A static root supports inspection without replacement.
    public static DevToolsSession attach(UIRuntime ui, SurfacePresenter base, Widget root) {
        return attach(ui, base, () -> root);
    }

    /// Checks session lifetime.
    UIRuntime runtime() { return Objects.requireNonNull(ui, "Closed inspector"); }

    /// Creates the application once and wraps it in the dock.
    private Dock host() {
        if (dock == null) {
            dock = new Dock(Objects.requireNonNull(factory));
            if (config.open()) setOpen(true);
        }
        return dock;
    }

    /// Widget supplied to the host session.
    public Widget rootWidget() { return host(); }
    /// Current live application, excluding the drawer.
    public Widget appRoot() { return host().slot.children().getFirst(); }
    /// Rendering adapter supplied to the host session.
    public DevToolsPresenter presenter() { return presenter; }
    /// Reactive settings.
    public DevToolsState state() { return state; }
    /// Bounded diagnostics.
    public DevToolsTelemetry telemetry() { return telemetry; }
    /// Reload and asset subscriptions.
    public HotReloadCoordinator reload() { return host().reload; }
    /// Unscaled host time.
    public long nowNanos() { return clock.nowNanos(); }
    /// Last projected scale.
    public float scaleFactor() {
        @Nullable var scene = runtime().lastScene();
        return scene == null ? 1 : scene.scaleFactor();
    }

    /// Drawer visibility.
    public boolean isOpen() { return state.open.peek(); }
    /// Inverts visibility.
    public void toggle() { setOpen(!isOpen()); }

    /// Attaches diagnostic hooks only while inspection is active.
    public void setOpen(boolean open) {
        var root = host();
        if (open == isOpen()) return;
        state.open.set(open);
        presenter.enabled(open);
        if (open) {
            runtime().setFrameClock(clock);
            runtime().setCommitListener(this::commit);
            observer = ReactiveContext.installObserver(telemetry::publish);
            root.drawer = new DevToolsDrawerWidget(this);
            root.slot.repaintBoundary(true);
            root.children(root.slot, root.overlay, root.drawer);
        } else {
            detach();
            root.children(root.slot);
            root.drawer = null;
            root.slot.repaintBoundary(false);
            direction = null;
            writing = null;
            contrast = reduced = null;
            apply();
            clock.reset();
            runtime().setFrameClock(null);
            setSimulatedDelayMillis(0);
            state.picker.set(false);
            state.hud.set(false);
            state.overdraw.set(false);
            state.layerBounds.set(false);
            setDirtyFlashEnabled(false);
            hover = null;
        }
    }

    /// Removes the observer even when the runtime was already unmounted.
    private void detach() {
        if (!runtime().isClosed()) runtime().setCommitListener(null);
        previous = null;
        if (observer != null) {
            try { observer.close(); }
            catch (Exception e) { throw new IllegalStateException(e); }
            observer = null;
        }
    }

    /// Number of mounted application nodes only.
    private static int count(Widget node) {
        int total = 1;
        for (var child : node.children()) total += count(child);
        return total;
    }

    /// Overlay-only commits must not generate their own flash stream.
    private void commit(CommitSnapshot snapshot, long elapsed) {
        var slot = host().slot;
        if (!slot.isMounted()) return;
        @Nullable var node = runtime().sceneProjector().lastNode(slot);
        boolean changed = previous != node;
        previous = node;
        telemetry.commit(snapshot, elapsed, count(appRoot()), runtime().activeTickers(), nowNanos(), changed);
        if (state.selected.peek() != null && selected() == null) state.selected.set(null);
    }

    /// Membership uses identity, never a reflected field.
    boolean contains(Widget widget) {
        var root = appRoot();
        for (@Nullable Widget p = widget; p != null; p = p.parent()) if (p == root) return true;
        return false;
    }

    /// Resolves only a current generation.
    private static @Nullable Widget find(Widget node, @Nullable MountId id) {
        if (id == null || !node.isMounted()) return null;
        if (node.mountId().equals(id)) return node;
        for (var child : node.children()) {
            @Nullable var found = find(child, id);
            if (found != null) return found;
        }
        return null;
    }

    /// Current inspected node, or null after recycling.
    public @Nullable Widget selected() { return find(appRoot(), state.selected.peek()); }
    /// Current pointer target.
    public @Nullable Widget hovered() { return find(appRoot(), hover); }
    /// Selects a live application widget.
    public void select(Widget widget) {
        if (!widget.isMounted() || !contains(widget)) return;
        state.selected.set(widget.mountId());
        refresh();
    }
    /// Moves the pointer highlight.
    void hover(@Nullable Widget widget) {
        hover = widget == null ? null : widget.mountId();
        host().overlay.markDirty(DirtyDomain.PAINT);
    }
    /// Invalidates inspector controls.
    private void refresh() {
        @Nullable var drawer = host().drawer;
        if (drawer != null) drawer.refresh();
        host().overlay.markDirty(DirtyDomain.PAINT);
    }
    /// Current inspector page.
    public int activeTab() { return state.tab.peek(); }
    /// Changes inspector page.
    public void setActiveTab(int tab) {
        Objects.checkIndex(tab, 4);
        state.tab.set(tab);
        refresh();
    }
    /// Picker visibility.
    public boolean isPickerActive() { return state.picker.peek(); }
    /// Enables interception of the next application click.
    public void setPickerActive(boolean active) {
        if (active) setOpen(true);
        state.picker.set(active);
        hover = null;
        refresh();
    }
    /// Flash state.
    public boolean isDirtyFlashEnabled() { return state.flash.peek(); }
    /// Enables or stops flash animation.
    public void setDirtyFlashEnabled(boolean value) {
        if (value) setOpen(true);
        presenter.setDirtyFlashEnabled(value);
        state.flash.set(value);
        if (!value) telemetry.clearFlashes();
        refresh();
    }
    /// Statistics visibility.
    public boolean isHudVisible() { return state.hud.peek(); }
    /// Overdraw heatmap overlay visibility.
    public boolean isOverdrawEnabled() { return state.overdraw.peek(); }
    /// Enables or disables the overdraw heatmap overlay.
    public void setOverdrawEnabled(boolean value) {
        if (value) setOpen(true);
        state.overdraw.set(value);
        refresh();
    }
    /// Layer/clip/scroll/cache boundary overlay visibility.
    public boolean isLayerBoundsEnabled() { return state.layerBounds.peek(); }
    /// Enables or disables the layer, clip, scroll, and static-subtree cache boundary overlay.
    public void setLayerBoundsEnabled(boolean value) {
        if (value) setOpen(true);
        state.layerBounds.set(value);
        refresh();
    }
    /// Latest published scene snapshot for read-only inspection overlays.
    public @Nullable org.glavo.oruto.scene.tree.Scene lastScene() {
        return runtime().lastScene();
    }
    /// Shows the corner HUD.
    public void setHudVisible(boolean value) {
        if (value) setOpen(true);
        state.hud.set(value);
        refresh();
    }
    /// Sets animation speed while retaining elapsed animation time.
    public void setTimeScale(float value) { clock.setTimeScale(value); }
    /// Delays presentation on the delegate's thread.
    public void setSimulatedDelayMillis(int millis) { presenter.setSimulatedDelayMillis(millis); }
    /// Requests an in-place rebuild.
    public void triggerHotRemount() { reload().remount(); }
    /// Configures a platform-thread lifecycle exercise.
    public void setHibernateAction(Runnable action) { hibernate = action; }
    /// Exercises lifecycle if supported.
    public void hibernateAndResume() { if (hibernate != null) hibernate.run(); }
    /// Overrides paragraph direction in the application only.
    public void setTextDirectionOverride(@Nullable TextDirection value) { direction = value; apply(); }
    /// Overrides writing mode.
    public void setWritingModeOverride(@Nullable WritingMode value) { writing = value; apply(); }
    /// Overrides contrast preference.
    public void setHighContrastOverride(@Nullable Boolean value) { contrast = value; apply(); }
    /// Overrides animation preference.
    public void setReducedMotionOverride(@Nullable Boolean value) { reduced = value; apply(); }

    /// Rebuilds a sparse environment layer without remounting.
    private void apply() {
        var env = Environment.empty();
        if (direction != null) env = env.with(Environment.TEXT_DIRECTION, direction);
        if (writing != null) env = env.with(Environment.WRITING_MODE, writing);
        if (contrast != null) env = env.with(Environment.HIGH_CONTRAST, contrast);
        if (reduced != null) env = env.with(Environment.REDUCED_MOTION, reduced);
        host().slot.setOverrides(env);
    }

    /// Releases all subscriptions and mounted references.
    @Override public void close() {
        if (ui == null) return;
        if (!ui.isClosed() && isOpen()) setOpen(false);
        detach();
        if (!ui.isClosed()) {
            ui.setFrameClock(null);
            ui.inputDispatcher().setKeyFilter(null);
            ui.inputDispatcher().setPointerFilter(null);
        }
        if (dock != null) dock.reload.close();
        presenter.enabled(false);
        dock = null;
        factory = null;
        hibernate = null;
        ui = null;
    }

    /// Applies tight application constraints and reserves a physical right drawer.
    @NotNullByDefault
    private final class Dock extends ContainerWidget {
        /// Stable environment and remount slot.
        private final EnvironmentProvider slot;
        /// Unmounted when hidden.
        private final Layer overlay = new Layer();
        /// Replacement coordinator.
        private final HotReloadCoordinator reload;
        /// Current inspector panel.
        private @Nullable DevToolsDrawerWidget drawer;

        /// Creates an isolated application subtree.
        Dock(Supplier<Widget> source) {
            slot = new EnvironmentProvider(Environment.empty(), source.get());
            reload = new HotReloadCoordinator(DevToolsSession.this.runtime(), slot, source);
            children(slot);
        }

        /// Captures the UI dispatch service.
        @Override protected void onMount() { reload.bindExecutor(environment().get(Environment.UI_EXECUTOR)); }

        /// The app and its non-interactive overlay share the same viewport.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            float width = constraints.maxWidth(), height = constraints.maxHeight();
            float right = children().size() == 1 ? 0 : Math.min(config.drawerWidth(), width * .8f);
            for (var child : children()) {
                boolean panel = child instanceof DevToolsDrawerWidget;
                cx.layout(child, BoxConstraints.tightFor(panel ? right : width - right, height), false);
                cx.place(child, panel ? width - right : 0, 0);
            }
            return LayoutMetrics.of(width, height);
        }
    }

    /// Selection and transient damage share one pass-through plane.
    @NotNullByDefault
    private final class Layer extends Widget implements OverlayPainter, FrameTicker {
        /// Geometry recorder.
        private final DevToolsOverlayPainter painter = new DevToolsOverlayPainter(DevToolsSession.this);
        /// Leaves application hit testing unchanged.
        Layer() { hitTestPolicy(HitTestPolicy.PASSTHROUGH); }
        /// The ticker is removed automatically on collapse.
        @Override protected void onMount() { runtime().addTicker(mountScope(), this); }
        /// Idle inspectors never request animation frames.
        @Override public boolean isActive() { return isDirtyFlashEnabled() && telemetry.flashing(); }
        /// Clear expired damage, including the last visible trace.
        @Override public void tick(long frameTimeNanos) {
            // OverlayPainter records during this same commit, including the last clear frame.
            telemetry.expire(nowNanos());
        }
        /// Records in the application viewport only.
        @Override public void paintOverlay(Canvas canvas, Rect bounds) { painter.paintOverlay(canvas, bounds); }
    }
}
