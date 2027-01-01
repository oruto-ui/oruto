package org.glavo.oruto.core.host;

import java.util.*;
import java.util.function.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.nativeview.NativeViewHostCapability;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.text.*;
import org.jetbrains.annotations.*;

/// Owns one UI writer and surface on the platform thread. Register all scene resources
/// with the shared tracker before mounting. The caller retains ownership of the platform host.
@NotNullByDefault
public final class WindowHostSession implements AutoCloseable, SurfaceEventListener {
    /// Per-window embedding context, also replaced when mounting a popup.
    public static final EnvironmentKey<@Nullable WindowHostSession> CURRENT = EnvironmentKey.of(() -> null);

    /// A cleanup step with unchecked failures, ordered by try-with-resources.
    @FunctionalInterface
    @NotNullByDefault
    private interface Cleanup extends AutoCloseable {
        /// Performs the step even if an earlier step failed.
        @Override void close();
    }

    /// Render-thread cleanup for external 3D producers. Capture this handle on the UI writer
    /// before presentation and retain it until the last device shuts down, even after window closure.
    @NotNullByDefault
    public sealed interface External3DResources permits SessionMirrorCoordinator {
        /// Releases retired and active producers for a departing device generation.
        void releaseExternal3DResources(long deviceGeneration);

        /// Releases retired producers before rendering the next frame on this generation.
        void drainRetiredExternal3D(long deviceGeneration);
    }

    /// Optional observer for adapters replicating native geometry and child surfaces.
    @NotNullByDefault
    public interface SurfaceObserver {
        /// Reports changes in native logical and physical geometry.
        void metricsChanged(Surface surface, SurfaceMetrics metrics);
        /// Publishes the child before mounting.
        void popupOpened(PopupSurface popup, WindowHostSession child);
        /// Called after draining the child frame queue.
        void popupClosed(PopupSurface popup);
    }

    /// Owner of the clock and event queue.
    private final PlatformHost host;
    /// Host window owning this surface and any nested popups.
    private final WindowSurface ownerWindow;
    /// Primary or anchored target.
    private final Surface surface;
    /// Single-writer widget tree.
    private final UIRuntime ui;
    /// Shared with owned popups.
    private final SurfacePresenter presenter;
    /// Resource lifetimes shared across the window family.
    private final ResourceLifecycleTracker tracker;
    /// Execution policy inherited by popups.
    private final RenderExecutor executor;
    /// Outstanding frame ownership and completion.
    private final FramePump pump;
    /// Optional feedback for hover-capable pointers.
    private final @Nullable CursorCapability cursor;
    /// Lazily subscribed semantic adapter.
    private final @Nullable HostAccessibility accessibility;
    /// Window-local controller state.
    private final ControllerRouter router = new ControllerRouter(this);
    /// Per-window registry mapping device channels to declarative navigation groups.
    private final org.glavo.oruto.core.focus.DeviceNavigationBindings navigationBindings =
            new org.glavo.oruto.core.focus.DeviceNavigationBindings(this::verifyWriterThread, this::onNavigationBindingsChanged);

    /// Confirms mutation occurs on the owning UI writer thread.
    private void verifyWriterThread() {
        ui.checkThread();
    }
    /// Shared by this window and its popups.
    private final ControllerSelectionPolicy controllerPolicy;
    /// Shared hardware subscription.
    private final ControllerSubscriptions pads;
    /// Reactive snapshot of connected local and mirror controllers.
    private final Signal<@Unmodifiable List<ControllerInfo>> connectedControllersSignal = Signal.of(List.of());
    /// Ticker lifetime survives root replacement.
    private final EffectScope controllerScope = new EffectScope();
    /// Live owned popup sessions.
    private final List<PopupSession> popups = new ArrayList<>();
    /// Coordinates IME binding, anchors, and text-editing clipboard shortcuts.
    private final SessionIMECoordinator imeCoordinator;
    /// Coordinates shared host capabilities, display resolution, and environment snapshots.
    private final SessionEnvironmentCoordinator envCoordinator;
    /// Coordinates mirror observers, drop targets, remote input, and external surfaces.
    private final SessionMirrorCoordinator mirrorCoordinator;

    /// Last composition sample used for native cursor and editor feedback.
    private PresentedVisualPose feedback = PresentedVisualPose.EMPTY;
    /// Last non-touch sample inside the surface, for stationary pointers during commits.
    private @Nullable PointerEvent hover;
    /// Most recent shape sent to the surface.
    private CursorShape lastCursor = CursorShape.DEFAULT;
    /// Hides the mouse cursor automatically while {@link InputModality#GAMEPAD} is active.
    private boolean hideCursorInGamepadMode = true;
    /// Current prompt mode.
    private InputModality modality = InputModality.MOUSE_KEYBOARD;
    /// Active device glyphs.
    private ControllerGlyphStyle glyphs = ControllerGlyphStyle.GENERIC;
    /// Application prompt observer.
    private @Nullable Consumer<InputModality> modalityListener;
    /// Suppresses repeated trims while the surface remains asleep.
    private boolean hibernated;
    /// User policy for a native close request.
    private Runnable closeHandler = this::close;
    /// Observers notified once after this session finishes closing.
    private final List<Runnable> closeListeners = new ArrayList<>();
    /// Observers notified when native window focus changes.
    private final List<Consumer<Boolean>> focusListeners = new ArrayList<>();
    /// Native activation state.
    private boolean windowFocused = true;
    /// True when input is blocked by an active modal window managed by {@link WindowManager}.
    private boolean modalBlocked;
    /// Callback notifying the blocking modal window when the user tries to interact with this blocked surface.
    private @Nullable Runnable modalAttentionHandler;
    /// Logical commits remain available when visual work is suspended.
    private boolean active;
    /// No callbacks or new submissions are accepted after retirement begins.
    private boolean closed;
    /// Absolute timestamp of this surface's sole platform alarm.
    private long armedDeadlineNanos = Long.MAX_VALUE;
    /// Cancellation for the current one-shot alarm.
    private @Nullable Runnable deadlineCancel;
    /// Owning session's registration for a popup, absent for a top-level window.
    private @Nullable PopupSession registration;

    /// Takes ownership of the supplied window and UI runtime.
    public WindowHostSession(PlatformHost host, WindowSurface window, UIRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderThreadingMode mode) {
        this(host, window, runtime, presenter, tracker, mode, ControllerSelectionPolicy.automatic());
    }

    /// Takes ownership using the specified controller driver policy.
    public WindowHostSession(PlatformHost host, WindowSurface window, UIRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderThreadingMode mode, ControllerSelectionPolicy policy) {
        this(host, window, runtime, presenter, tracker, RenderExecutor.fromMode(mode), policy);
    }

