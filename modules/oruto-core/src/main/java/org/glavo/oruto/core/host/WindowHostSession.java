package org.glavo.oruto.core.host;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.spi.ime.ImeAnchor;
import org.glavo.oruto.spi.surface.PresentationCapabilities;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.core.input.InputModality;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.SystemPowerCapability;
import org.glavo.oruto.spi.host.SystemPowerState;
import org.glavo.oruto.spi.ime.ImeInputOptions;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.CommitSnapshot;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.SubpixelLayoutResolver;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ScrollPhase;
import org.glavo.oruto.core.input.ScrollSource;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.ime.ImeInputCapability;
import org.glavo.oruto.spi.ime.ImeInputMode;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.surface.DropEffect;
import org.glavo.oruto.spi.surface.DropTargetCapability;
import org.glavo.oruto.spi.surface.DropTargetHandler;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.CursorCapability;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Owns one UI writer and surface on the platform thread. Register all scene resources
/// with the shared tracker before mounting. The caller retains ownership of the platform host.
@SuppressWarnings("exports")
@NotNullByDefault
public final class WindowHostSession implements AutoCloseable, SurfaceEventListener {
    /// Routes Back to the most recently opened eligible window.
    private static final SharedCapabilitySubscription<SystemBackCapability, Supplier<@Nullable Boolean>> BACK_SUBS =
            new SharedCapabilitySubscription<>(group -> () -> {
                for (var action : group.reversed()) {
                    @Nullable var handled = action.get();
                    if (handled != null) return handled;
                }
                return false;
            }, (back, listener) -> back.setBackHandler(listener == null ? null : () -> Boolean.TRUE.equals(listener.get())));
    /// Releases this window's share of the host callback.
    private final Runnable unsubscribeBack;
    /// Application navigation after transient surfaces have had first refusal.
    private @Nullable BooleanSupplier backHandler;

    /// Shares one native preference listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<SystemAppearanceCapability, Consumer<SystemAppearance>> APPEARANCE_SUBS =
            new SharedCapabilitySubscription<>(group -> value -> group.forEach(cb -> cb.accept(value)),
                    SystemAppearanceCapability::setListener);
    /// Shares one native power listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<SystemPowerCapability, Consumer<SystemPowerState>> POWER_SUBS =
            new SharedCapabilitySubscription<>(group -> value -> group.forEach(cb -> cb.accept(value)),
                    SystemPowerCapability::setListener);
    /// Shares one native clipboard listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<ClipboardCapability, Runnable> CLIPBOARD_SUBS =
            new SharedCapabilitySubscription<>(group -> () -> group.forEach(Runnable::run),
                    ClipboardCapability::setChangeListener);
    /// Shares one display-topology listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<DisplayTopologyCapability, Runnable> TOPOLOGY_SUBS =
            new SharedCapabilitySubscription<>(group -> () -> group.forEach(Runnable::run),
                    DisplayTopologyCapability::setListener);

    /// Per-window embedding context, also replaced when mounting a popup.
    public static final EnvironmentKey<@Nullable WindowHostSession> CURRENT = EnvironmentKey.of(() -> null);
    /// Render-thread lookups by stable external identity.
    private final java.util.Map<ExternalSurfaceId, ExternalSurfaceChannel> externalChannels =
            new java.util.concurrent.ConcurrentHashMap<>();
    /// Retired 3D producers awaiting device-resource release on the render thread.
    private final java.util.concurrent.ConcurrentLinkedQueue<External3dProducer> retired3d =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    /// Commit-time hooks for native placement and focus.
    private final java.util.List<Runnable> embeddingHooks = new java.util.ArrayList<>();

    /// Window-local controller state.
    private final ControllerRouter router = new ControllerRouter(this);
    /// Shared by this window and its popups.
    private final ControllerSelectionPolicy controllerPolicy;
    /// Shared hardware subscription.
    private final ControllerSubscriptions pads;
    /// Ticker lifetime survives root replacement.
    private final org.glavo.oruto.base.reactive.EffectScope controllerScope = new org.glavo.oruto.base.reactive.EffectScope();
    /// Optional interactive mirror input.
    private @Nullable ControllerCapability remotePads;
    /// Current prompt mode.
    private InputModality modality = InputModality.MOUSE_KEYBOARD;
    /// Active device glyphs.
    private ControllerGlyphStyle glyphs = ControllerGlyphStyle.GENERIC;
    /// Application prompt observer.
    private @Nullable Consumer<InputModality> modalityListener;

    /// A cleanup step with unchecked failures, ordered by try-with-resources.
    @FunctionalInterface
    @NotNullByDefault
    private interface Cleanup extends AutoCloseable {
        /// Performs the step even if an earlier step failed.
        @Override void close();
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

    /// Optional replication target shared with owned popups.
    private @Nullable SurfaceObserver observer;

    /// Installs an observer for future geometry and child changes.
    public void setSurfaceObserver(@Nullable SurfaceObserver observer) {
        requireOpen();
        this.observer = observer;
    }

