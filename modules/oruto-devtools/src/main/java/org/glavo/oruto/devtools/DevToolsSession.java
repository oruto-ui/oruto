package org.glavo.oruto.devtools;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowHeightSizeClass;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.input.EventRouteKind;
import org.glavo.oruto.core.input.EventRouteTrace;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.NavigationActionPhase;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.devtools.reload.HotReloadCoordinator;
import org.glavo.oruto.devtools.ui.*;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.glavo.oruto.text.*;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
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
    /// Hardware and display-medium simulation override state.
    private final DevToolsHardwareSimulator hardware = new DevToolsHardwareSimulator();
    /// Simulator direction.
    private @Nullable TextDirection direction;
    /// Simulator block axis.
    private @Nullable WritingMode writing;
    /// Synthetic controller identifier used by virtual DevTools navigation injection.
    private static final long VIRTUAL_CONTROLLER_ID = -1001L;
    /// Optional accessibility overrides.
    private @Nullable Boolean contrast, reduced;
    /// Active hardware simulation preset, if any.
    private @Nullable HardwareSimulationPreset preset;
    /// Optional unrotated logical viewport override.
    private @Nullable Size viewportOverride;
    /// Active simulated clockwise rotation.
    private SurfaceRotation rotationOverride = SurfaceRotation.DEGREES_0;
    /// Optional safe-area insets override.
    private @Nullable Rect safeInsetsOverride;
    /// Optional render scale override.
    private @Nullable Float renderScaleOverride;
    /// Optional physical display medium override.
    private @Nullable DisplayMedium displayMediumOverride;
    /// Optional input modality override.
    private @Nullable InputModality inputModalityOverride;
    /// Optional controller glyph family override.
    private @Nullable ControllerGlyphStyle glyphStyleOverride;
    /// Default device kind attached to virtual D-pad navigation events.
    private ControllerKind virtualControllerKind = ControllerKind.ROTARY;
    /// Last laid-out simulated viewport rectangle inside the DevTools stage.
    private @Nullable Rect simulatedViewportRect;
    /// Whether {@link #simulatedViewportRect} was clamped below the requested target dimensions.
    private boolean simulatedViewportClipped;
    /// Removes the active commit listener from the inspected runtime.
    private @Nullable Runnable removeCommitListener;
    /// Whether the user explicitly pinned event capture on even outside the Events tab.
    private boolean eventTracingPinned;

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
            removeCommitListener = runtime().addCommitListener(this::commit);
            observer = ReactiveContext.installObserver(telemetry::publish);
            root.drawer = new DevToolsDrawerWidget(this);
            root.children(root.stage, root.overlay, root.drawer);
            syncEventTracing();
        } else {
            detach();
            eventTracingPinned = false;
            state.eventTracingPaused.set(false);
            syncEventTracing();
            root.children(root.stage);
            root.drawer = null;
            direction = null;
            writing = null;
            clearHardwareSimulation();
            clock.reset();
            runtime().setFrameClock(null);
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
        if (removeCommitListener != null) {
            removeCommitListener.run();
            removeCommitListener = null;
        }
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

    /// Selects a live application widget by its mounted identity, if still mounted inside the app root.
    public void selectById(@Nullable MountId id) {
        if (id == null) {
            state.selected.set(null);
            refresh();
            return;
        }
        @Nullable Widget found = find(appRoot(), id);
        if (found != null) select(found);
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
        Objects.checkIndex(tab, 5);
        state.tab.set(tab);
        syncEventTracing();
        refresh();
    }

    /// Enables or disables pinned event route tracing independently of the active tab.
    public void setEventTracingEnabled(boolean enabled) {
        if (enabled) {
            eventTracingPinned = true;
            state.eventTracingPaused.set(false);
            setOpen(true);
        } else {
            eventTracingPinned = false;
        }
        syncEventTracing();
        refresh();
    }

    /// Pauses or resumes event trace capture without clearing retained traces.
    public void setEventTracingPaused(boolean paused) {
        state.eventTracingPaused.set(paused);
        syncEventTracing();
        refresh();
    }

    /// Clears captured event traces and refreshes the Events tab.
    public void clearEventTraces() {
        telemetry.clearEventTraces();
        state.expandedEventTrace.set(null);
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.resetAndMarkEventsDirty();
    }

    /// Toggles visibility of one {@link EventRouteKind} in the Events tab.
    public void setEventKindFilter(EventRouteKind kind, boolean enabled) {
        Objects.requireNonNull(kind, "kind");
        var next = EnumSet.copyOf(state.eventKindFilters.peek().isEmpty()
                ? EnumSet.noneOf(EventRouteKind.class)
                : state.eventKindFilters.peek());
        if (enabled) next.add(kind);
        else next.remove(kind);
        state.eventKindFilters.set(java.util.Set.copyOf(next));
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.markEventsDirty();
        refresh();
    }

    /// Controls whether pointer MOVE/HOVER/LEAVE traces are hidden in the Events tab.
    public void setHidePointerMoveHover(boolean hide) {
        state.hidePointerMoveHover.set(hide);
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.markEventsDirty();
        refresh();
    }

    /// Controls whether only consumed/prevented event traces are shown in the Events tab.
    public void setConsumedEventsOnly(boolean consumedOnly) {
        state.consumedEventsOnly.set(consumedOnly);
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.markEventsDirty();
        refresh();
    }

    /// Controls whether events targeting the DevTools drawer itself are excluded from tracing.
    public void setExcludeDevToolsEvents(boolean exclude) {
        state.excludeDevToolsEvents.set(exclude);
        syncEventTracing();
        refresh();
    }

    /// Sets or clears the expanded event trace row sequence number.
    public void setExpandedEventTrace(@Nullable Long sequence) {
        state.expandedEventTrace.set(sequence);
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.markEventsDirty();
    }

    /// Updates the search query filtering style cascade rows.
    public void setStyleFilterQuery(String query) {
        state.styleFilterQuery.set(Objects.requireNonNull(query, "query"));
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.markStylesDirty();
    }

    /// Controls whether the Styles tab shows only overridden properties.
    public void setStyleOverriddenOnly(boolean overriddenOnly) {
        state.styleOverriddenOnly.set(overriddenOnly);
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.markStylesDirty();
        refresh();
    }

    /// Controls whether the Styles tab hides properties with {@code DEFAULT} origin.
    public void setStyleNonDefaultOnly(boolean nonDefaultOnly) {
        state.styleNonDefaultOnly.set(nonDefaultOnly);
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null) drawer.markStylesDirty();
        refresh();
    }

    /// Returns captured event traces filtered by the active kind, move/hover, and consumed toggles.
    public @Unmodifiable List<EventRouteTrace> filteredEventTraces() {
        var kinds = state.eventKindFilters.peek();
        boolean hideMove = state.hidePointerMoveHover.peek();
        boolean consumedOnly = state.consumedEventsOnly.peek();
        var all = telemetry.eventTraces();
        var result = new ArrayList<EventRouteTrace>(all.size());
        for (var trace : all) {
            if (!kinds.contains(trace.kind())) continue;
            if (consumedOnly && !trace.consumed()) continue;
            if (hideMove && trace.kind() == EventRouteKind.POINTER && isPointerMoveOrHover(trace.eventSummary())) {
                continue;
            }
            result.add(trace);
        }
        return List.copyOf(result);
    }

    /// Checks whether a pointer trace summary represents a high-frequency move, enter, or leave sample.
    private static boolean isPointerMoveOrHover(String summary) {
        return summary.startsWith("Pointer MOVE")
                || summary.startsWith("Pointer ENTER")
                || summary.startsWith("Pointer LEAVE")
                || summary.startsWith("Pointer HOVER");
    }

    /// Attaches or detaches the zero-overhead {@link InputDispatcher} trace hook according to current session state.
    private void syncEventTracing() {
        boolean active = ui != null && !ui.isClosed() && isOpen()
                && !state.eventTracingPaused.peek()
                && (activeTab() == 4 || eventTracingPinned);
        state.eventTracing.set(active);
        if (ui != null && !ui.isClosed()) {
            ui.inputDispatcher().setEventTraceExclusion(
                    active && state.excludeDevToolsEvents.peek() ? this::isInsideDrawer : null);
            ui.inputDispatcher().setEventTraceListener(active ? this::onEventRouted : null);
        }
    }

    /// Records a routed event trace into the bounded ring buffer and schedules a lightweight Events repaint.
    private void onEventRouted(EventRouteTrace trace) {
        telemetry.recordEventTrace(trace);
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer != null && activeTab() == 4) {
            drawer.markEventsDirty();
        }
    }

    /// Reports whether {@code widget} is or descends from the open DevTools drawer.
    private boolean isInsideDrawer(Widget widget) {
        @Nullable var drawer = dock == null ? null : dock.drawer;
        if (drawer == null) return false;
        for (@Nullable Widget p = widget; p != null; p = p.parent()) {
            if (p == drawer) return true;
        }
        return false;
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

    /// Applies a hardware and display-medium simulation preset, or clears overrides when {@code null}.
    public void applyHardwarePreset(@Nullable HardwareSimulationPreset nextPreset) {
        if (nextPreset == null) {
            clearHardwareSimulation();
            return;
        }
        setOpen(true);
        hardware.applyPreset(nextPreset);
        preset = hardware.preset;
        viewportOverride = hardware.viewportOverride;
        rotationOverride = hardware.rotationOverride;
        safeInsetsOverride = hardware.safeInsetsOverride;
        renderScaleOverride = hardware.renderScaleOverride;
        displayMediumOverride = hardware.displayMediumOverride;
        inputModalityOverride = hardware.inputModalityOverride;
        glyphStyleOverride = hardware.glyphStyleOverride;
        virtualControllerKind = hardware.virtualControllerKind;
        reduced = hardware.reduced;
        contrast = hardware.contrast;
        setSimulatedDelayMillis(nextPreset.simulatedDelayMillis());
        syncHardwareState();
        apply();
        markDockDirty();
    }

    /// Clears all hardware simulation overrides and restores unconstrained full-stage layout.
    public void clearHardwareSimulation() {
        hardware.clear();
        preset = null;
        viewportOverride = null;
        rotationOverride = SurfaceRotation.DEGREES_0;
        safeInsetsOverride = null;
        renderScaleOverride = null;
        displayMediumOverride = null;
        inputModalityOverride = null;
        glyphStyleOverride = null;
        virtualControllerKind = ControllerKind.ROTARY;
        reduced = null;
        contrast = null;
        simulatedViewportRect = null;
        simulatedViewportClipped = false;
        setSimulatedDelayMillis(0);
        syncHardwareState();
        apply();
        markDockDirty();
    }

    /// Enables or disables the simulated soft keyboard occlusion bar (default 300dp height).
    public void setSoftKeyboardSimulated(boolean enabled) {
        hardware.softKeyboardEnabled = enabled;
        syncHardwareState();
        apply();
        markDockDirty();
        if (enabled && ui != null) {
            triggerSimulatedInputAvoidance();
        }
    }

    /// Returns whether soft-keyboard occlusion simulation is currently active.
    public boolean isSoftKeyboardSimulated() {
        return hardware.softKeyboardEnabled;
    }

    /// Sets the simulated soft-keyboard height in logical pixels (must be positive and finite).
    public void setSoftKeyboardHeight(float height) {
        if (!(height > 0f) || !Float.isFinite(height)) {
            throw new IllegalArgumentException("softKeyboardHeight must be positive and finite, got " + height);
        }
        hardware.softKeyboardHeight = height;
        if (hardware.softKeyboardEnabled) {
            apply();
            markDockDirty();
            if (ui != null) triggerSimulatedInputAvoidance();
        }
    }

    /// Returns the active simulated soft-keyboard height in logical pixels.
    public float softKeyboardHeight() {
        return hardware.softKeyboardHeight;
    }

    /// Dispatches a {@link org.glavo.oruto.core.scroll.BringIntoViewEvent} if a focused editor lies inside
    /// the simulated soft-keyboard occlusion bar.
    private void triggerSimulatedInputAvoidance() {
        var runtime = runtime();
        @Nullable var target = runtime.focusManager().currentFocus();
        if (target == null) return;
        Widget widget = target.widget();
        if (!(widget instanceof org.glavo.oruto.core.control.TextInputClient) && !widget.avoidsInputPane()) return;
        @Nullable Rect vp = currentAppViewportBounds();
        if (vp == null || vp.isEmpty()) return;
        float kh = Math.min(hardware.softKeyboardHeight, vp.height());
        Rect pane = new Rect(0f, Math.max(0f, vp.height() - kh), vp.width(), kh);
        @Nullable Rect bounds = widget.boundsInRoot();
        if (bounds == null || !bounds.intersects(pane)) return;
        Rect unobscured = new Rect(0f, 0f, vp.width(), Math.max(0f, vp.height() - kh));
        widget.bringIntoView(org.glavo.oruto.core.scroll.BringIntoViewOptions.MINIMAL_INSTANT, unobscured);
    }

    /// Resolves the logical size of the application viewport inside DevTools.
    private @Nullable Rect currentAppViewportBounds() {
        @Nullable Size eff = effectiveSimulatedViewport();
        if (eff != null) return new Rect(0f, 0f, eff.width(), eff.height());
        if (dock != null && dock.slot.layoutGeometry() != null) {
            return dock.slot.layoutGeometry().snappedLogicalBounds();
        }
        return null;
    }

    /// Overrides the simulated physical display medium without discarding other active overrides.
    public void setDisplayMediumOverride(@Nullable DisplayMedium medium) {
        displayMediumOverride = medium;
        syncHardwareState();
        apply();
        markDockDirty();
    }

    /// Overrides the simulated input modality without discarding other active overrides.
    public void setInputModalityOverride(@Nullable InputModality modality) {
        inputModalityOverride = modality;
        syncHardwareState();
        apply();
        markDockDirty();
    }

    /// Overrides the simulated controller glyph family without discarding other active overrides.
    public void setControllerGlyphStyleOverride(@Nullable ControllerGlyphStyle style) {
        glyphStyleOverride = style;
        apply();
    }

    /// Overrides the unrotated simulated logical viewport size, or {@code null} for unconstrained layout.
    public void setViewportOverride(@Nullable Size size) {
        if (size != null && (!(size.width() > 0f) || !(size.height() > 0f)
                || !Float.isFinite(size.width()) || !Float.isFinite(size.height()))) {
            throw new IllegalArgumentException("viewportSize must be positive and finite, got " + size);
        }
        viewportOverride = size;
        apply();
        markDockDirty();
    }

    /// Overrides the simulated surface rotation, swapping viewport dimensions for 90° and 270°.
    public void setRotationOverride(SurfaceRotation rotation) {
        rotationOverride = Objects.requireNonNull(rotation, "rotation");
        syncHardwareState();
        apply();
        markDockDirty();
    }

    /// Overrides simulated safe-area insets.
    public void setSafeInsetsOverride(@Nullable Rect insets) {
        safeInsetsOverride = insets;
        apply();
    }

    /// Overrides simulated render scale.
    public void setRenderScaleOverride(@Nullable Float scale) {
        if (scale != null && (!(scale > 0f) || !Float.isFinite(scale))) {
            throw new IllegalArgumentException("renderScale must be positive and finite, got " + scale);
        }
        renderScaleOverride = scale;
        apply();
    }

    /// Returns the rotated logical viewport size currently simulated, or {@code null} when unconstrained.
    public @Nullable Size effectiveSimulatedViewport() {
        if (viewportOverride == null) return null;
        return rotationOverride.swapsAxes()
                ? new Size(viewportOverride.height(), viewportOverride.width())
                : viewportOverride;
    }

    /// Returns the active simulated viewport rectangle inside the DevTools stage, or {@code null}.
    public @Nullable Rect simulatedViewportRect() {
        return simulatedViewportRect;
    }

    /// Reports whether the active simulated viewport was clamped to fit a smaller host window.
    public boolean isSimulatedViewportClipped() {
        return simulatedViewportClipped;
    }

    /// Returns the active hardware simulation preset, if any.
    public @Nullable HardwareSimulationPreset activePreset() {
        return preset;
    }

    /// Returns the active simulated surface rotation.
    public SurfaceRotation rotationOverride() {
        return rotationOverride;
    }

    /// Returns the active display medium override, or {@code null}.
    public @Nullable DisplayMedium displayMediumOverride() {
        return displayMediumOverride;
    }

    /// Returns the active input modality override, or {@code null}.
    public @Nullable InputModality inputModalityOverride() {
        return inputModalityOverride;
    }

    /// Returns the active software pixel layout metadata hint, if provided by the current preset.
    public @Nullable SoftwarePixelLayout pixelLayoutHint() {
        return preset == null ? null : preset.pixelLayoutHint();
    }

    /// Returns the controller kind used by virtual D-pad navigation injection.
    public ControllerKind activeControllerKind() {
        return virtualControllerKind;
    }

    /// Dispatches a synthetic navigation event with the specified originating controller kind.
    public boolean injectNavigation(UINavigationAction action, ControllerKind sourceKind) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(sourceKind, "sourceKind");
        return runtime().inputDispatcher().dispatchOrEnqueue(new UINavigationEvent(
                action, false, VIRTUAL_CONTROLLER_ID, nowNanos(), 1, 0f, null,
                NavigationActionPhase.PRESSED, sourceKind));
    }

    /// Dispatches a synthetic rotary encoder step ({@code > 0} clockwise, {@code < 0} counter-clockwise).
    public boolean injectRotaryStep(int delta) {
        if (delta == 0) return false;
        UINavigationAction action = delta > 0 ? UINavigationAction.STEP_NEXT : UINavigationAction.STEP_PREV;
        return runtime().inputDispatcher().dispatchOrEnqueue(new UINavigationEvent(
                action, false, VIRTUAL_CONTROLLER_ID, nowNanos(), Math.abs(delta), (float) delta, null,
                NavigationActionPhase.PRESSED, ControllerKind.ROTARY));
    }

    /// Dispatches a synthetic rotary encoder confirm press.
    public boolean injectRotaryConfirm() {
        return injectNavigation(UINavigationAction.CONFIRM, ControllerKind.ROTARY);
    }

    /// Dispatches a synthetic rotary encoder cancel press.
    public boolean injectRotaryCancel() {
        return injectNavigation(UINavigationAction.CANCEL, ControllerKind.ROTARY);
    }

    /// Mirrors hardware override fields into reactive {@link DevToolsState} signals.
    private void syncHardwareState() {
        state.preset.set(preset);
        state.rotation.set(rotationOverride);
        state.displayMedium.set(displayMediumOverride);
        state.inputModality.set(inputModalityOverride);
        state.softKeyboardSimulated.set(hardware.softKeyboardEnabled);
    }

    /// Marks the dock and overlay dirty after simulation geometry or metadata changes.
    private void markDockDirty() {
        if (dock != null && dock.isMounted()) {
            dock.markDirty(DirtyDomain.LAYOUT);
            dock.markDirty(DirtyDomain.PAINT);
            dock.overlay.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Rebuilds a sparse environment layer without remounting.
    private void apply() {
        var env = Environment.empty();
        if (direction != null) env = env.with(Environment.TEXT_DIRECTION, direction);
        if (writing != null) env = env.with(Environment.WRITING_MODE, writing);
        if (contrast != null) env = env.with(Environment.HIGH_CONTRAST, contrast);
        if (reduced != null) env = env.with(Environment.REDUCED_MOTION, reduced);
        if (displayMediumOverride != null) env = env.with(Environment.DISPLAY_MEDIUM, displayMediumOverride);
        if (inputModalityOverride != null) env = env.with(Environment.INPUT_MODALITY, inputModalityOverride);
        if (glyphStyleOverride != null) env = env.with(Environment.CONTROLLER_GLYPH_STYLE, glyphStyleOverride);
        if (safeInsetsOverride != null) env = env.with(Environment.SAFE_INSETS, safeInsetsOverride);
        if (renderScaleOverride != null) env = env.with(Environment.RENDER_SCALE, renderScaleOverride);
        @Nullable Size eff = effectiveSimulatedViewport();
        if (eff != null) {
            env = env.with(Environment.WINDOW_SIZE_CLASS, WindowSizeClass.forWidth(eff.width()));
            env = env.with(Environment.WINDOW_HEIGHT_SIZE_CLASS, WindowHeightSizeClass.forHeight(eff.height()));
        }
        if (hardware.softKeyboardEnabled) {
            @Nullable Rect vp = currentAppViewportBounds();
            float kh = vp != null && vp.height() > 0f
                    ? Math.min(hardware.softKeyboardHeight, vp.height())
                    : hardware.softKeyboardHeight;
            Rect pane = vp != null && !vp.isEmpty()
                    ? new Rect(0f, Math.max(0f, vp.height() - kh), vp.width(), kh)
                    : new Rect(0f, 0f, 0f, kh);
            env = env.with(Environment.IME_INSETS, new Rect(0f, 0f, 0f, kh))
                    .with(Environment.INPUT_PANE_RECT, pane);
        }
        host().slot.setOverrides(env);
    }

    /// Releases all subscriptions and mounted references.
    @Override public void close() {
        if (ui == null) return;
        eventTracingPinned = false;
        state.eventTracing.set(false);
        state.eventTracingPaused.set(false);
        if (!ui.isClosed() && isOpen()) setOpen(false);
        detach();
        if (!ui.isClosed()) {
            ui.setFrameClock(null);
            ui.inputDispatcher().setKeyFilter(null);
            ui.inputDispatcher().setPointerFilter(null);
            ui.inputDispatcher().setEventTraceListener(null);
            ui.inputDispatcher().setEventTraceExclusion(null);
        }
        if (dock != null) dock.reload.close();
        presenter.enabled(false);
        dock = null;
        factory = null;
        hibernate = null;
        ui = null;
    }

    /// Clipping boundary wrapping {@link Dock#slot} only when viewport simulation is active.
    @NotNullByDefault
    private static final class StageFrame extends ContainerWidget {
        /// Whether this stage frame establishes a viewport clip boundary.
        private boolean clipping;

        /// Wraps the application environment slot.
        StageFrame(Widget child) {
            children(child);
        }

        /// Toggles viewport clipping for simulated device bezels.
        void setClipping(boolean enabled) {
            clipping = enabled;
        }

        @Override
        public boolean isViewportClipBoundary() {
            return clipping;
        }
    }

    /// Applies tight application constraints and reserves a physical right drawer.
    @NotNullByDefault
    private final class Dock extends ContainerWidget {
        /// Stable environment and remount slot.
        private final EnvironmentProvider slot;
        /// Optional clipping frame centered inside the stage during viewport simulation.
        private final StageFrame stage;
        /// Unmounted when hidden.
        private final Layer overlay = new Layer();
        /// Replacement coordinator.
        private final HotReloadCoordinator reload;
        /// Current inspector panel.
        private @Nullable DevToolsDrawerWidget drawer;

        /// Creates an isolated application subtree.
        Dock(Supplier<Widget> source) {
            slot = new EnvironmentProvider(Environment.empty(), source.get());
            stage = new StageFrame(slot);
            reload = new HotReloadCoordinator(DevToolsSession.this.runtime(), slot, source);
            children(stage);
        }

        /// Captures the UI dispatch service.
        @Override protected void onMount() {
    super.onMount(); reload.bindExecutor(environment().get(Environment.UI_EXECUTOR)); }

        /// The app and its non-interactive overlay share the stage, letterboxing simulated viewports.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            float width = constraints.maxWidth(), height = constraints.maxHeight();
            float right = children().size() == 1 ? 0 : Math.min(config.drawerWidth(), width * .8f);
            float stageW = Math.max(0f, width - right);
            float stageH = height;
            @Nullable Size target = effectiveSimulatedViewport();
            if (target != null) {
                float slotW = Math.min(target.width(), stageW);
                float slotH = Math.min(target.height(), stageH);
                float ox = (float) Math.floor(Math.max(0f, (stageW - slotW) * 0.5f));
                float oy = (float) Math.floor(Math.max(0f, (stageH - slotH) * 0.5f));
                simulatedViewportRect = new Rect(ox, oy, slotW, slotH);
                simulatedViewportClipped = slotW < target.width() || slotH < target.height();
                stage.setClipping(true);
                cx.layout(stage, BoxConstraints.tightFor(slotW, slotH), false);
                cx.place(stage, ox, oy);
            } else {
                simulatedViewportRect = null;
                simulatedViewportClipped = false;
                stage.setClipping(false);
                cx.layout(stage, BoxConstraints.tightFor(stageW, stageH), false);
                cx.place(stage, 0f, 0f);
            }
            if (drawer != null) {
                cx.layout(drawer, BoxConstraints.tightFor(right, height), false);
                cx.place(drawer, width - right, 0f);
            }
            if (children().contains(overlay)) {
                cx.layout(overlay, BoxConstraints.tightFor(stageW, stageH), false);
                cx.place(overlay, 0f, 0f);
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
        @Override protected void onMount() {
    super.onMount(); runtime().addTicker(mountScope(), this); }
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