    /// Attaches a surface with a borrowed scheduling policy and automatic controller selection.
    public WindowHostSession(PlatformHost host, WindowSurface window, UIRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderExecutor executor) {
        this(host, window, runtime, presenter, tracker, executor, ControllerSelectionPolicy.automatic());
    }

    /// Attaches a surface with explicit presentation and controller policies.
    public WindowHostSession(PlatformHost host, WindowSurface window, UIRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderExecutor executor, ControllerSelectionPolicy policy) {
        this(host, window, window, runtime, presenter, tracker, executor, policy);
    }

    /// Configures a new writer for either a primary window or a popup.
    private WindowHostSession(PlatformHost host, WindowSurface ownerWindow, Surface surface, UIRuntime runtime,
                              SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderExecutor executor,
                              ControllerSelectionPolicy policy) {
        controllerPolicy = Objects.requireNonNull(policy);
        this.host = Objects.requireNonNull(host);
        if (!host.eventLoop().isPlatformThread()) throw new IllegalStateException("Expected platform thread");
        this.ownerWindow = Objects.requireNonNull(ownerWindow);
        this.surface = Objects.requireNonNull(surface);
        cursor = surface.queryCapability(CursorCapability.class);
        pointerLock = surface.queryCapability(PointerLockCapability.class);
        this.ui = Objects.requireNonNull(runtime);
        this.presenter = Objects.requireNonNull(presenter);
        this.tracker = Objects.requireNonNull(tracker);
        this.executor = Objects.requireNonNull(executor);
        active = surface.lifecycleState() == SurfaceLifecycleState.ACTIVE;
        ui.bindSurfaceGeneration(surface.surfaceGeneration());
        @Nullable var clipboard = host.queryCapability(ClipboardCapability.class);
        @Nullable var ime = surface.queryCapability(IMEInputCapability.class);
        @Nullable var bridge = surface.queryCapability(AccessibilityCapability.class);
        pump = new FramePump(surface, presenter, tracker, executor, false, host::nanoTime,
                surface::compositionIntervalNanos, () -> true);
        pump.setActive(active);
        imeCoordinator = new SessionIMECoordinator(host, ui, ime, clipboard, this::input,
                () -> closed, pump::presentedVisualPose, this::presentedHits);
        envCoordinator = new SessionEnvironmentCoordinator(this, host, ownerWindow, surface, ui, presenter,
                pump, clipboard, this::input, this::whenIdle, () -> closed, () -> active,
                () -> windowFocused, this::dismissPopup, () -> modality, () -> glyphs, () -> router.policy);
        envCoordinator.configure(surface.metrics(), false);
        @Nullable HostAccessibility createdAccessibility = null;
        boolean listenerInstalled = false;
        try {
            ui.setMonotonicClock(host::nanoTime);
            ui.setVisualPoseSupplier(this::presentedVisualPose);
            ui.setDeadlineWakeupListener(this::syncDeadlineAlarm);
            ui.setWorkPendingListener(this::scheduleWakeup);
            if (controllerPolicy != ControllerSelectionPolicy.disabled()) ui.addTicker(controllerScope, router);
            if (pointerLock != null) pointerLock.setPointerLockListener(this::pointerLockChanged);
            surface.setEventListener(this);
            listenerInstalled = true;
            createdAccessibility = bridge == null ? null : new HostAccessibility(this, bridge);
            accessibility = createdAccessibility;
            imeCoordinator.initialize();
            envCoordinator.attachSubscriptions();
            pads = ControllerSubscriptions.attach(host, router, controllerPolicy);
            mirrorCoordinator = new SessionMirrorCoordinator(surface, controllerPolicy, pads, popups,
                    this::input, imeCoordinator, () -> modalBlocked);
            syncConnectedControllers();
        } catch (RuntimeException | Error ex) {
            try {
                envCoordinator.detachSubscriptions();
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != ex) ex.addSuppressed(cleanup);
            }
            imeCoordinator.detachFocusListener();
            if (pointerLock != null) pointerLock.setPointerLockListener(null);
            if (createdAccessibility != null) createdAccessibility.close();
            if (listenerInstalled && surface.lifecycleState() != SurfaceLifecycleState.CLOSED) {
                surface.setEventListener(null);
            }
            ui.setVisualPoseSupplier(null);
            ui.setWorkPendingListener(null);
            detachDeadlineAlarm();
            controllerScope.close();
            pump.close();
            throw ex;
        }
    }

    /// Stops tracking alarms even when construction fails partway through.
    private void detachDeadlineAlarm() {
        ui.setDeadlineWakeupListener(null);
        syncDeadlineAlarm(Long.MAX_VALUE);
    }

    /// Keeps exactly the earliest live request armed across windows and popups.
    private void syncDeadlineAlarm(long due) {
        if (closed) due = Long.MAX_VALUE;
        if (due == armedDeadlineNanos) return;
        if (deadlineCancel != null) deadlineCancel.run();
        deadlineCancel = null;
        armedDeadlineNanos = Long.MAX_VALUE;
        if (due != Long.MAX_VALUE) {
            deadlineCancel = host.eventLoop().scheduleAt(due, this::onDeadlineAlarm);
            armedDeadlineNanos = due;
        }
    }

    /// Delivers one alarm outside guarded phases, including for occluded surfaces.
    private void onDeadlineAlarm() {
        deadlineCancel = null;
        armedDeadlineNanos = Long.MAX_VALUE;
        whenIdle(() -> {
            try { ui.dispatchDueDeadlines(host.nanoTime()); }
            finally { syncDeadlineAlarm(ui.nextDeadlineNanos()); }
            if (ui.hasPendingWork()) {
                if (active) surface.requestWakeup();
                else commit();
            }
        });
    }

    /// Requests one coalesced OS paint wakeup when idle work becomes pending.
    private void scheduleWakeup() {
        if (closed || !active || surface.lifecycleState() == SurfaceLifecycleState.CLOSED) return;
        surface.requestWakeup();
    }

    /// Installs an observer for future geometry and child changes.
    public void setSurfaceObserver(@Nullable SurfaceObserver observer) { requireOpen(); mirrorCoordinator.setSurfaceObserver(observer); }
    /// Registers a listener invoked once after this session completes closing.
    public void addCloseListener(Runnable listener) { Objects.requireNonNull(listener); if (closed) listener.run(); else closeListeners.add(listener); }
    /// Removes a previously registered close listener.
    public void removeCloseListener(Runnable listener) { requireOpen(); closeListeners.remove(listener); }
    /// Registers a listener notified when native window focus changes.
    public void addFocusListener(Consumer<Boolean> listener) { requireOpen(); focusListeners.add(Objects.requireNonNull(listener)); }
    /// Removes a previously registered focus listener.
    public void removeFocusListener(Consumer<Boolean> listener) { requireOpen(); focusListeners.remove(listener); }
    /// Scheduling policy shared with this window's popup surfaces.
    public RenderExecutor renderExecutor() { return executor; }
    /// Writer of this window's logical commits.
    public UIRuntime runtime() { return ui; }

    /// Runs between presentations and requests a full repaint even after a failed mutation.
    public void runOnPresentBarrier(Runnable action) {
        requireOpen();
        if (ui.currentPhase() != CommitPhase.IDLE || popups.stream().anyMatch(
                popup -> popup.runtime().currentPhase() != CommitPhase.IDLE)) {
            throw new IllegalStateException("Presentation changes require an idle UI");
        }
        try { pump.runBarrier(Objects.requireNonNull(action)); }
        finally {
            ui.requestCommit(DirtyDomain.PAINT);
            if (active) surface.requestWakeup();
        }
    }

    /// Last displayed composition overrides, independent of subsequent sampling attempts.
    EvaluatedPose presentedVisualPose() { return pump.presentedVisualPose().pose(); }
    /// Resolves the geometry published alongside this composition sample.
    @Nullable HitTestSnapshot presentedHits(PresentedVisualPose visual) {
        return ui.hitTestSnapshot(visual == PresentedVisualPose.EMPTY ? pump.presented() : visual.commitVersion());
    }
    /// Captures the commit and its detached channels together for native queries.
    PresentedVisualPose presentation() { return pump.presentedVisualPose(); }
    /// Last successfully presented version, readable from any thread.
    public long presentedCommitVersion() { return pump.presented(); }
    /// Number of successful presentations, including independent animation frames.
    public long presentationCount() { return pump.presentationCount(); }
    /// Identity of the last successful presentation.
    public long lastPresentationId() { return pump.lastPresentationId(); }
    /// Actual scheduling independence of this session.
    public PresentationCapabilities presentationCapabilities() {
        if (executor.isInline()) return PresentationCapabilities.INLINE_ONLY;
        return presenter.supportsIndependentPresentation(surface) ? PresentationCapabilities.FULLY_INDEPENDENT
                : PresentationCapabilities.DEDICATED_RASTER;
    }
    /// Number of queued frames superseded before rendering.
    public long coalescedFrameCount() { return pump.coalesced(); }
    /// Replaces the default close action, allowing the application to veto or exit its event loop.
    public void setCloseHandler(Runnable handler) { requireOpen(); closeHandler = Objects.requireNonNull(handler); }
    /// Current system preferences independent of local overrides.
    public SystemAppearance systemAppearance() { return envCoordinator.systemAppearance(); }
    /// Observes subsequent host preference changes on the UI thread.
    public void setAppearanceListener(@Nullable Consumer<SystemAppearance> listener) { requireOpen(); envCoordinator.setAppearanceListener(listener); }
    /// Sets explicit display medium and subpixel overrides, refreshing environment and text configuration.
    public void setDisplayOverrides(@Nullable DisplayMedium mediumOverride, @Nullable SubpixelLayout subpixelOverride) { requireOpen(); envCoordinator.setDisplayOverrides(mediumOverride, subpixelOverride); }
    /// Returns the effective display medium resolved for this window.
    public DisplayMedium displayMedium() { return envCoordinator.displayMedium(); }
    /// Returns the effective subpixel layout resolved for this window.
    public SubpixelLayout resolvedSubpixelLayout() { return envCoordinator.resolvedSubpixelLayout(); }
    /// Installs or clears an observer notified when the active display medium changes.
    public void setDisplayMediumListener(@Nullable Consumer<DisplayMedium> listener) { requireOpen(); envCoordinator.setDisplayMediumListener(listener); }
    /// Enables or disables host-level privacy redaction for all sensitive descendants.
    public void setPrivacyRedacted(boolean active) { requireOpen(); envCoordinator.setPrivacyRedacted(active); }
    /// Reports whether host-level privacy redaction is currently active.
    public boolean isPrivacyRedacted() { requireOpen(); return envCoordinator.isPrivacyRedacted(); }
    /// Enables or disables automatic privacy redaction while this window is unfocused.
    public void setAutoRedactWhenUnfocused(boolean enabled) { requireOpen(); envCoordinator.setAutoRedactWhenUnfocused(enabled); }
    /// Reports whether automatic privacy redaction when unfocused is enabled.
    public boolean autoRedactWhenUnfocused() { requireOpen(); return envCoordinator.autoRedactWhenUnfocused(); }
    /// Installs a drop target when supported. Reentrant delivery is deferred and reports no immediate effect.
    public void setDropHandler(@Nullable DropTargetHandler handler) { requireOpen(); mirrorCoordinator.setDropHandler(handler); }
    /// Associates a trusted input adapter without changing the native clipboard or focus owner.
    public void setRemoteInputSurface(@Nullable Surface remote) { requireOpen(); mirrorCoordinator.setRemoteInputSurface(remote, registration == null); }
    /// Changes the clear color for the next logical commit.
    public void setBackgroundColor(Color color) { requireOpen(); envCoordinator.setBackgroundColor(color); }
    /// Mounts with the default environment and submits an initial frame.
    public void mount(Widget root) { mount(root, Environment.empty()); }

    /// Mounts with inherited logical settings and this target's physical scale.
    public void mount(Widget root, Environment env) {
        requireOpen();
        ui.mount(root, envCoordinator.prepareMountEnvironment(env));
        commit();
    }

    /// Advances pending logical work without waiting for a dedicated presenter.
    public @Nullable CommitSnapshot commit() {
        requireOpen();
        pump.checkFailure();
        long before = ui.commitVersion(), now = host.nanoTime();
        if (ui.nextDeadlineNanos() <= now) ui.dispatchDueDeadlines(now);
        @Nullable CommitSnapshot result = ui.commitFrame(now);
        syncDeadlineAlarm(ui.nextDeadlineNanos());
        if (ui.commitVersion() != before) {
            mirrorCoordinator.runEmbeddingHooks();
            pump.publish(Objects.requireNonNull(ui.lastScene()), active);
            var visual = pump.presentedVisualPose();
            if (hover != null) {
                ui.inputDispatcher().refreshHover(hover.x(), hover.y(), hover.kind(), host.nanoTime(),
                        presentedHits(visual), visual.pose());
            }
            feedback = visual;
            syncCursor(visual);
            imeCoordinator.onCommit(visual);
        } else {
            syncVisualFeedback(pump.presentedVisualPose());
        }
        if (active && (ui.hasPendingWork() || executor.isInline()
                && pump.hasActiveCompositionWork(host.nanoTime()))) surface.requestWakeup();
        return result;
    }

    /// Creates a separate UI writer with the owner's logical environment.
    public PopupSession openPopup(PopupAnchor anchor, Size logicalSize, Widget popupRoot) {
        return openPopupWithEnvironment(envCoordinator.rawEnvironment(), anchor, logicalSize, popupRoot);
    }

    /// Creates a separate UI writer inheriting {@code anchorOwner}'s local subtree environment overrides.
    public PopupSession openPopup(Widget anchorOwner, PopupAnchor anchor, Size logicalSize, Widget popupRoot) {
        Objects.requireNonNull(anchorOwner, "anchorOwner");
        var merged = Environment.mergeSurfaceOverrides(anchorOwner.environment(), envCoordinator.rawEnvironment());
        return openPopupWithEnvironment(merged, anchor, logicalSize, popupRoot);
    }

    /// Opens a popup window initialized with the given logical environment snapshot.
    private PopupSession openPopupWithEnvironment(Environment popupEnv, PopupAnchor anchor,
                                                  Size logicalSize, Widget popupRoot) {
        requireOpen();
        var popup = ownerWindow.createPopup(anchor, logicalSize);
        WindowHostSession child;
        try {
            child = new WindowHostSession(host, ownerWindow, popup, new UIRuntime(), presenter,
                    tracker, executor, controllerPolicy);
        } catch (RuntimeException | Error ex) {
            try (popup) { throw ex; }
        }
        var session = new PopupSession(this, child, popup, popups);
        router.reset();
        popups.add(session);
        // Disconnect owner IME before the popup attaches so shared native IME state is never clobbered.
        imeCoordinator.setSuspended(true);
        child.registration = session;
        child.mirrorCoordinator.borrowRemotePads(mirrorCoordinator.remotePads());
        child.modality = modality;
        child.glyphs = glyphs;
        child.envCoordinator.initializePopup(envCoordinator.background(), popup.metrics());
        try {
            mirrorCoordinator.propagatePopupOpened(popup, child, child.mirrorCoordinator);
            child.mount(popupRoot, popupEnv);
            return session;
        } catch (RuntimeException | Error ex) {
            try (session) { throw ex; }
        }
    }

    /// Current high-level window presentation mode.
    private WindowPresentationMode presentationMode = WindowPresentationMode.OVERLAPPED;
    /// Saved bounds restored when exiting {@link WindowPresentationMode#COMPACT_OVERLAY}.
    private @Nullable Rect savedOverlappedBounds;
    /// Saved titlebar mode restored when exiting {@link WindowPresentationMode#COMPACT_OVERLAY}.
    private @Nullable TitlebarMode savedTitlebarMode;
    /// Preferred footprint for {@link WindowPresentationMode#COMPACT_OVERLAY}.
    private Size compactOverlaySize = new Size(480f, 300f);

    /// Returns the current high-level presentation mode.
    public WindowPresentationMode presentationMode() {
        requireOpen();
        return presentationMode;
    }

    /// Requests a native rounded-corner preference on the backing window surface.
    public boolean setWindowCornerPreference(WindowCornerPreference preference) {
        requireOpen();
        Objects.requireNonNull(preference, "preference");
        @Nullable var cap = surface.queryCapability(WindowFrameStyleCapability.class);
        return cap != null && cap.setCornerPreference(preference);
    }

    /// Requests a native border color on the backing window surface (`null` restores OS default).
    public boolean setWindowBorderColor(@Nullable Color color) {
        requireOpen();
        @Nullable var cap = surface.queryCapability(WindowFrameStyleCapability.class);
        return cap != null && cap.setBorderColor(color);
    }

    /// Configures the logical window footprint requested when entering compact overlay mode.
    public void setCompactOverlaySize(Size size) {
        requireOpen();
        Objects.requireNonNull(size, "size");
        if (size.isEmpty()) throw new IllegalArgumentException("Compact overlay size must be positive");
        compactOverlaySize = size;
    }

    /// Transitions between overlapped, compact-overlay (always-on-top PiP), and full-screen modes.
    public void setPresentationMode(WindowPresentationMode mode) {
        requireOpen();
        Objects.requireNonNull(mode, "mode");
        if (presentationMode == mode) return;
        @Nullable var stateCap = surface.queryCapability(WindowStateCapability.class);
        @Nullable var overlayCap = surface.queryCapability(OverlayCapability.class);
        @Nullable var titlebarCap = surface.queryCapability(TitlebarCapability.class);
        @Nullable var placementCap = surface.queryCapability(WindowPlacementCapability.class);
        if (presentationMode == WindowPresentationMode.OVERLAPPED && mode == WindowPresentationMode.COMPACT_OVERLAY) {
            if (placementCap != null) {
                try {
                    savedOverlappedBounds = placementCap.screenBounds();
                } catch (RuntimeException ignored) {
                    savedOverlappedBounds = null;
                }
            }
            if (titlebarCap != null) savedTitlebarMode = titlebarCap.titlebarMode();
        }
        switch (mode) {
            case OVERLAPPED -> {
                if (stateCap != null && stateCap.windowState() == WindowState.FULLSCREEN) {
                    stateCap.setWindowState(WindowState.NORMAL);
                }
                if (overlayCap != null) overlayCap.setAlwaysOnTop(false);
                if (titlebarCap != null && savedTitlebarMode != null) {
                    titlebarCap.setTitlebarMode(savedTitlebarMode);
                    savedTitlebarMode = null;
                }
                if (placementCap != null && savedOverlappedBounds != null) {
                    placementCap.setScreenBounds(savedOverlappedBounds);
                    savedOverlappedBounds = null;
                }
            }
            case COMPACT_OVERLAY -> {
                if (stateCap != null && stateCap.windowState() == WindowState.FULLSCREEN) {
                    stateCap.setWindowState(WindowState.NORMAL);
                }
                if (overlayCap != null) overlayCap.setAlwaysOnTop(true);
                if (titlebarCap != null) titlebarCap.setTitlebarMode(TitlebarMode.MERGED);
                if (placementCap != null) {
                    Rect base = savedOverlappedBounds;
                    if (base == null) {
                        try {
                            base = placementCap.screenBounds();
                        } catch (RuntimeException ignored) {
                            base = new Rect(0f, 0f, compactOverlaySize.width(), compactOverlaySize.height());
                        }
                    }
                    placementCap.setScreenBounds(new Rect(base.x(), base.y(),
                            Math.min(compactOverlaySize.width(), Math.max(1f, base.width())),
                            Math.min(compactOverlaySize.height(), Math.max(1f, base.height()))));
                }
            }
            case FULL_SCREEN -> {
                if (overlayCap != null) overlayCap.setAlwaysOnTop(false);
                if (stateCap != null) stateCap.setWindowState(WindowState.FULLSCREEN);
            }
        }
        presentationMode = mode;
    }

    /// Installs or clears the application Back action. Return false to allow system navigation.
    public void setBackHandler(@Nullable BooleanSupplier handler) { requireOpen(); envCoordinator.setBackHandler(handler); }
    /// Closes only the deepest popup on the frontmost branch.
    boolean dismissPopup() {
        if (popups.isEmpty()) return false;
        popups.getLast().dismissTopmost();
        return true;
    }
    /// Rejects writes from outside the owner thread or after retirement.
    private void requireOpen() {
        ui.checkThread();
        if (closed) throw new IllegalStateException("Closed window session");
    }
    /// Defers synchronous OS reentry until the current batch or guarded phase finishes.
    private void whenIdle(Runnable callback) {
        if (closed) return;
        if (ui.currentPhase() == CommitPhase.IDLE) callback.run();
        else host.eventLoop().post(() -> whenIdle(callback));
    }
    /// An occluded host still commits input without scheduling visual work.
    void input(Runnable action) {
        whenIdle(() -> {
            ui.runEventBatch(action);
            if (ui.hasPendingWork()) {
                if (active) surface.requestWakeup();
                else commit();
            }
        });
    }

    /// Whether input to this session is currently blocked by an active modal window.
    public boolean isModalBlocked() { return modalBlocked; }

    /// Updates authoritative modal blocking, cancelling active gestures, popups, and IME when blocked.
    void setModalBlocked(boolean blocked, @Nullable Runnable attentionHandler) {
        modalAttentionHandler = blocked ? attentionHandler : null;
        if (modalBlocked == blocked) return;
        modalBlocked = blocked;
        if (blocked) {
            if (!popups.isEmpty()) for (var child : List.copyOf(popups)) child.close();
            hover = null;
            router.reset();
            if (pointerLock != null) pointerLock.setPointerLocked(false);
            imeCoordinator.setSuspended(true);
            if (!closed) {
                whenIdle(() -> {
                    if (closed || !modalBlocked) return;
                    ui.inputDispatcher().cancelAllInteractions();
                    ui.focusManager().suspendWindowFocus();
                    imeCoordinator.syncEditor();
                });
            }
        } else if (!closed) {
            if (popups.isEmpty()) imeCoordinator.setSuspended(false);
        }
    }

    /// Restores focus cleanly to this window after a blocking modal closes.
    void restoreFocusAfterModal() {
        if (closed || modalBlocked) return;
        whenIdle(() -> {
            if (closed || modalBlocked) return;
            windowFocused = true;
            router.focused = true;
            ui.focusManager().restoreWindowFocus();
            imeCoordinator.syncEditor();
        });
    }

    /// Uses the presented hit revision, keeping committed scrolling distinct from prediction.
    @Override public void onPointerEvent(HostPointerEvent event) {
        if (closed) return;
        if (modalBlocked) {
            if (event.action() == HostPointerAction.DOWN && modalAttentionHandler != null) {
                modalAttentionHandler.run();
            }
            return;
        }
        var visual = pump.presentedVisualPose();
        long version = visual == PresentedVisualPose.EMPTY ? pump.presented() : visual.commitVersion();
        @Nullable HitTestSnapshot hits = ui.hitTestSnapshot(version);
        var kind = switch (event.kind()) {
            case MOUSE -> PointerKind.MOUSE;
            case TOUCH -> PointerKind.TOUCH;
            case PEN -> PointerKind.PEN;
        };
        var action = switch (event.action()) {
            case DOWN -> PointerAction.DOWN;
            case MOVE -> PointerAction.MOVE;
            case UP -> PointerAction.UP;
            case CANCEL -> PointerAction.CANCEL;
            case ENTER -> PointerAction.ENTER;
            case LEAVE -> PointerAction.LEAVE;
            case SCROLL -> PointerAction.SCROLL;
            case MAGNIFY -> PointerAction.MAGNIFY;
            case ROTATE -> PointerAction.ROTATE;
        };
        var tool = switch (event.stylusTool()) {
            case NONE -> StylusTool.NONE;
            case TIP -> StylusTool.TIP;
            case ERASER -> StylusTool.ERASER;
        };
        var source = switch (event.scrollSource()) {
            case UNKNOWN -> ScrollSource.UNKNOWN;
            case WHEEL -> ScrollSource.WHEEL;
            case TRACKPAD -> ScrollSource.TRACKPAD;
            case CONTINUOUS -> ScrollSource.CONTINUOUS;
        };
        var phase = switch (event.scrollPhase()) {
            case NONE -> ScrollPhase.NONE;
            case MAY_BEGIN -> ScrollPhase.MAY_BEGIN;
            case BEGAN -> ScrollPhase.BEGAN;
            case CHANGED -> ScrollPhase.CHANGED;
            case ENDED -> ScrollPhase.ENDED;
            case CANCELLED -> ScrollPhase.CANCELLED;
        };
        var sample = new PointerEvent(event.pointerId(), kind, tool, action,
                event.logicalX(), event.logicalY(), event.pressure(),
                event.scrollDeltaX(), event.scrollDeltaY(), source, phase, event.preciseScroll(), event.momentumScroll(),
                event.button(), event.buttonsMask(),
                event.modifiersMask(), event.timestampNanos(), surface.surfaceGeneration(), version,
                0, hits == null ? 0 : hits.scrollEpoch(), event.gestureScale(), event.gestureRotationRadians(),
                event.tiltXRadians(), event.tiltYRadians(), event.twistRadians(),
                event.relativeDeltaX(), event.relativeDeltaY());
        input(() -> {
            if (action == PointerAction.DOWN && !popups.isEmpty()) {
                for (var child : List.copyOf(popups)) child.close();
            }
            router.pointer(kind, action, event.logicalX(), event.logicalY());
            ui.inputDispatcher().dispatch(sample, visual.pose());
            if (kind != PointerKind.TOUCH) {
                hover = action == PointerAction.LEAVE || action == PointerAction.CANCEL ? null : sample;
                if (feedback == visual) syncCursor(visual);
            }
            syncVisualFeedback(visual);
        });
    }

    /// Follows independent frames at existing UI synchronization points, without posting a commit.
    private void syncVisualFeedback(PresentedVisualPose visual) {
        if (feedback == visual) return;
        feedback = visual;
        syncCursor(visual);
        imeCoordinator.onVisualPoseChanged(visual);
    }

    /// Capture wins over geometry until release; gamepad mode hides the cursor when enabled.
    private void syncCursor(PresentedVisualPose visual) {
        if (cursor == null || isPointerLocked()) return;
        CursorShape next;
        if (hideCursorInGamepadMode && modality == InputModality.GAMEPAD) {
            next = CursorShape.NONE;
        } else {
            next = CursorShape.DEFAULT;
            var drag = ui.dragManager();
            if (drag.isDragging().peek()) {
                next = drag.activeEffect().toCursorShape();
            } else {
                @Nullable var hits = presentedHits(visual);
                if (hover != null && hits != null) {
                    @Nullable var capture = ui.inputDispatcher().capturedTarget(hover.pointerId());
                    @Nullable var entry = capture == null
                            ? hits.hitTest(hover.x(), hover.y(), hover.kind(), visual.pose())
                            : hits.entry(capture.widget(), capture.partId());
                    if (entry != null && entry.widget().isMounted() && entry.mountId().equals(entry.widget().mountId())) {
                        next = entry.widget().cursorShape(entry.partId(), entry.disabled(), capture != null);
                    }
                }
            }
        }
        if (next != lastCursor) {
            cursor.setCursor(next);
            lastCursor = next;
        }
    }

    /// Resumes owner IME binding once no owned popup remains open.
    void resumeIMEIfIdle() {
        if (!closed && popups.isEmpty()) imeCoordinator.setSuspended(false);
    }

    /// Printable text may arrive separately from its physical transition.
    @Override public void onKeyEvent(HostKeyEvent event) {
        if (closed || modalBlocked) return;
        if (!popups.isEmpty()) {
            popups.getLast().deliverKeyEvent(event);
            return;
        }
        var physical = SessionIMECoordinator.physicalKey(event);
        @Nullable var logical = event.logicalCharacter() != null && !event.logicalCharacter().isEmpty()
                ? LogicalKey.of(event.logicalCharacter())
                : (physical != PhysicalKey.UNKNOWN ? LogicalKey.named(physical) : null);
        @Nullable var shifted = event.shiftedLogicalCharacter() != null && !event.shiftedLogicalCharacter().isEmpty()
                ? LogicalKey.of(event.shiftedLogicalCharacter())
                : null;
        var action = switch (event.action()) {
            case DOWN -> KeyAction.DOWN;
            case UP -> KeyAction.UP;
            case REPEAT -> KeyAction.REPEAT;
        };
        var key = new KeyEvent(action,
                physical, logical, shifted, event.altGraph(),
                event.text(), event.modifiersMask(), event.timestampNanos());
        input(() -> {
            // Text editors already insert a space on physical SPACE.
            if (event.virtualKeyCode() == 0 && " ".equals(event.text()) && imeCoordinator.focusedEditor() != null) {
                return;
            }
            modality(InputModality.MOUSE_KEYBOARD, null);
            if (!imeCoordinator.handleShortcut(key)) {
                boolean escape = registration != null && key.action() == KeyAction.DOWN
                        && key.physicalKey() == PhysicalKey.ESCAPE;
                boolean handled = escape
                        ? ui.inputDispatcher().dispatchConsumed(key)
                        : ui.inputDispatcher().dispatch(key);
                if (escape && !handled) cancelPopup();
            }
        });
    }

    /// Whether the native surface has keyboard focus.
    public boolean isWindowFocused() { return windowFocused; }

    /// Saves the active mount across deactivation and cancels pointer gestures.
    @Override public void onFocusChanged(boolean focused) {
        if (modalBlocked && focused) return;
        if (!focused && pointerLock != null) pointerLock.setPointerLocked(false);
        if (windowFocused == focused) return;
        windowFocused = focused;
        router.focused = focused;
        if (!focused) router.reset();
        input(() -> {
            envCoordinator.updateWindowFocused(focused);
            if (focused) ui.focusManager().restoreWindowFocus();
            else {
                hover = null;
                ui.cancelPendingKeySequence();
                ui.inputDispatcher().cancelAllInteractions();
                ui.focusManager().suspendWindowFocus();
            }
            imeCoordinator.syncEditor();
            for (var listener : List.copyOf(focusListeners)) listener.accept(focused);
        });
    }

    /// Applies new client geometry and schedules a repaint even inside a modal resize loop.
    @Override public void onMetricsChanged(SurfaceMetrics metrics) {
        whenIdle(() -> {
            long gen = surface.surfaceGeneration();
            if (gen != ui.surfaceGeneration()) ui.updateSurfaceGeneration(gen);
            if (!popups.isEmpty()) for (var child : List.copyOf(popups)) child.close();
            envCoordinator.configure(metrics, true);
            mirrorCoordinator.notifyMetricsChanged(metrics);
            if (active && ui.hasPendingWork()) surface.requestWakeup();
        });
    }

    /// Suspends visual scheduling while hidden and refreshes the latest scene on resume.
    @Override public void onLifecycleChanged(SurfaceLifecycleState state) {
        whenIdle(() -> {
            active = state == SurfaceLifecycleState.ACTIVE;
            if (active) pump.invalidateDamage();
            if (!active) router.reset();
            if (state == SurfaceLifecycleState.CLOSED) close();
            if (state == SurfaceLifecycleState.HIBERNATED && !hibernated) {
                hibernated = true;
                pump.hibernate();
            }
            pump.setActive(active);
            if (active) {
                hibernated = false;
                ui.requestCommit(DirtyDomain.PAINT);
                surface.requestWakeup();
            }
        });
    }

    /// Allows paint messages inside a platform modal loop to drive pending work immediately.
    @Override public void onPaintRequested() {
        whenIdle(() -> {
            if (!active) return;
            long before = ui.commitVersion();
            if (ui.hasPendingWork()) {
                commit();
            } else if (executor.isInline() && pump.hasActiveCompositionWork(host.nanoTime())) {
                pump.tickComposition(host.nanoTime());
                syncVisualFeedback(pump.presentedVisualPose());
                if (pump.hasActiveCompositionWork(host.nanoTime())) surface.requestWakeup();
                return;
            }
            if (ui.commitVersion() == before && ui.lastScene() != null && pump.presented() == 0) {
                pump.republishIfUnpresented(Objects.requireNonNull(ui.lastScene()));
            }
            syncVisualFeedback(pump.presentedVisualPose());
        });
    }

    /// Executes the selected close policy outside any active UI phase.
    @Override public void onCloseRequested() {
        if (modalBlocked) {
            if (modalAttentionHandler != null) modalAttentionHandler.run();
            return;
        }
        whenIdle(closeHandler);
    }

    /// Retires all child renderers even when one presenter or disposal callback fails.
    private void closeChildren() {
        @Nullable Throwable failure = null;
        for (var child : List.copyOf(popups)) {
            try { child.close(); }
            catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Drains the renderer, disposes mounts, releases fenced resources, then destroys the window.
    @Override @SuppressWarnings("try")
    public void close() {
        if (closed) return;
        if (ui.currentPhase() != CommitPhase.IDLE ||
                popups.stream().anyMatch(child -> child.runtime().currentPhase() != CommitPhase.IDLE)) {
            host.eventLoop().post(this::close);
            return;
        }
        closed = true;
        feedback = PresentedVisualPose.EMPTY;
        detachDeadlineAlarm();
        ui.setWorkPendingListener(null);
        if (registration != null) registration.detach();
        @Nullable Throwable failure = null;
        try (surface; Cleanup release = pump::releasePins; ui;
             Cleanup detach = mirrorCoordinator::detachObserver; pump;
             Cleanup children = this::closeChildren; accessibility;
             Cleanup subscriptions = envCoordinator::detachSubscriptions;
             Cleanup changes = envCoordinator::detachClipboard;
             Cleanup controllers = this::detachControllers) {
            boolean surfaceClosed = surface.lifecycleState() == SurfaceLifecycleState.CLOSED;
            mirrorCoordinator.detachDropTargets(surfaceClosed);
            imeCoordinator.close(surfaceClosed);
            if (pointerLock != null) {
                pointerLock.setPointerLockListener(null);
                if (!surfaceClosed) pointerLock.setPointerLocked(false);
            }
            if (!surfaceClosed) surface.setEventListener(null);
        } catch (RuntimeException | Error ex) {
            failure = ex;
        } finally {
            if (registration != null) registration.resumeParentIME();
            envCoordinator.clearBackHandler();
            focusListeners.clear();
            var listeners = List.copyOf(closeListeners);
            closeListeners.clear();
            for (var listener : listeners) {
                try { listener.run(); }
                catch (RuntimeException | Error ex) {
                    if (failure == null) failure = ex;
                    else if (failure != ex) failure.addSuppressed(ex);
                }
            }
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Latest snapshot delivered by the host.
    public SystemPowerState systemPowerState() { return envCoordinator.systemPowerState(); }
    /// Replaces the application callback without affecting environment propagation.
    public void setPowerStateListener(@Nullable Consumer<SystemPowerState> listener) { requireOpen(); envCoordinator.setPowerStateListener(listener); }
    /// Subscribes until the returned removal action runs or this session closes.
    public Runnable observeClipboardChanges(Runnable listener) { requireOpen(); return envCoordinator.observeClipboardChanges(listener); }
    /// Local driver, when available.
    public @Nullable ControllerCapability controllerCapability() { return pads.capability; }
    /// Only the frontmost popup receives its owner's navigation.
    boolean acceptsNavigation() { return active && popups.isEmpty() && (registration == null || registration.frontmost()); }
    /// Dismisses an unhandled popup cancel after the active event batch.
    void cancelPopup() { if (registration != null) host.eventLoop().post(registration::close); }
    /// Dispatches a window-level Back intent through popups, Escape overlays, LIFO backStack, and backHandler.
    boolean dispatchBack() {
        if (closed) return false;
        if (registration != null) {
            cancelPopup();
            return true;
        }
        return Boolean.TRUE.equals(envCoordinator.dispatchBack(true));
    }
    /// Host clock for analog navigation.
    long controllerTime() { return host.nanoTime(); }
    /// Returns the per-window registry binding device channels to declarative navigation groups.
    public org.glavo.oruto.core.focus.DeviceNavigationBindings navigationBindings() {
        return navigationBindings;
    }

    /// Synchronizes group ring styles and clears detached cursors when bindings change.
    private void onNavigationBindingsChanged(org.glavo.oruto.core.focus.@Nullable NavigationGroupId group) {
        if (group != null) {
            var fm = ui.focusManager();
            fm.setGroupRingStyle(group, navigationBindings.ringStyle(group));
            if (!navigationBindings.hasBindingsFor(group)) {
                fm.clearGroupCursor(group);
            }
        }
        router.onBindingsChanged();
    }

    /// Combined local and interactive mirror snapshot.
    public @Unmodifiable List<ControllerInfo> connectedControllers() { return mirrorCoordinator.connectedControllers(); }
    /// Reactive snapshot of connected local and interactive mirror controllers.
    public ReadableSignal<@Unmodifiable List<ControllerInfo>> connectedControllersSignal() {
        return connectedControllersSignal;
    }
    /// Publishes the latest connected controller snapshot to reactive observers.
    void syncConnectedControllers() {
        // Initial HID attach callbacks can fire synchronously before mirrorCoordinator is constructed.
        if (mirrorCoordinator == null) return;
        var next = mirrorCoordinator.connectedControllers();
        if (!connectedControllersSignal.peek().equals(next)) {
            connectedControllersSignal.set(next);
        }
    }
    /// Selects the driver owning a feedback request.
    public @Nullable ControllerCapability driverFor(long id) { return mirrorCoordinator.driverFor(id); }
    /// Most recent input family.
    public InputModality inputModality() { return modality; }
    /// Active controller prompt family.
    public ControllerGlyphStyle controllerGlyphStyle() { return glyphs; }
    /// Receives prompt changes including active glyph changes.
    public void setInputModalityListener(@Nullable Consumer<InputModality> listener) { requireOpen(); modalityListener = listener; }
    /// Active confirm-button policy.
    public ConfirmButtonPolicy confirmButtonPolicy() { return router.policy; }
    /// Selects the physical confirm button policy and syncs {@link Environment#CONFIRM_BUTTON_POLICY}.
    public void setConfirmButtonPolicy(ConfirmButtonPolicy policy) {
        requireOpen();
        router.policy = Objects.requireNonNull(policy);
        envCoordinator.updateConfirmButtonPolicy(policy);
    }
    /// Returns the active controller deadzone, repeat, trigger, and scroll tuning profile.
    public ControllerInputProfile controllerInputProfile() { return router.profile; }
    /// Applies a new controller tuning profile across active devices.
    public void setControllerInputProfile(ControllerInputProfile profile) {
        requireOpen();
        router.setProfile(Objects.requireNonNull(profile));
    }
    /// Returns the latest immutable controller input state snapshot for {@code controllerId}, or {@code null}.
    public @Nullable GamepadState gamepadState(long controllerId) {
        requireOpen();
        return router.state(controllerId);
    }
    /// Plays a semantic haptic cue on {@code controllerId} when supported by its backing driver.
    public boolean triggerHaptic(long controllerId, HapticCue cue) {
        requireOpen();
        return router.triggerHaptic(controllerId, cue);
    }
    /// Plays a semantic haptic cue on the last active controller when supported.
    public boolean triggerHaptic(HapticCue cue) {
        requireOpen();
        return router.triggerHaptic(cue);
    }
    /// Observes input in addition to built-in navigation.
    public void setControllerListener(@Nullable ControllerListener listener) { requireOpen(); router.observer = listener; }
    /// Disables defaults for application-controlled gameplay.
    public void setControllerNavigationEnabled(boolean enabled) { requireOpen(); router.enabled = enabled; router.reset(); }
    /// Opts into confirmation and boundary feedback.
    public void setControllerHapticsEnabled(boolean enabled) { requireOpen(); router.haptics = enabled; }
    /// Returns whether the mouse cursor is automatically hidden in {@link InputModality#GAMEPAD} mode.
    public boolean hideCursorInGamepadMode() { requireOpen(); return hideCursorInGamepadMode; }
    /// Enables or disables automatic cursor hiding in {@link InputModality#GAMEPAD} mode.
    public void setHideCursorInGamepadMode(boolean enabled) {
        requireOpen();
        if (hideCursorInGamepadMode == enabled) return;
        hideCursorInGamepadMode = enabled;
        syncCursor(pump.presentedVisualPose());
    }
    /// Publishes prompt changes in the current event batch and updates cursor visibility immediately.
    void modality(InputModality next, @Nullable ControllerGlyphStyle style) {
        if (next == modality && (style == null || style == glyphs)) return;
        modality = next;
        if (style != null) glyphs = style;
        if (next != InputModality.GAMEPAD) router.reset();
        envCoordinator.updateModality(next, glyphs);
        syncCursor(pump.presentedVisualPose());
        if (modalityListener != null) modalityListener.accept(next);
    }
    /// Stops repeated navigation before closing surfaces.
    private void detachControllers() {
        router.reset();
        router.clearSlots();
        mirrorCoordinator.detachRemotePads(registration == null);
        controllerScope.close();
        pads.remove(router);
        if (!connectedControllersSignal.peek().isEmpty()) {
            connectedControllersSignal.set(List.of());
        }
    }
    /// Popups borrow the owner's controller stream without owning a subscription.
    void borrowControllers(@Nullable ControllerCapability capability) {
        router.reset();
        mirrorCoordinator.borrowRemotePads(capability);
        syncConnectedControllers();
    }
    /// Host for engine provider selection.
    public PlatformHost platformHost() { return host; }
    /// Optional native slot factory for this window.
    public @Nullable NativeViewHostCapability nativeViews() { return surface.queryCapability(NativeViewHostCapability.class); }
    /// Runs after layout publication. The returned action removes this hook.
    public Runnable observeEmbedding(Runnable hook) {
        requireOpen();
        return mirrorCoordinator.observeEmbedding(hook);
    }
    /// Registers both external planes for the mount lifetime.
    public Runnable registerExternalSurface(ExternalSurfaceChannel channel) {
        requireOpen();
        return mirrorCoordinator.registerExternalSurface(channel);
    }
    /// Resolves an immutable view or popup snapshot on a rendering thread.
    public @Nullable ExternalPixelFrame resolveExternalPixelFrame(ExternalSurfaceId id) { return mirrorCoordinator.resolveExternalPixelFrame(id); }
    /// Transfers the GPU lease for an accelerated main view.
    public @Nullable ExternalSharedFrame resolveExternalSharedFrame(ExternalSurfaceId id) { return mirrorCoordinator.resolveExternalSharedFrame(id); }
    /// Resolves an offscreen hardware Z-buffered 3D frame descriptor for an accelerated main view.
    public @Nullable External3DFrame resolveExternal3DFrame(ExternalSurfaceId id) { return mirrorCoordinator.resolveExternal3DFrame(id); }
    /// Returns a cleanup handle for presenters that run outside the UI thread or outlive the window.
    public External3DResources external3DResources() {
        requireOpen();
        return mirrorCoordinator;
    }
    /// Releases cached GPU 3D resources on the UI thread for an inline presenter.
    public void releaseExternal3DResources(long deviceGeneration) {
        requireOpen();
        mirrorCoordinator.releaseExternal3DResources(deviceGeneration);
    }
    /// Drains retired producers on the UI thread for an inline presenter.
    public void drainRetiredExternal3D(long deviceGeneration) {
        requireOpen();
        mirrorCoordinator.drainRetiredExternal3D(deviceGeneration);
    }
    /// Sets the geometry destination before mounting child views.
    public void setNativeViewMirror(Surface mirror) { requireOpen(); mirrorCoordinator.setNativeViewMirror(mirror); }
    /// Geometry-only mirror slot provider.
    public @Nullable NativeViewHostCapability nativeViewMirror() { return mirrorCoordinator.nativeViewMirror(); }
    /// Physical pixel scale of the current host surface.
    public float surfaceScaleFactor() { return surface.metrics().scaleFactor(); }
    /// Whether the attached host surface advertises a native IME capability.
    public boolean hasNativeIME() { return imeCoordinator.hasNativeIME(); }
    /// Updates language, inline direction and control font fallback without replacing the mounted root.
    public void setLocale(Locale locale, TextDirection direction, FontFallbackChain fonts) {
        setLocale(locale, direction, envCoordinator.rawEnvironment().get(Environment.WRITING_MODE), fonts);
    }
    /// Updates the reading axes and language together, including for subsequently opened popups.
    public void setLocale(Locale locale, TextDirection direction, WritingMode mode, FontFallbackChain fonts) {
        requireOpen();
        envCoordinator.setLocale(locale, direction, mode, fonts);
    }
    /// Overlays updated base environment bindings while preserving host-owned surface bindings.
    void updateBaseEnvironment(Environment overrides) { envCoordinator.updateBaseEnvironment(overrides); }

    /// Optional relative mouse input.
    private final @Nullable PointerLockCapability pointerLock;

    /// Whether the platform has confirmed pointer lock.
    public boolean isPointerLocked() { return !closed && pointerLock != null && pointerLock.isPointerLocked(); }

    /// Requests relative mouse input while focused or releases it.
    public boolean setPointerLocked(boolean locked) {
        requireOpen();
        return pointerLock != null && (!locked || windowFocused) && pointerLock.setPointerLocked(locked);
    }

    /// Reapplies the hovered cursor when the native cursor becomes visible.
    private void pointerLockChanged(boolean locked) {
        if (!closed && !locked && cursor != null) {
            lastCursor = CursorShape.DEFAULT;
            cursor.setCursor(lastCursor);
            syncCursor(pump.presentedVisualPose());
        }
    }

    /// Registers a nested Back action before the application fallback. Run the result to unsubscribe.
    public Runnable pushBackHandler(BooleanSupplier handler) {
        requireOpen();
        return envCoordinator.pushBackHandler(handler);
    }
}