    /// Owner of the clock and event queue.
    private final PlatformHost host;
    /// Host window owning this surface and any nested popups.
    private final WindowSurface ownerWindow;
    /// Primary or anchored target.
    private final Surface surface;
    /// Last composition sample used for native cursor and editor feedback.
    private PresentedVisualPose feedback = PresentedVisualPose.EMPTY;
    /// Optional feedback for hover-capable pointers.
    private final @Nullable CursorCapability cursor;
    /// Last non-touch sample inside the surface, for stationary pointers during commits.
    private @Nullable PointerEvent hover;
    /// Most recent shape sent to the surface.
    private CursorShape lastCursor = CursorShape.DEFAULT;
    /// Single-writer widget tree.
    private final UiRuntime ui;
    /// Shared with owned popups.
    private final SurfacePresenter presenter;
    /// Resource lifetimes shared across the window family.
    private final ResourceLifecycleTracker tracker;
    /// Execution policy inherited by popups.
    private final RenderExecutor executor;
    /// Outstanding frame ownership and completion.
    private final FramePump pump;
    /// Optional native services inherited by this editing surface.
    private final @Nullable ClipboardCapability clipboard;
    /// Input context of this surface.
    private final @Nullable ImeInputCapability ime;
    /// Lazily subscribed semantic adapter.
    private final @Nullable HostAccessibility accessibility;
    /// Field owning the native composition session.
    private @Nullable TextInputClient editor;
    /// Mode used to associate the current context.
    private @Nullable ImeInputOptions imeOptions;
    /// Optional host shell service.
    private final @Nullable DesktopLaunchCapability desktop;
    /// Detaches the host subscription.
    private final Runnable unsubscribePower;
    /// Last delivered snapshot.
    private SystemPowerState powerState;
    /// Optional application callback.
    private @Nullable Consumer<SystemPowerState> powerListener;
    /// Outstanding clipboard subscriptions owned by this session.
    private final List<Runnable> clipboardRemovals = new ArrayList<>();
    /// Live owned sessions.
    private final List<PopupSession> popups = new ArrayList<>();
    /// Host preferences and the application's optional observer.
    private final @Nullable SystemAppearanceCapability appearance;
    /// Optional display topology for live refresh, subpixel, and medium resolution.
    private final @Nullable DisplayTopologyCapability topology;
    /// Releases this window's share of the topology listener.
    private final Runnable unsubscribeTopology;
    /// Releases this window's share of the native listener.
    private final Runnable unsubscribe;
    /// Application callback invoked inside a UI event batch.
    private @Nullable Consumer<SystemAppearance> appearanceListener;
    /// Explicit medium override bypassing display-reported medium.
    private @Nullable DisplayMedium displayMediumOverride;
    /// Explicit subpixel override bypassing automatic resolution.
    private @Nullable SubpixelLayout subpixelLayoutOverride;
    /// Effective display medium published to the environment.
    private DisplayMedium activeDisplayMedium = DisplayMedium.STANDARD;
    /// Effective subpixel layout published to the environment.
    private SubpixelLayout activeSubpixelLayout = SubpixelLayout.NONE;
    /// Last subpixel layout delivered to the presenter, or null if untouched.
    private @Nullable SubpixelLayout configuredSubpixel;
    /// Last glyph hinting mode delivered to the presenter, or null if untouched.
    private @Nullable GlyphHintingMode configuredHinting;
    /// Optional observer notified when the active display medium changes.
    private @Nullable Consumer<DisplayMedium> displayMediumListener;
    /// Optional native drop registration owned by this session.
    private @Nullable DropTargetCapability dropTarget;
    /// Optional browser editor and drop target, detached with the last controller.
    private @Nullable ImeInputCapability remoteIme;
    /// Remote drop forwarding is enabled only while explicitly attached.
    private @Nullable DropTargetCapability remoteDrop;
    /// Shared guarded dispatch for native and browser drops.
    private @Nullable DropTargetHandler dropDispatch;
    /// Suppresses repeated trims while the surface remains asleep.
    private boolean hibernated;
    /// Root bindings inherited by popups.
    private Environment environment = Environment.empty();
    /// Clear color retained across changes to physical scale.
    private Color background = Color.WHITE;
    /// User policy for a native close request.
    private Runnable closeHandler = this::close;
    /// Observers notified once after this session finishes closing.
    private final List<Runnable> closeListeners = new ArrayList<>();
    /// Observers notified when native window focus changes.
    private final List<Consumer<Boolean>> focusListeners = new ArrayList<>();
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
    public WindowHostSession(PlatformHost host, WindowSurface window, UiRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderThreadingMode mode) {
        this(host, window, runtime, presenter, tracker, mode, ControllerSelectionPolicy.automatic());
    }

    /// Takes ownership using the specified controller driver policy.
    public WindowHostSession(PlatformHost host, WindowSurface window, UiRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderThreadingMode mode, ControllerSelectionPolicy policy) {
        this(host, window, runtime, presenter, tracker, RenderExecutor.fromMode(mode), policy);
    }

    /// Attaches a surface with a borrowed scheduling policy and automatic controller selection.
    public WindowHostSession(PlatformHost host, WindowSurface window, UiRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderExecutor executor) {
        this(host, window, runtime, presenter, tracker, executor, ControllerSelectionPolicy.automatic());
    }

    /// Attaches a surface with explicit presentation and controller policies.
    public WindowHostSession(PlatformHost host, WindowSurface window, UiRuntime runtime, SurfacePresenter presenter,
                             ResourceLifecycleTracker tracker, RenderExecutor executor, ControllerSelectionPolicy policy) {
        this(host, window, window, runtime, presenter, tracker, executor, policy);
    }

    /// Configures a new writer for either a primary window or a popup.
    private WindowHostSession(PlatformHost host, WindowSurface ownerWindow, Surface surface, UiRuntime runtime,
                              SurfacePresenter presenter, ResourceLifecycleTracker tracker, RenderExecutor executor,
                              ControllerSelectionPolicy policy) {
        controllerPolicy = Objects.requireNonNull(policy);
        this.host = Objects.requireNonNull(host);
        if (!host.eventLoop().isPlatformThread()) throw new IllegalStateException("Expected platform thread");
        this.ownerWindow = Objects.requireNonNull(ownerWindow);
        this.surface = Objects.requireNonNull(surface);
        cursor = surface.queryCapability(CursorCapability.class);
        this.ui = Objects.requireNonNull(runtime);
        this.presenter = Objects.requireNonNull(presenter);
        this.tracker = Objects.requireNonNull(tracker);
        this.executor = Objects.requireNonNull(executor);
        active = surface.lifecycleState() == SurfaceLifecycleState.ACTIVE;
        ui.bindSurfaceGeneration(surface.surfaceGeneration());
        @Nullable var hostTopology = host.queryCapability(DisplayTopologyCapability.class);
        topology = hostTopology != null ? hostTopology : ownerWindow.queryCapability(DisplayTopologyCapability.class);
        configure(surface.metrics(), false);
        desktop = host.queryCapability(DesktopLaunchCapability.class);
        @Nullable var power = host.queryCapability(SystemPowerCapability.class);
        powerState = power == null ? SystemPowerState.UNKNOWN : power.currentPowerState();
        appearance = host.queryCapability(SystemAppearanceCapability.class);
        clipboard = host.queryCapability(ClipboardCapability.class);
        ime = surface.queryCapability(ImeInputCapability.class);
        @Nullable var bridge = surface.queryCapability(AccessibilityCapability.class);
        pump = new FramePump(surface, presenter, tracker, executor, false, host::nanoTime,
                surface::compositionIntervalNanos, () -> true);
        pump.setActive(active);
        @Nullable HostAccessibility createdAccessibility = null;
        @Nullable Runnable backUnsub = null;
        @Nullable Runnable powerUnsub = null;
        @Nullable Runnable appearanceUnsub = null;
        @Nullable Runnable topologyUnsub = null;
        boolean listenerInstalled = false;
        try {
            ui.setMonotonicClock(host::nanoTime);
            ui.setVisualPoseSupplier(this::presentedVisualPose);
            ui.setDeadlineWakeupListener(this::syncDeadlineAlarm);
            ui.setWorkPendingListener(this::scheduleWakeup);
            if (controllerPolicy != ControllerSelectionPolicy.disabled()) ui.addTicker(controllerScope, router);
            surface.setEventListener(this);
            listenerInstalled = true;
            createdAccessibility = bridge == null ? null : new HostAccessibility(this, bridge);
            accessibility = createdAccessibility;
            if (ime != null) {
                ui.focusManager().setFocusListener(this::syncEditor);
                ime.setActive(false, ImeInputMode.TEXT);
            }
            powerUnsub = power == null ? () -> {} : POWER_SUBS.observe(power, value -> input(() -> {
                if (value.equals(powerState)) return;
                powerState = value;
                environment = environment.with(Environment.SYSTEM_POWER, value);
                if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
                if (powerListener != null) powerListener.accept(value);
            }));
            unsubscribePower = powerUnsub;
            appearanceUnsub = appearance == null ? () -> {} : APPEARANCE_SUBS.observe(appearance, value ->
                    input(() -> {
                        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment(value));
                        if (appearanceListener != null) appearanceListener.accept(value);
                    }));
            unsubscribe = appearanceUnsub;
            topologyUnsub = topology == null ? () -> {} : TOPOLOGY_SUBS.observe(topology,
                    () -> whenIdle(this::onDisplayTopologyChanged));
            unsubscribeTopology = topologyUnsub;
            @Nullable var back = surface == ownerWindow ? host.queryCapability(SystemBackCapability.class) : null;
            backUnsub = back == null ? () -> {} : BACK_SUBS.observe(back, this::systemBack);
            unsubscribeBack = backUnsub;
            pads = ControllerSubscriptions.attach(host, router, controllerPolicy);
        } catch (RuntimeException | Error ex) {
            if (backUnsub != null) backUnsub.run();
            if (topologyUnsub != null) topologyUnsub.run();
            if (appearanceUnsub != null) appearanceUnsub.run();
            if (powerUnsub != null) powerUnsub.run();
            if (ime != null) ui.focusManager().setFocusListener(null);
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
            try {
                ui.dispatchDueDeadlines(host.nanoTime());
            } finally {
                syncDeadlineAlarm(ui.nextDeadlineNanos());
            }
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

    /// Registers a listener invoked once after this session completes closing.
    public void addCloseListener(Runnable listener) {
        Objects.requireNonNull(listener);
        if (closed) {
            listener.run();
            return;
        }
        closeListeners.add(listener);
    }

    /// Removes a previously registered close listener.
    public void removeCloseListener(Runnable listener) {
        closeListeners.remove(listener);
    }

    /// Registers a listener notified when native window focus changes.
    public void addFocusListener(Consumer<Boolean> listener) {
        requireOpen();
        focusListeners.add(Objects.requireNonNull(listener));
    }

    /// Removes a previously registered focus listener.
    public void removeFocusListener(Consumer<Boolean> listener) {
        focusListeners.remove(listener);
    }

    /// Scheduling policy shared with this window's popup surfaces.
    public RenderExecutor renderExecutor() { return executor; }

    /// Writer of this window's logical commits.
    public UiRuntime runtime() {
        return ui;
    }

    /// Runs between presentations and requests a full repaint even after a failed mutation.
    public void runOnPresentBarrier(Runnable action) {
        requireOpen();
        if (ui.currentPhase() != CommitPhase.IDLE || popups.stream().anyMatch(
                popup -> popup.runtime().currentPhase() != CommitPhase.IDLE)) {
            throw new IllegalStateException("Presentation changes require an idle UI");
        }
        try {
            pump.runBarrier(Objects.requireNonNull(action));
        } finally {
            ui.requestCommit(DirtyDomain.PAINT);
            if (active) surface.requestWakeup();
        }
    }

    /// Last displayed composition overrides, independent of subsequent sampling attempts.
    EvaluatedPose presentedVisualPose() {
        return pump.presentedVisualPose().pose();
    }

    /// Resolves the geometry published alongside this composition sample.
    @Nullable HitTestSnapshot presentedHits(PresentedVisualPose visual) {
        long version = visual == PresentedVisualPose.EMPTY ? pump.presented() : visual.commitVersion();
        return ui.hitTestSnapshot(version);
    }

    /// Captures the commit and its detached channels together for native queries.
    PresentedVisualPose presentation() {
        return pump.presentedVisualPose();
    }

    /// Last successfully presented version, readable from any thread.
    public long presentedCommitVersion() {
        return pump.presented();
    }

    /// Number of successful presentations, including independent animation frames.
    public long presentationCount() {
        return pump.presentationCount();
    }

    /// Identity of the last successful presentation.
    public long lastPresentationId() {
        return pump.lastPresentationId();
    }

    /// Actual scheduling independence of this session.
    public PresentationCapabilities presentationCapabilities() {
        if (executor.isInline()) return PresentationCapabilities.INLINE_ONLY;
        return presenter.supportsIndependentPresentation(surface) ? PresentationCapabilities.FULLY_INDEPENDENT
                : PresentationCapabilities.DEDICATED_RASTER;
    }

    /// Number of queued frames superseded before rendering.
    public long coalescedFrameCount() {
        return pump.coalesced();
    }

    /// Replaces the default close action, allowing the application to veto or exit its event loop.
    public void setCloseHandler(Runnable handler) {
        requireOpen();
        closeHandler = Objects.requireNonNull(handler);
    }

    /// Current system preferences independent of local overrides.
    public SystemAppearance systemAppearance() {
        return appearance == null ? SystemAppearance.DEFAULT : appearance.currentAppearance();
    }

    /// Observes subsequent host preference changes on the UI thread.
    public void setAppearanceListener(@Nullable Consumer<SystemAppearance> listener) {
        requireOpen();
        appearanceListener = listener;
    }

    /// Sets explicit display medium and subpixel overrides, refreshing environment and text configuration.
    public void setDisplayOverrides(@Nullable DisplayMedium mediumOverride, @Nullable SubpixelLayout subpixelOverride) {
        requireOpen();
        displayMediumOverride = mediumOverride;
        subpixelLayoutOverride = subpixelOverride;
        refreshDisplayEnvironment(true);
    }

    /// Returns the effective display medium resolved for this window.
    public DisplayMedium displayMedium() {
        return activeDisplayMedium;
    }

    /// Returns the effective subpixel layout resolved for this window.
    public SubpixelLayout resolvedSubpixelLayout() {
        return activeSubpixelLayout;
    }

    /// Installs or clears an observer notified when the active display medium changes.
    public void setDisplayMediumListener(@Nullable Consumer<DisplayMedium> listener) {
        requireOpen();
        displayMediumListener = listener;
    }

    /// Computes the effective environment including host appearance and e-paper reduced-motion enforcement.
    private Environment effectiveEnvironment() {
        return effectiveEnvironment(appearance == null ? null : systemAppearance());
    }

    /// Applies optional OS appearance defaults and e-paper reduced-motion policy.
    private Environment effectiveEnvironment(@Nullable SystemAppearance value) {
        Environment result = value == null ? environment : withAppearance(value);
        if (activeDisplayMedium == DisplayMedium.E_PAPER) {
            result = result.with(Environment.REDUCED_MOTION, true);
        }
        return result;
    }

    /// Finds the connected display containing the largest portion of this window, or the primary display.
    private @Nullable DisplayInfo resolveActiveDisplay() {
        if (topology == null) return null;
        var displays = topology.displays();
        if (displays.isEmpty()) return null;
        if (surface instanceof WindowSurface) {
            @Nullable var placement = surface.queryCapability(WindowPlacementCapability.class);
            if (placement != null) {
                try {
                    Rect bounds = placement.screenBounds();
                    @Nullable DisplayInfo best = null;
                    double bestArea = 0;
                    for (var display : displays) {
                        var overlap = display.logicalBounds().intersect(bounds);
                        double area = (double) overlap.width() * overlap.height();
                        if (area > bestArea) {
                            bestArea = area;
                            best = display;
                        }
                    }
                    if (best != null) return best;
                } catch (RuntimeException ignored) {
                    // Hidden or detached windows may not yet report screen bounds.
                }
            }
        }
        for (var display : displays) {
            if (display.primary()) return display;
        }
        return displays.getFirst();
    }

    /// Re-evaluates display medium, subpixel layout, and presenter text configuration for the active monitor.
    private void refreshDisplayEnvironment(boolean allowBarrier) {
        @Nullable DisplayInfo display = resolveActiveDisplay();
        DisplayCapabilities caps = display == null ? DisplayCapabilities.DEFAULT : display.capabilities();
        DisplayMedium nextMedium = displayMediumOverride != null ? displayMediumOverride : caps.medium();
        SubpixelLayout nextSubpixel = SubpixelLayoutResolver.resolve(
                caps.subpixelOrder(), nextMedium, surface.metrics().scaleFactor(), subpixelLayoutOverride);
        GlyphHintingMode nextHinting = environment.get(Environment.GLYPH_HINTING);
        boolean mediumChanged = nextMedium != activeDisplayMedium;
        boolean envChanged = environment.get(Environment.DISPLAY_MEDIUM) != nextMedium
                || environment.get(Environment.SUBPIXEL_LAYOUT) != nextSubpixel;
        activeDisplayMedium = nextMedium;
        activeSubpixelLayout = nextSubpixel;
        if (envChanged) {
            environment = environment.with(Environment.DISPLAY_MEDIUM, nextMedium)
                    .with(Environment.SUBPIXEL_LAYOUT, nextSubpixel);
        }
        if (ui.root() != null && (envChanged || mediumChanged)) {
            ui.updateEnvironment(effectiveEnvironment());
        }
        if (configuredSubpixel != nextSubpixel || configuredHinting != nextHinting) {
            if (configuredSubpixel == null && nextSubpixel == SubpixelLayout.NONE
                    && nextHinting == GlyphHintingMode.NONE) {
                configuredSubpixel = nextSubpixel;
                configuredHinting = nextHinting;
            } else if (allowBarrier) {
                pump.runBarrier(() -> presenter.configureText(nextSubpixel, nextHinting));
                configuredSubpixel = nextSubpixel;
                configuredHinting = nextHinting;
                if (ui.root() != null) ui.requestCommit(DirtyDomain.PAINT);
            }
        }
        if (mediumChanged && displayMediumListener != null) {
            displayMediumListener.accept(nextMedium);
        }
    }

    /// Handles monitor connect, disconnect, refresh, rotation, or capability updates.
    private void onDisplayTopologyChanged() {
        if (closed) return;
        refreshDisplayEnvironment(true);
    }

    /// Applies OS defaults only where the application has no explicit accessibility choice.
    private Environment withAppearance(SystemAppearance value) {
        var result = environment.with(Environment.SYSTEM_APPEARANCE, value);
        if (!environment.containsLocal(Environment.HIGH_CONTRAST)) {
            result = result.with(Environment.HIGH_CONTRAST, value.highContrast());
        }
        if (!environment.containsLocal(Environment.REDUCED_MOTION)) {
            result = result.with(Environment.REDUCED_MOTION, value.reducedMotion());
        }
        return result;
    }

    /// Installs a drop target when supported. Reentrant delivery is deferred and reports no immediate effect.
    public void setDropHandler(@Nullable DropTargetHandler handler) {
        requireOpen();
        dropTarget = surface.queryCapability(DropTargetCapability.class);
        dropDispatch = handler == null ? null : event -> {
            var result = new DropEffect[] { DropEffect.NONE };
            input(() -> result[0] = handler.onDropEvent(event));
            return result[0];
        };
        if (dropTarget != null) dropTarget.setDropHandler(dropDispatch);
        if (remoteDrop != null) remoteDrop.setDropHandler(dropDispatch);
    }

    /// Associates a trusted input adapter without changing the native clipboard or focus owner.
    public void setRemoteInputSurface(@Nullable Surface remote) {
        requireOpen();
        if (remoteDrop != null) remoteDrop.setDropHandler(null);
        if (remoteIme != null) disconnectEditor(remoteIme);
        if (registration == null && remotePads != null && remotePads != pads.capability) remotePads.setListener(null);
        remotePads = remote == null || controllerPolicy == ControllerSelectionPolicy.disabled()
                ? null : remote.queryCapability(ControllerCapability.class);
        if (remotePads != null && remotePads != controllerCapability()) remotePads.setListener(new ControllerSubscriptions(pads));
        for (var popup : popups) popup.remoteControllers(remotePads);
        remoteDrop = remote == null ? null : remote.queryCapability(DropTargetCapability.class);
        remoteIme = remote == null ? null : remote.queryCapability(ImeInputCapability.class);
        if (remoteDrop != null) remoteDrop.setDropHandler(dropDispatch);
        if (ime == null) ui.focusManager().setFocusListener(remoteIme == null ? null : this::syncEditor);
        if (remoteIme == null && ime == null) editor = null;
        if (remoteIme != null) {
            if (editor != null && editor == focusedEditor()) connectEditor(remoteIme, editor, imeSession);
            else syncEditor();
            if (editor != null) remoteIme.updateAnchor(visualAnchor(editor, pump.presentedVisualPose()));
        }
    }

    /// Changes the clear color for the next logical commit.
    public void setBackgroundColor(Color color) {
        requireOpen();
        background = Objects.requireNonNull(color);
        configure(surface.metrics(), false);
    }

    /// Updates the platform viewport without remounting the tree.
    private void configure(SurfaceMetrics metrics, boolean allowBarrier) {
        if (environment.get(Environment.RENDER_SCALE) != metrics.scaleFactor()
                || !environment.get(Environment.SAFE_INSETS).equals(metrics.safeInsets())) {
            environment = environment.with(Environment.RENDER_SCALE, metrics.scaleFactor())
                    .with(Environment.SAFE_INSETS, metrics.safeInsets());
            if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
        }
        refreshDisplayEnvironment(allowBarrier);
        ui.configureViewport(metrics.logicalSize(), metrics.scaleFactor(), background);
    }

    /// Mounts with the default environment and submits an initial frame.
    public void mount(Widget root) {
        mount(root, Environment.empty());
    }

    /// Mounts with inherited logical settings and this target's physical scale.
    public void mount(Widget root, Environment env) {
        requireOpen();
        environment = env.with(CURRENT, this).with(Environment.WINDOW_FOCUSED, windowFocused)
                .with(Environment.RENDER_SCALE, surface.metrics().scaleFactor())
                .with(Environment.SAFE_INSETS, surface.metrics().safeInsets())
                .with(Environment.INPUT_MODALITY, modality).with(Environment.CONTROLLER_GLYPH_STYLE, glyphs);
        @Nullable var menu = host.queryCapability(org.glavo.oruto.spi.host.AppMenuCapability.class);
        if (menu != null) environment = environment.with(Environment.APP_MENU, menu);
        if (desktop != null) environment = environment.with(Environment.DESKTOP_LAUNCH, desktop);
        environment = environment.with(Environment.SYSTEM_POWER, powerState);
        if (clipboard != null) environment = environment.with(Environment.CLIPBOARD, clipboard);
        environment = environment.with(Environment.UI_EXECUTOR, task -> host.eventLoop().post(() -> input(task)));
        @Nullable var dialogs = host.queryCapability(FileDialogCapability.class);
        if (dialogs != null) environment = environment.with(Environment.FILE_DIALOG, dialogs);
        @Nullable var transfer = host.queryCapability(FileTransferCapability.class);
        if (transfer == null && dialogs != null) {
            transfer = new HostFileTransfer(host, dialogs, host.queryCapability(FileDownloadCapability.class));
        }
        if (transfer != null) environment = environment.with(Environment.FILE_TRANSFER, transfer);
        refreshDisplayEnvironment(true);
        ui.mount(root, effectiveEnvironment());
        commit();
    }

    /// Advances pending logical work without waiting for a dedicated presenter.
    public @Nullable CommitSnapshot commit() {
        requireOpen();
        pump.checkFailure();
        long before = ui.commitVersion();
        long now = host.nanoTime();
        if (ui.nextDeadlineNanos() <= now) ui.dispatchDueDeadlines(now);
        @Nullable CommitSnapshot result = ui.commitFrame(now);
        syncDeadlineAlarm(ui.nextDeadlineNanos());
        if (ui.commitVersion() != before) {
            if (!embeddingHooks.isEmpty()) for (var hook : java.util.List.copyOf(embeddingHooks)) hook.run();
            pump.publish(Objects.requireNonNull(ui.lastScene()), active);
            var visual = pump.presentedVisualPose();
            if (hover != null) {
                ui.inputDispatcher().refreshHover(hover.x(), hover.y(), hover.kind(), host.nanoTime(),
                        presentedHits(visual), visual.pose());
            }
            feedback = visual;
            syncCursor(visual);
            if (ime != null || remoteIme != null) {
                syncEditor();
                if (editor != null) {
                    if (ime != null && imeOptions != null && imeOptions.mode() != ImeInputMode.PASSWORD
                            && !editor.isPassword() && ime.needsSurroundingText()) {
                        editor.supplySurroundingText(ime);
                    }
                    updateAnchor(editor, visual);
                }
            }
        } else {
            syncVisualFeedback(pump.presentedVisualPose());
        }
        if (active && (ui.hasPendingWork() || executor.isInline()
                && pump.hasActiveCompositionWork(host.nanoTime()))) surface.requestWakeup();
        return result;
    }

    /// Creates a separate UI writer with the owner's logical environment.
    public PopupSession openPopup(PopupAnchor anchor, Size logicalSize, Widget popupRoot) {
        requireOpen();
        var popup = ownerWindow.createPopup(anchor, logicalSize);
        WindowHostSession child;
        try {
            child = new WindowHostSession(host, ownerWindow, popup, new UiRuntime(), presenter,
                    tracker, executor, controllerPolicy);
        } catch (RuntimeException | Error ex) {
            try (popup) {
                throw ex;
            }
        }
        var session = new PopupSession(child, popup, popups);
        router.reset();
        popups.add(session);
        child.registration = session;
        child.remotePads = remotePads;
        child.background = background;
        child.modality = modality;
        child.glyphs = glyphs;
        child.configure(popup.metrics(), false);
        try {
            if (observer != null) {
                child.observer = observer;
                observer.popupOpened(popup, child);
            }
            child.mount(popupRoot, environment);
            return session;
        } catch (RuntimeException | Error ex) {
            try (session) {
                throw ex;
            }
        }
    }

    /// Installs or clears the application Back action. Return false to allow system navigation.
    public void setBackHandler(@Nullable BooleanSupplier handler) {
        requireOpen();
        backHandler = handler;
    }

    /// Closes only the deepest popup on the frontmost branch.
    boolean dismissPopup() {
        if (popups.isEmpty()) return false;
        popups.getLast().dismissTopmost();
        return true;
    }

    /// Returns null for an ineligible window and false to delegate to the OS without trying another window.
    private @Nullable Boolean systemBack() {
        if (closed || !active || ui.currentPhase() != CommitPhase.IDLE) return null;
        if (dismissPopup()) return true;
        if (!windowFocused) return null;
        @Nullable var frame = ui.lastHitTestSnapshot();
        if (frame != null && !frame.overlays().isEmpty()) {
            var escape = new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, 0, host.nanoTime());
            if (ui.inputDispatcher().dispatchConsumed(escape)) return true;
        }
        return backHandler != null && backHandler.getAsBoolean();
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

    /// Uses the presented hit revision, keeping committed scrolling distinct from prediction.
    @Override
    public void onPointerEvent(HostPointerEvent event) {
        if (closed) return;
        var visual = pump.presentedVisualPose();
        long version = visual == PresentedVisualPose.EMPTY ? pump.presented() : visual.commitVersion();
        @Nullable HitTestSnapshot hits = ui.hitTestSnapshot(version);
        var kind = PointerKind.valueOf(event.kind().name());
        var action = PointerAction.valueOf(event.action().name());
        var sample = new PointerEvent(event.pointerId(), kind,
                kind == PointerKind.PEN ? StylusTool.TIP : StylusTool.NONE, action,
                event.logicalX(), event.logicalY(), event.buttonsMask() == 0 ? 0 : 1,
                event.scrollDeltaX(), event.scrollDeltaY(), ScrollSource.valueOf(event.scrollSource().name()),
                ScrollPhase.valueOf(event.scrollPhase().name()), event.preciseScroll(), event.momentumScroll(),
                event.button(), event.buttonsMask(),
                event.modifiersMask(), event.timestampNanos(), surface.surfaceGeneration(), version,
                0, hits == null ? 0 : hits.scrollEpoch(), event.gestureScale(), event.gestureRotationRadians());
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
        if (ime != null || remoteIme != null) {
            syncEditor();
            if (editor != null) updateAnchor(editor, visual);
        }
    }

    /// Capture wins over geometry until release, even when the pointer crosses another control.
    private void syncCursor(PresentedVisualPose visual) {
        if (cursor == null) return;
        var next = CursorShape.DEFAULT;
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
        if (next != lastCursor) {
            cursor.setCursor(next);
            lastCursor = next;
        }
    }

    /// Only an enabled field in the current modal scope may accept native edits.
    private @Nullable TextInputClient focusedEditor() {
        @Nullable var target = ui.focusManager().currentFocus();
        @Nullable var hits = ui.lastHitTestSnapshot();
        return target != null && target.widget() instanceof TextInputClient field && hits != null
                && !hits.isBlocked(target.widget(), null, ui.visualPose()) && field.acceptsEdits() ? field : null;
    }

    /// Focused text input in the current modal scope, including read-only fields for copy and select-all.
    private @Nullable TextInput focusedTextInput() {
        @Nullable var target = ui.focusManager().currentFocus();
        @Nullable var hits = ui.lastHitTestSnapshot();
        return target != null && target.widget() instanceof TextInput field && hits != null
                && field.isMounted() && !hits.isBlocked(target.widget(), null, ui.visualPose()) ? field : null;
    }

    /// Session identity held by the native callback.
    private long imeSession;

    /// Disconnects the old listener before cancellation can send synchronous messages.
    private void syncEditor() {
        if (ime == null && remoteIme == null) return;
        @Nullable TextInputClient next = closed ? null : focusedEditor();
        @Nullable var options = next == null ? null : next.imeInputOptions();
        if (editor == next && (next == null || Objects.equals(options, imeOptions) && next.sessionId() == imeSession)) return;
        if (editor != null) {
            if (ime != null) disconnectEditor(ime);
            if (remoteIme != null) disconnectEditor(remoteIme);
        }
        editor = next;
        imeOptions = options;
        if (next == null) return;

        long connection = next.sessionId();
        imeSession = connection;
        if (ime != null) connectEditor(ime, next, connection);
        if (remoteIme != null) connectEditor(remoteIme, next, connection);
    }

    /// Cancels only after detaching callbacks from the previous editor.
    private static void disconnectEditor(ImeInputCapability adapter) {
        adapter.setListener(null);
        adapter.cancelComposition();
        adapter.setActive(false, ImeInputMode.TEXT);
    }

    /// Rejects edits that outlive the focused editor session.
    private void connectEditor(ImeInputCapability adapter, TextInputClient next, long connection) {
        adapter.setListener(event -> input(() -> {
            if (next == focusedEditor() && next.sessionId() == connection) next.applyImeEvent(event);
        }));
        adapter.setActive(true, Objects.requireNonNull(imeOptions));
        if (next instanceof Widget widget && widget.layoutGeometry() != null && ui.lastHitTestSnapshot() != null
                && ui.lastHitTestSnapshot().entry(widget, null) != null) {
            adapter.updateAnchor(visualAnchor(next, pump.presentedVisualPose()));
        }
    }

    /// Resolves both native and remote insertion rectangles against the same displayed pose.
    private void updateAnchor(TextInputClient client, PresentedVisualPose visual) {
        var anchor = visualAnchor(client, visual);
        if (ime != null) ime.updateAnchor(anchor);
        if (remoteIme != null) remoteIme.updateAnchor(anchor);
    }

    /// Editor geometry already includes layout and scroll translations in viewport units.
    private ImeAnchor visualAnchor(TextInputClient client, PresentedVisualPose visual) {
        var anchor = client.imeAnchor();
        @Nullable var hits = presentedHits(visual);
        if (hits == null || !hits.hasVisualTransforms() || !(client instanceof Widget widget)) return anchor;
        var target = anchor.targetClauseLogical();
        return new ImeAnchor(target.isEmpty() ? target : hits.projectBounds(widget, target, visual.pose()),
                hits.projectBounds(widget, anchor.caretLogical(), visual.pose()), anchor.orientation());
    }

    /// Detects macOS command shortcuts independently of Linux/Windows Control.
    private static final boolean MAC_OS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");

    /// Retains the source selection until the platform accepts the copy.
    private boolean shortcut(KeyEvent event) {
        if (event.action() == KeyAction.UP) return false;
        int primary = MAC_OS ? KeyEvent.META : KeyEvent.CTRL;
        if (event.modifiersMask() != primary) return false;
        if (!(focusedTextInput() instanceof TextInput field) || field.hasPreedit()) return false;
        boolean cutOrPaste = event.physicalKey() == PhysicalKey.X || event.physicalKey() == PhysicalKey.V;
        if (cutOrPaste && !field.acceptsEdits()) return field.isReadOnly();
        int start = field.selectionStartUtf16(), end = field.selectionEndUtf16();
        long revision = field.editRevision(), connection = field.sessionId();
        switch (event.physicalKey()) {
            case A -> {
                field.select(0, field.text().length());
                return true;
            }
            case C, X -> {
                if (clipboard == null) return false;
                if (!field.isPassword() && start < end) {
                    clipboard.write(DataTransfer.ofText(field.text().substring(start, end)));
                    if (event.physicalKey() == PhysicalKey.X) {
                        paste(field, connection, revision, start, end, "");
                    }
                }
            }
            case V -> {
                if (clipboard == null) return false;
                clipboard.readAsync().thenAccept(data -> {
                    @Nullable String text = data.getText();
                    if (text != null) host.eventLoop().post(() ->
                            input(() -> paste(field, connection, revision, start, end, text)));
                });
            }
            default -> { return false; }
        }
        return true;
    }

    /// Rejects clipboard completions after an intervening edit, selection change or focus loss.
    private void paste(TextInput field, long connection, long revision, int start, int end, String value) {
        if (focusedEditor() != field || connection != field.sessionId() || revision != field.editRevision()
                || start != field.selectionStartUtf16() || end != field.selectionEndUtf16()) return;
        String singleLine = value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        int caret = start + singleLine.length();
        field.applyTextEdit(new TextEditTransaction(connection, revision, field.session().nextSequence(),
                start, end, singleLine, "", caret, caret));
    }

    /// Printable text may arrive separately from its physical transition.
    @Override
    public void onKeyEvent(HostKeyEvent event) {
        var key = new KeyEvent(KeyAction.valueOf(event.action().name()), physicalKey(event.virtualKeyCode()),
                event.text(), event.modifiersMask(), event.timestampNanos());
        input(() -> {
            // Text editors already insert a space on physical SPACE.
            if (event.virtualKeyCode() == 0 && " ".equals(event.text()) && focusedEditor() != null) {
                return;
            }
            modality(InputModality.MOUSE_KEYBOARD, null);
            if (!shortcut(key)) {
                boolean escape = registration != null && key.action() == KeyAction.DOWN
                        && key.physicalKey() == PhysicalKey.ESCAPE;
                boolean handled = escape
                        ? ui.inputDispatcher().dispatchConsumed(key)
                        : ui.inputDispatcher().dispatch(key);
                if (escape && !handled) {
                    cancelPopup();
                }
            }
        });
    }

    /// Maps common virtual keys independently of printable text.
    private static PhysicalKey physicalKey(int code) {
        if (code >= 'A' && code <= 'Z') return PhysicalKey.values()[code - 'A'];
        if (code >= '0' && code <= '9') return PhysicalKey.values()[PhysicalKey.DIGIT_0.ordinal() + code - '0'];
        return switch (code) {
            case 112 -> PhysicalKey.F1;
            case 113 -> PhysicalKey.F2;
            case 114 -> PhysicalKey.F3;
            case 115 -> PhysicalKey.F4;
            case 116 -> PhysicalKey.F5;
            case 117 -> PhysicalKey.F6;
            case 118 -> PhysicalKey.F7;
            case 119 -> PhysicalKey.F8;
            case 120 -> PhysicalKey.F9;
            case 121 -> PhysicalKey.F10;
            case 122 -> PhysicalKey.F11;
            case 123 -> PhysicalKey.F12;
            case 8 -> PhysicalKey.BACKSPACE;
            case 9 -> PhysicalKey.TAB;
            case 13 -> PhysicalKey.ENTER;
            case 16 -> PhysicalKey.SHIFT;
            case 17 -> PhysicalKey.CONTROL;
            case 18 -> PhysicalKey.ALT;
            case 27 -> PhysicalKey.ESCAPE;
            case 32 -> PhysicalKey.SPACE;
            case 33 -> PhysicalKey.PAGE_UP;
            case 34 -> PhysicalKey.PAGE_DOWN;
            case 35 -> PhysicalKey.END;
            case 36 -> PhysicalKey.HOME;
            case 37 -> PhysicalKey.LEFT;
            case 38 -> PhysicalKey.UP;
            case 39 -> PhysicalKey.RIGHT;
            case 40 -> PhysicalKey.DOWN;
            case 45 -> PhysicalKey.INSERT;
            case 46 -> PhysicalKey.DELETE;
            case 91, 92 -> PhysicalKey.META;
            case 188 -> PhysicalKey.COMMA;
            case 190 -> PhysicalKey.PERIOD;
            default -> PhysicalKey.UNKNOWN;
        };
    }

    /// Native activation state.
    private boolean windowFocused = true;

    /// Whether the native surface has keyboard focus.
    public boolean isWindowFocused() { return windowFocused; }

    /// Saves the active mount across deactivation and cancels pointer gestures.
    @Override
    public void onFocusChanged(boolean focused) {
        if (windowFocused == focused) return;
        windowFocused = focused;
        router.focused = focused;
        if (!focused) router.reset();
        input(() -> {
            environment = environment.with(Environment.WINDOW_FOCUSED, focused);
            if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
            if (focused) ui.focusManager().restoreWindowFocus();
            else {
                hover = null;
                ui.inputDispatcher().cancelAllInteractions();
                ui.focusManager().suspendWindowFocus();
            }
            syncEditor();
            for (var listener : List.copyOf(focusListeners)) listener.accept(focused);
        });
    }

    /// Applies new client geometry and schedules a repaint even inside a modal resize loop.
    @Override
    public void onMetricsChanged(SurfaceMetrics metrics) {
        whenIdle(() -> {
            long gen = surface.surfaceGeneration();
            if (gen != ui.surfaceGeneration()) ui.updateSurfaceGeneration(gen);
            if (!popups.isEmpty()) {
                for (var child : List.copyOf(popups)) child.close();
            }
            configure(metrics, true);
            if (observer != null) observer.metricsChanged(surface, metrics);
            if (active && ui.hasPendingWork()) surface.requestWakeup();
        });
    }

    /// Suspends visual scheduling while hidden and refreshes the latest scene on resume.
    @Override
    public void onLifecycleChanged(SurfaceLifecycleState state) {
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
            if (active) hibernated = false;
            if (active) {
                ui.requestCommit(DirtyDomain.PAINT);
                surface.requestWakeup();
            }
        });
    }

    /// Allows paint messages inside a platform modal loop to drive pending work immediately.
    @Override
    public void onPaintRequested() {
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
    @Override
    public void onCloseRequested() {
        whenIdle(closeHandler);
    }

    /// Retires the observer before closing the native surface.
    private void detachObserver() {
        if (observer != null && surface instanceof PopupSurface popup) observer.popupClosed(popup);
        observer = null;
    }

    /// Retires all child renderers even when one presenter or disposal callback fails.
    private void closeChildren() {
        @Nullable Throwable failure = null;
        for (var child : List.copyOf(popups)) {
            try {
                child.close();
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Drains the renderer, disposes mounts, releases fenced resources, then destroys the window.
    @Override
    @SuppressWarnings("try")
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
        try (surface; Cleanup release = pump::releasePins; ui; Cleanup detach = this::detachObserver; pump; Cleanup children = this::closeChildren;
             accessibility; Cleanup back = unsubscribeBack::run;
             Cleanup topologySub = unsubscribeTopology::run;
             Cleanup preferences = unsubscribe::run; Cleanup energy = unsubscribePower::run;
             Cleanup changes = this::detachClipboard; Cleanup controllers = this::detachControllers) {
            if (dropTarget != null && surface.lifecycleState() != SurfaceLifecycleState.CLOSED) {
                dropTarget.setDropHandler(null);
            }
            if (remoteDrop != null) remoteDrop.setDropHandler(null);
            if (ime != null || remoteIme != null) {
                ui.focusManager().setFocusListener(null);
                if (remoteIme != null) disconnectEditor(remoteIme);
                if (ime != null && surface.lifecycleState() != SurfaceLifecycleState.CLOSED) disconnectEditor(ime);
                editor = null;
            }
            if (surface.lifecycleState() != SurfaceLifecycleState.CLOSED) surface.setEventListener(null);
        } catch (RuntimeException | Error ex) {
            failure = ex;
        } finally {
            backHandler = null;
            focusListeners.clear();
            var listeners = List.copyOf(closeListeners);
            closeListeners.clear();
            for (var listener : listeners) {
                try {
                    listener.run();
                } catch (RuntimeException | Error ex) {
                    if (failure == null) failure = ex;
                    else if (failure != ex) failure.addSuppressed(ex);
                }
            }
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Latest snapshot delivered by the host.
    public SystemPowerState systemPowerState() { return powerState; }

    /// Replaces the application callback without affecting environment propagation.
    public void setPowerStateListener(@Nullable Consumer<SystemPowerState> listener) {
        requireOpen();
        powerListener = listener;
    }

    /// Subscribes until the returned removal action runs or this session closes.
    public Runnable observeClipboardChanges(Runnable listener) {
        requireOpen();
        Objects.requireNonNull(listener);
        if (clipboard == null) return () -> {};
        var remove = CLIPBOARD_SUBS.observe(clipboard, () -> input(listener));
        clipboardRemovals.add(remove);
        return () -> {
            if (clipboardRemovals.remove(remove)) remove.run();
        };
    }

    /// Releases outstanding registrations on session teardown.
    private void detachClipboard() {
        powerListener = null;
        clipboardRemovals.forEach(Runnable::run);
        clipboardRemovals.clear();
    }

    /// Local driver, when available.
    public @Nullable ControllerCapability controllerCapability() { return pads.capability; }
    /// Only the frontmost popup receives its owner's navigation.
    boolean acceptsNavigation() {
        return active && popups.isEmpty() && (registration == null || registration.frontmost());
    }
    /// Dismisses an unhandled popup cancel after the active event batch.
    void cancelPopup() {
        if (registration != null) host.eventLoop().post(registration::close);
    }
    /// Host clock for analog navigation.
    long controllerTime() { return host.nanoTime(); }
    /// Combined local and interactive mirror snapshot.
    public @Unmodifiable List<ControllerInfo> connectedControllers() {
        var local = pads.capability == null ? List.<ControllerInfo>of() : pads.capability.connectedControllers();
        if (remotePads == null || remotePads == pads.capability) return local;
        return java.util.stream.Stream.concat(local.stream(), remotePads.connectedControllers().stream()).toList();
    }
    /// Selects the driver owning a feedback request.
    public @Nullable ControllerCapability driverFor(long id) {
        if (remotePads != null) for (var pad : remotePads.connectedControllers()) if (pad.id() == id) return remotePads;
        return controllerCapability();
    }
    /// Most recent input family.
    public InputModality inputModality() { return modality; }
    /// Active controller prompt family.
    public ControllerGlyphStyle controllerGlyphStyle() { return glyphs; }
    /// Receives prompt changes including active glyph changes.
    public void setInputModalityListener(@Nullable Consumer<InputModality> listener) { requireOpen(); modalityListener = listener; }
    /// Selects the physical confirm button.
    public void setConfirmButtonPolicy(ConfirmButtonPolicy policy) { requireOpen(); router.policy = Objects.requireNonNull(policy); }
    /// Observes input in addition to built-in navigation.
    public void setControllerListener(@Nullable ControllerListener listener) { requireOpen(); router.observer = listener; }
    /// Disables defaults for application-controlled gameplay.
    public void setControllerNavigationEnabled(boolean enabled) { requireOpen(); router.enabled = enabled; router.reset(); }
    /// Opts into confirmation and boundary feedback.
    public void setControllerHapticsEnabled(boolean enabled) { requireOpen(); router.haptics = enabled; }

    /// Publishes prompt changes in the current event batch.
    void modality(InputModality next, @Nullable ControllerGlyphStyle style) {
        if (next == modality && (style == null || style == glyphs)) return;
        modality = next;
        if (style != null) glyphs = style;
        if (next != InputModality.GAMEPAD) router.reset();
        environment = environment.with(Environment.INPUT_MODALITY, next).with(Environment.CONTROLLER_GLYPH_STYLE, glyphs);
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
        if (modalityListener != null) modalityListener.accept(next);
    }

    /// Stops repeated navigation before closing surfaces.
    private void detachControllers() {
        router.reset();
        if (registration == null && remotePads != null && remotePads != pads.capability) remotePads.setListener(null);
        controllerScope.close();
        pads.remove(router);
    }

    /// Popups borrow the owner's controller stream without owning a subscription.
    void borrowControllers(@Nullable ControllerCapability capability) {
        router.reset();
        remotePads = capability;
    }

    /// Host for engine provider selection.
    public PlatformHost platformHost() { return host; }

    /// Optional native slot factory for this window.
    public @Nullable NativeViewHostCapability nativeViews() {
        return surface.queryCapability(NativeViewHostCapability.class);
    }

    /// Runs after layout publication. The returned action removes this hook.
    public Runnable observeEmbedding(Runnable hook) {
        embeddingHooks.add(hook);
        return () -> embeddingHooks.remove(hook);
    }

    /// Registers both external planes for the mount lifetime.
    public Runnable registerExternalSurface(ExternalSurfaceChannel channel) {
        if (externalChannels.putIfAbsent(channel.viewId(), channel) != null)
            throw new IllegalStateException("Surface already mounted");
        externalChannels.put(channel.popupId(), channel);
        return () -> {
            @Nullable var f3d = channel.frame3d();
            if (f3d != null) retired3d.add(f3d.producer());
            externalChannels.remove(channel.viewId(), channel);
            externalChannels.remove(channel.popupId(), channel);
        };
    }

    /// Resolves an immutable view or popup snapshot on a rendering thread.
    public @Nullable ExternalPixelFrame resolveExternalPixelFrame(ExternalSurfaceId id) {
        @Nullable var channel = externalChannels.get(id);
        if (channel == null) return null;
        if (id.equals(channel.viewId())) return channel.pixelFrame();
        @Nullable var popup = channel.popupFrame();
        return popup == null ? null : popup.asPixels();
    }

    /// Transfers the GPU lease for an accelerated main view.
    public @Nullable ExternalSharedFrame resolveExternalSharedFrame(ExternalSurfaceId id) {
        @Nullable var channel = externalChannels.get(id);
        return channel != null && id.equals(channel.viewId()) ? channel.sharedFrame() : null;
    }

    /// Resolves an offscreen hardware Z-buffered 3D frame descriptor for an accelerated main view.
    public @Nullable External3dFrame resolveExternal3dFrame(ExternalSurfaceId id) {
        @Nullable var channel = externalChannels.get(id);
        return channel != null && id.equals(channel.viewId()) ? channel.frame3d() : null;
    }

    /// Releases cached GPU 3D resources for all retired and currently mounted channels on {@code deviceGeneration}.
    public void releaseExternal3dResources(long deviceGeneration) {
        drainRetiredExternal3d(deviceGeneration);
        for (var entry : externalChannels.entrySet()) {
            var ch = entry.getValue();
            if (!entry.getKey().equals(ch.viewId())) continue;
            @Nullable var f = ch.frame3d();
            if (f != null) f.producer().releaseDeviceResources(deviceGeneration);
        }
    }

    /// Drains any unmounted 3D producers and releases their resources for {@code deviceGeneration}.
    public void drainRetiredExternal3d(long deviceGeneration) {
        @Nullable External3dProducer producer;
        while ((producer = retired3d.poll()) != null) {
            producer.releaseDeviceResources(deviceGeneration);
        }
    }

    /// Optional geometry-only mirror, independent of input permissions.
    private @Nullable NativeViewHostCapability viewMirror;

    /// Sets the geometry destination before mounting child views.
    public void setNativeViewMirror(Surface mirror) { viewMirror = mirror.queryCapability(NativeViewHostCapability.class); }

    /// Geometry-only mirror slot provider.
    public @Nullable NativeViewHostCapability nativeViewMirror() { return viewMirror; }

    /// Physical pixel scale of the current host surface.
    public float surfaceScaleFactor() { return surface.metrics().scaleFactor(); }

    /// Updates language, inline direction and control font fallback without replacing the mounted root.
    public void setLocale(java.util.Locale locale, org.glavo.oruto.text.TextDirection direction,
                          org.glavo.oruto.text.FontFallbackChain fonts) {
        setLocale(locale, direction, environment.get(Environment.WRITING_MODE), fonts);
    }

    /// Updates the reading axes and language together, including for subsequently opened popups.
    public void setLocale(java.util.Locale locale, org.glavo.oruto.text.TextDirection direction,
                          org.glavo.oruto.text.WritingMode mode, org.glavo.oruto.text.FontFallbackChain fonts) {
        requireOpen();
        environment = environment.with(Environment.LOCALE, locale).with(Environment.TEXT_DIRECTION, direction)
                .with(Environment.WRITING_MODE, mode)
                .with(org.glavo.oruto.core.widgets.TextWidget.FONTS, fonts);
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Overlays updated base environment bindings while preserving host-owned surface bindings.
    void updateBaseEnvironment(Environment overrides) {
        if (closed) return;
        environment = environment.overlay(overrides)
                .with(Environment.SAFE_INSETS, surface.metrics().safeInsets())
                .with(CURRENT, this)
                .with(Environment.WINDOW_FOCUSED, windowFocused)
                .with(Environment.RENDER_SCALE, surface.metrics().scaleFactor())
                .with(Environment.DISPLAY_MEDIUM, activeDisplayMedium)
                .with(Environment.SUBPIXEL_LAYOUT, activeSubpixelLayout)
                .with(Environment.INPUT_MODALITY, modality)
                .with(Environment.CONTROLLER_GLYPH_STYLE, glyphs);
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

}
