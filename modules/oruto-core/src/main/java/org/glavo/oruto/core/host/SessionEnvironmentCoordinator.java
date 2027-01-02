package org.glavo.oruto.core.host;

import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.environment.WindowHeightSizeClass;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.controller.ConfirmButtonPolicy;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.host.AppMenuCapability;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.PlatformBehaviorCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.SystemPowerCapability;
import org.glavo.oruto.spi.host.SystemPowerState;
import org.glavo.oruto.spi.surface.InputPaneCapability;
import org.glavo.oruto.spi.surface.InputPaneGeometry;
import org.glavo.oruto.spi.surface.InputPaneState;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Maintains the session environment and the lifetime of shared host subscriptions.
@NotNullByDefault
final class SessionEnvironmentCoordinator {
    /// Shares one native preference listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<SystemAppearanceCapability, Consumer<SystemAppearance>> APPEARANCE_SUBS =
            new SharedCapabilitySubscription<>(group -> value -> group.forEach(cb -> cb.accept(value)),
                    SystemAppearanceCapability::setListener);
    /// Shares one native interaction-hints listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<InteractionHintsCapability, Consumer<InteractionHints>> INTERACTION_HINTS_SUBS =
            new SharedCapabilitySubscription<>(group -> value -> group.forEach(cb -> cb.accept(value)),
                    InteractionHintsCapability::setListener);
    /// Shares one native platform-behavior listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<PlatformBehaviorCapability, Consumer<PlatformBehavior>> PLATFORM_BEHAVIOR_SUBS =
            new SharedCapabilitySubscription<>(group -> value -> group.forEach(cb -> cb.accept(value)),
                    PlatformBehaviorCapability::setListener);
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
    /// Shares one host-scoped input-pane listener across a host's windows and popups.
    private static final SharedCapabilitySubscription<InputPaneCapability, Consumer<InputPaneGeometry>> INPUT_PANE_SUBS =
            new SharedCapabilitySubscription<>(group -> value -> group.forEach(cb -> cb.accept(value)),
                    InputPaneCapability::setListener);

    /// Owning session exposed via {@link WindowHostSession#CURRENT}.
    private final WindowHostSession session;
    /// Platform host owning the event loop and shared capabilities.
    private final PlatformHost host;
    /// Top-level window owning this session or popup.
    private final WindowSurface ownerWindow;
    /// Surface bound to this session.
    private final Surface surface;
    /// Single-writer UI runtime receiving environment snapshots.
    private final UIRuntime ui;
    /// Active-monitor calibration and presenter barrier state.
    private final SessionDisplayCalibration display;
    /// Ordered application and platform Back handlers.
    private final SessionBackNavigation navigation;
    /// Optional host shell launch capability.
    private final @Nullable DesktopLaunchCapability desktop;
    /// Optional system power capability.
    private final @Nullable SystemPowerCapability power;
    /// Optional host appearance capability.
    private final @Nullable SystemAppearanceCapability appearance;
    /// Optional host interaction-hints capability.
    private final @Nullable InteractionHintsCapability interactionHints;
    /// Optional host platform-behavior capability.
    private final @Nullable PlatformBehaviorCapability platformBehavior;
    /// Optional display topology capability.
    private final @Nullable DisplayTopologyCapability topology;
    /// Optional software-keyboard / input-pane capability (surface-scoped preferred over host-scoped).
    private final @Nullable InputPaneCapability inputPane;
    /// Whether {@link #inputPane} came from {@link #host} (shared) rather than {@link #surface} (exclusive).
    private final boolean sharedInputPane;
    /// Optional clipboard capability.
    private final @Nullable ClipboardCapability clipboard;
    /// Last applied input-pane geometry snapshot.
    private InputPaneGeometry lastInputPane = InputPaneGeometry.CLOSED;
    /// Last computed dynamic IME insets derived from {@link #lastInputPane}.
    private Rect lastImeInsets = Rect.EMPTY;

    /// Shared host registrations, including those acquired before a failed attachment.
    private final EffectScope subscriptions = new EffectScope();
    /// Outstanding clipboard subscriptions owned by this session.
    private final List<Runnable> clipboardRemovals = new ArrayList<>();

    /// Last delivered system power state snapshot.
    private SystemPowerState powerState;
    /// Optional application power-state observers.
    private final List<Consumer<SystemPowerState>> powerListeners = new ArrayList<>();
    /// Optional application appearance observers.
    private final List<Consumer<SystemAppearance>> appearanceListeners = new ArrayList<>();
    /// Explicit host privacy redaction toggle (e.g., screen sharing or mirroring observers).
    private boolean privacyRedacted;
    /// Automatically applies {@link RedactionReason#PRIVACY} while the window is unfocused.
    private boolean autoRedactWhenUnfocused;
    /// Root bindings inherited by popups.
    private Environment environment = Environment.empty();
    /// Clear color retained across changes to physical scale.
    private Color background = Color.WHITE;

    /// Creates an environment and shared-capability coordinator for a single session.
    SessionEnvironmentCoordinator(WindowHostSession session, WindowSurface ownerWindow, Surface surface,
                                  SurfacePresenter presenter, FramePump pump, @Nullable ClipboardCapability clipboard) {
        this.session = session;
        this.host = session.platformHost();
        this.ownerWindow = ownerWindow;
        this.surface = surface;
        this.ui = session.runtime();
        this.clipboard = clipboard;
        this.navigation = new SessionBackNavigation(session);
        @Nullable var hostTopology = host.queryCapability(DisplayTopologyCapability.class);
        topology = hostTopology != null ? hostTopology : ownerWindow.queryCapability(DisplayTopologyCapability.class);
        @Nullable var surfaceInputPane = surface.queryCapability(InputPaneCapability.class);
        if (surfaceInputPane == null && surface != ownerWindow) {
            surfaceInputPane = ownerWindow.queryCapability(InputPaneCapability.class);
        }
        if (surfaceInputPane != null) {
            inputPane = surfaceInputPane;
            sharedInputPane = false;
        } else {
            @Nullable var hostInputPane = host.queryCapability(InputPaneCapability.class);
            inputPane = hostInputPane;
            sharedInputPane = hostInputPane != null;
        }
        display = new SessionDisplayCalibration(surface, ui, presenter, pump, topology);
        desktop = host.queryCapability(DesktopLaunchCapability.class);
        power = host.queryCapability(SystemPowerCapability.class);
        powerState = power == null ? SystemPowerState.UNKNOWN : power.currentPowerState();
        appearance = host.queryCapability(SystemAppearanceCapability.class);
        interactionHints = host.queryCapability(InteractionHintsCapability.class);
        platformBehavior = host.queryCapability(PlatformBehaviorCapability.class);
    }

    /// Registers all shared host capability subscriptions.
    void attachSubscriptions() {
        if (power != null) {
            subscriptions.onDispose(POWER_SUBS.observe(power, value -> session.input(() -> {
                if (value.equals(powerState)) return;
                powerState = value;
                environment = environment.with(Environment.SYSTEM_POWER, value);
                if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
                for (var listener : List.copyOf(powerListeners)) {
                    listener.accept(value);
                }
            })));
        }
        if (appearance != null) {
            subscriptions.onDispose(APPEARANCE_SUBS.observe(appearance, value -> session.input(() -> {
                if (ui.root() != null) {
                    ui.updateEnvironment(effectiveEnvironment(value, currentInteractionHints(), currentPlatformBehavior()));
                }
                for (var listener : List.copyOf(appearanceListeners)) {
                    listener.accept(value);
                }
            })));
        }
        if (interactionHints != null) {
            subscriptions.onDispose(INTERACTION_HINTS_SUBS.observe(interactionHints, value -> session.input(() -> {
                if (ui.root() != null) {
                    ui.updateEnvironment(effectiveEnvironment(appearance == null ? null : systemAppearance(),
                            value, currentPlatformBehavior()));
                }
            })));
        }
        if (platformBehavior != null) {
            subscriptions.onDispose(PLATFORM_BEHAVIOR_SUBS.observe(platformBehavior, value -> session.input(() -> {
                ui.cancelPendingKeySequence();
                if (ui.root() != null) {
                    ui.updateEnvironment(effectiveEnvironment(appearance == null ? null : systemAppearance(),
                            currentInteractionHints(), value));
                }
            })));
        }
        if (topology != null) {
            subscriptions.onDispose(TOPOLOGY_SUBS.observe(topology, () -> session.whenIdle(this::onDisplayTopologyChanged)));
        }
        if (inputPane != null) {
            if (sharedInputPane) {
                subscriptions.onDispose(INPUT_PANE_SUBS.observe(inputPane,
                        value -> session.input(() -> onInputPaneChanged(value))));
            } else {
                inputPane.setListener(value -> session.input(() -> onInputPaneChanged(value)));
                subscriptions.onDispose(() -> inputPane.setListener(null));
            }
        }
        if (surface == ownerWindow) navigation.attach(subscriptions);
    }

    /// Releases all shared host registrations, even if one cleanup fails.
    void detachSubscriptions() {
        subscriptions.close();
    }

    /// Releases outstanding clipboard change registrations and clears listener lists.
    void detachClipboard() {
        powerListeners.clear();
        appearanceListeners.clear();
        display.clearListeners();
        clipboardRemovals.forEach(Runnable::run);
        clipboardRemovals.clear();
    }

    /// Clears the session-local Back handler after teardown finishes.
    void clearBackHandler() {
        navigation.clearBackHandler();
    }

    /// Current root environment bindings inherited by newly opened popups.
    Environment rawEnvironment() {
        return environment;
    }

    /// Current viewport clear color.
    Color background() {
        return background;
    }

    /// Sets the clear color and updates the viewport configuration.
    void setBackgroundColor(Color color) {
        background = Objects.requireNonNull(color);
        configure(surface.metrics(), false);
    }

    /// Copies background and metrics when opening a popup session.
    void initializePopup(Color parentBackground, SurfaceMetrics metrics) {
        background = parentBackground;
        configure(metrics, false);
    }

    /// Current system preferences independent of local overrides.
    SystemAppearance systemAppearance() {
        return appearance == null ? SystemAppearance.DEFAULT : appearance.currentAppearance();
    }

    /// Observes subsequent host preference changes on the UI thread.
    Runnable addAppearanceListener(Consumer<SystemAppearance> listener) {
        Objects.requireNonNull(listener, "listener");
        appearanceListeners.add(listener);
        return () -> appearanceListeners.remove(listener);
    }

    /// Latest power snapshot delivered by the host.
    SystemPowerState systemPowerState() {
        return powerState;
    }

    /// Subscribes an application power callback without affecting environment propagation.
    Runnable addPowerStateListener(Consumer<SystemPowerState> listener) {
        Objects.requireNonNull(listener, "listener");
        powerListeners.add(listener);
        return () -> powerListeners.remove(listener);
    }

    /// Sets explicit display medium and subpixel overrides and refreshes environment and text config.
    void setDisplayOverrides(@Nullable DisplayMedium mediumOverride, @Nullable SubpixelLayout subpixelOverride) {
        display.setDisplayOverrides(mediumOverride, subpixelOverride);
        display.refresh(this, true);
    }

    /// Returns the effective display medium resolved for this window.
    DisplayMedium displayMedium() {
        return display.displayMedium();
    }

    /// Returns the effective subpixel layout resolved for this window.
    SubpixelLayout resolvedSubpixelLayout() {
        return display.resolvedSubpixelLayout();
    }

    /// Subscribes an observer notified when the active display medium changes.
    Runnable addDisplayMediumListener(Consumer<DisplayMedium> listener) {
        return display.addDisplayMediumListener(listener);
    }

    /// Enables or disables explicit host-level privacy redaction.
    void setPrivacyRedacted(boolean active) {
        if (privacyRedacted == active) return;
        privacyRedacted = active;
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Reports whether explicit host-level privacy redaction is active.
    boolean isPrivacyRedacted() {
        return privacyRedacted;
    }

    /// Enables or disables automatic privacy redaction while this window is unfocused.
    void setAutoRedactWhenUnfocused(boolean enabled) {
        if (autoRedactWhenUnfocused == enabled) return;
        autoRedactWhenUnfocused = enabled;
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Reports whether automatic privacy redaction when unfocused is enabled.
    boolean autoRedactWhenUnfocused() {
        return autoRedactWhenUnfocused;
    }

    /// Installs or clears the application Back action.
    void setBackHandler(@Nullable BooleanSupplier handler) {
        navigation.setBackHandler(handler);
    }

    /// Subscribes until the returned removal action runs or this session closes.
    Runnable observeClipboardChanges(Runnable listener) {
        Objects.requireNonNull(listener);
        if (clipboard == null) return () -> {};
        var remove = CLIPBOARD_SUBS.observe(clipboard, () -> session.input(listener));
        clipboardRemovals.add(remove);
        return () -> {
            if (clipboardRemovals.remove(remove)) remove.run();
        };
    }

    /// Updates the platform viewport and display-derived environment without remounting.
    void configure(SurfaceMetrics metrics, boolean allowBarrier) {
        var next = withSizeClasses(environment, metrics);
        Rect imeInsets = computeImeInsets(lastInputPane, metrics);
        Rect paneRect = lastInputPane.state() == InputPaneState.OPEN ? lastInputPane.occludedRect() : Rect.EMPTY;
        if (next != environment || environment.get(Environment.RENDER_SCALE) != metrics.scaleFactor()
                || !environment.get(Environment.SAFE_INSETS).equals(metrics.safeInsets())
                || !environment.get(Environment.IME_INSETS).equals(imeInsets)
                || !environment.get(Environment.INPUT_PANE_RECT).equals(paneRect)) {
            lastImeInsets = imeInsets;
            environment = next.with(Environment.RENDER_SCALE, metrics.scaleFactor())
                    .with(Environment.SAFE_INSETS, metrics.safeInsets())
                    .with(Environment.IME_INSETS, imeInsets)
                    .with(Environment.INPUT_PANE_RECT, paneRect);
            if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
        }
        display.refresh(this, allowBarrier);
        ui.configureViewport(metrics.logicalSize(), metrics.scaleFactor(), background);
    }

    /// Populates host-owned capabilities and returns the effective environment to mount.
    Environment prepareMountEnvironment(Environment env) {
        if (inputPane != null) {
            lastInputPane = inputPane.geometry();
        }
        lastImeInsets = computeImeInsets(lastInputPane, surface.metrics());
        Rect paneRect = lastInputPane.state() == InputPaneState.OPEN ? lastInputPane.occludedRect() : Rect.EMPTY;
        environment = withSizeClasses(env, surface.metrics()).with(WindowHostSession.CURRENT, session)
                .with(Environment.WINDOW_FOCUSED, session.isWindowFocused())
                .with(Environment.RENDER_SCALE, surface.metrics().scaleFactor())
                .with(Environment.SAFE_INSETS, surface.metrics().safeInsets())
                .with(Environment.IME_INSETS, lastImeInsets)
                .with(Environment.INPUT_PANE_RECT, paneRect)
                .with(Environment.INPUT_MODALITY, session.inputModality())
                .with(Environment.CONTROLLER_GLYPH_STYLE, session.controllerGlyphStyle())
                .with(Environment.CONFIRM_BUTTON_POLICY, session.confirmButtonPolicy());
        @Nullable var menu = host.queryCapability(AppMenuCapability.class);
        if (menu != null) environment = environment.with(Environment.APP_MENU, menu);
        @Nullable var history = host.queryCapability(org.glavo.oruto.spi.host.NavigationHistoryCapability.class);
        if (history != null) environment = environment.with(Environment.NAVIGATION_HISTORY, history);
        if (desktop != null) environment = environment.with(Environment.DESKTOP_LAUNCH, desktop);
        environment = environment.with(Environment.SYSTEM_POWER, powerState);
        if (clipboard != null) environment = environment.with(Environment.CLIPBOARD, clipboard);
        @Nullable var primarySelection = host.queryCapability(org.glavo.oruto.spi.clipboard.PrimarySelectionCapability.class);
        if (primarySelection != null) environment = environment.with(Environment.PRIMARY_SELECTION, primarySelection);
        @Nullable var pointerLock = session.pointerLockCapability();
        if (pointerLock != null && !env.containsLocal(Environment.POINTER_LOCK)) {
            environment = environment.with(Environment.POINTER_LOCK, pointerLock);
        }
        environment = environment.with(Environment.UI_EXECUTOR, task -> host.eventLoop().post(() -> session.input(task)));
        @Nullable var dialogs = host.queryCapability(FileDialogCapability.class);
        if (dialogs != null) environment = environment.with(Environment.FILE_DIALOG, dialogs);
        @Nullable var transfer = host.queryCapability(FileTransferCapability.class);
        if (transfer == null && dialogs != null) {
            transfer = new HostFileTransfer(host, dialogs, host.queryCapability(FileDownloadCapability.class));
        }
        if (transfer != null) environment = environment.with(Environment.FILE_TRANSFER, transfer);
        @Nullable var storage = HostStorage.resolve(host.queryCapability(org.glavo.oruto.spi.storage.StorageCapability.class), dialogs);
        if (storage != null) environment = environment.with(Environment.STORAGE, storage);
        display.refresh(this, true);
        return effectiveEnvironment();
    }

    /// Propagates window focus changes into the environment snapshot.
    void updateWindowFocused(boolean focused) {
        environment = environment.with(Environment.WINDOW_FOCUSED, focused);
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Propagates input modality and controller glyph style into the environment snapshot.
    void updateModality(InputModality next, ControllerGlyphStyle style) {
        environment = environment.with(Environment.INPUT_MODALITY, next)
                .with(Environment.CONTROLLER_GLYPH_STYLE, style)
                .with(Environment.CONFIRM_BUTTON_POLICY, session.confirmButtonPolicy());
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Propagates confirm-button policy updates into the environment snapshot.
    void updateConfirmButtonPolicy(ConfirmButtonPolicy policy) {
        environment = environment.with(Environment.CONFIRM_BUTTON_POLICY, policy);
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Updates language, inline direction, writing mode, and control font fallback.
    void setLocale(Locale locale, TextDirection direction, WritingMode mode, FontFallbackChain fonts) {
        environment = environment.with(Environment.LOCALE, locale)
                .with(Environment.TEXT_DIRECTION, direction)
                .with(Environment.WRITING_MODE, mode)
                .with(Environment.FONTS, fonts);
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Overlays updated base environment bindings while preserving host-owned surface bindings.
    void updateBaseEnvironment(Environment overrides) {
        if (session.isClosed()) return;
        var base = withSizeClasses(environment.overlay(overrides), surface.metrics())
                .with(Environment.SAFE_INSETS, surface.metrics().safeInsets())
                .with(Environment.IME_INSETS, lastImeInsets)
                .with(Environment.INPUT_PANE_RECT,
                        lastInputPane.state() == InputPaneState.OPEN ? lastInputPane.occludedRect() : Rect.EMPTY)
                .with(WindowHostSession.CURRENT, session)
                .with(Environment.WINDOW_FOCUSED, session.isWindowFocused())
                .with(Environment.RENDER_SCALE, surface.metrics().scaleFactor());
        environment = display.withDisplay(base)
                .with(Environment.INPUT_MODALITY, session.inputModality())
                .with(Environment.CONTROLLER_GLYPH_STYLE, session.controllerGlyphStyle())
                .with(Environment.CONFIRM_BUTTON_POLICY, session.confirmButtonPolicy());
        @Nullable var pointerLock = session.pointerLockCapability();
        if (pointerLock != null && !overrides.containsLocal(Environment.POINTER_LOCK)) {
            environment = environment.with(Environment.POINTER_LOCK, pointerLock);
        }
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
        display.syncPresenterColor(environment, true);
    }

    /// Current interaction hints reported by the host, falling back to {@link InteractionHints#DEFAULT}.
    InteractionHints currentInteractionHints() {
        return interactionHints == null ? InteractionHints.DEFAULT : interactionHints.currentHints();
    }

    /// Current platform behavior conventions reported by the host, falling back to {@link PlatformBehavior#current()}.
    PlatformBehavior currentPlatformBehavior() {
        return platformBehavior == null ? PlatformBehavior.current() : platformBehavior.currentBehavior();
    }

    /// Computes the effective environment including host appearance, interaction hints, platform behavior, and e-paper enforcement.
    private Environment effectiveEnvironment() {
        return effectiveEnvironment(appearance == null ? null : systemAppearance(),
                interactionHints == null ? null : interactionHints.currentHints(),
                platformBehavior == null ? null : platformBehavior.currentBehavior());
    }

    /// Applies optional OS defaults, platform behavior, e-paper reduced-motion, and host privacy redaction.
    private Environment effectiveEnvironment(@Nullable SystemAppearance value,
                                             @Nullable InteractionHints hints,
                                             @Nullable PlatformBehavior behavior) {
        Environment result = value == null ? environment : withAppearance(value);
        if (hints != null && !environment.containsLocal(Environment.INTERACTION_HINTS)) {
            result = result.with(Environment.INTERACTION_HINTS, hints);
        }
        if (behavior != null && !environment.containsLocal(Environment.PLATFORM_BEHAVIOR)) {
            result = result.with(Environment.PLATFORM_BEHAVIOR, behavior);
        }
        if (display.displayMedium() == DisplayMedium.E_PAPER) {
            result = result.with(Environment.REDUCED_MOTION, true);
        }
        if (display.displayMedium() == DisplayMedium.E_PAPER || powerState.powerSaver()) {
            result = result.with(Environment.TRANSPARENCY_ENABLED, false);
        }
        if (privacyRedacted || (autoRedactWhenUnfocused && !session.isWindowFocused())) {
            result = result.with(Environment.REDACTION_REASONS,
                    result.get(Environment.REDACTION_REASONS).with(RedactionReason.PRIVACY));
        }
        return result;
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
        if (!environment.containsLocal(Environment.SYSTEM_ACCENT_COLOR)) {
            result = result.with(Environment.SYSTEM_ACCENT_COLOR, value.accentColor());
        }
        if (!environment.containsLocal(Environment.TEXT_SCALE)) {
            result = result.with(Environment.TEXT_SCALE, value.textScale());
        }
        if (!environment.containsLocal(Environment.TRANSPARENCY_ENABLED)) {
            result = result.with(Environment.TRANSPARENCY_ENABLED, value.transparencyEnabled());
        }
        if (!environment.containsLocal(Environment.DYNAMIC_SCROLLBARS)) {
            result = result.with(Environment.DYNAMIC_SCROLLBARS, value.dynamicScrollbars());
        }
        return result;
    }

    /// Publishes the selected display before any presenter barrier or listener callback.
    void applyDisplayEnvironment(Environment next) {
        environment = next;
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Handles monitor connect, disconnect, refresh, rotation, or capability updates.
    private void onDisplayTopologyChanged() {
        if (session.isClosed()) return;
        display.refresh(this, true);
    }

    /// Applies dynamic software-keyboard geometry updates without mutating static {@link Environment#SAFE_INSETS},
    /// and automatically dispatches a {@link org.glavo.oruto.core.scroll.BringIntoViewEvent} when the focused
    /// text input becomes occluded.
    private void onInputPaneChanged(InputPaneGeometry next) {
        if (session.isClosed()) return;
        InputPaneGeometry prev = lastInputPane;
        Rect prevIme = lastImeInsets;
        SurfaceMetrics metrics = surface.metrics();
        Rect imeInsets = computeImeInsets(next, metrics);
        Rect paneRect = next.state() == InputPaneState.OPEN ? next.occludedRect() : Rect.EMPTY;
        lastInputPane = next;
        lastImeInsets = imeInsets;
        if (!environment.get(Environment.IME_INSETS).equals(imeInsets)
                || !environment.get(Environment.INPUT_PANE_RECT).equals(paneRect)) {
            environment = environment
                    .with(Environment.IME_INSETS, imeInsets)
                    .with(Environment.INPUT_PANE_RECT, paneRect);
            if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
        }
        boolean opened = next.state() == InputPaneState.OPEN && prev.state() != InputPaneState.OPEN;
        boolean grew = next.state() == InputPaneState.OPEN && (
                imeInsets.x() > prevIme.x()
                        || imeInsets.y() > prevIme.y()
                        || imeInsets.width() > prevIme.width()
                        || imeInsets.height() > prevIme.height());
        if ((opened || grew) && !paneRect.isEmpty()) {
            avoidFocusedInput(paneRect, imeInsets, metrics);
        }
    }

    /// Computes edge-snapped logical IME insets from an {@link InputPaneGeometry} snapshot.
    private static Rect computeImeInsets(InputPaneGeometry geometry, SurfaceMetrics metrics) {
        if (geometry.state() != InputPaneState.OPEN || geometry.occludedRect().isEmpty()) {
            return Rect.EMPTY;
        }
        Rect o = geometry.occludedRect();
        float vpW = metrics.logicalSize().width();
        float vpH = metrics.logicalSize().height();
        if (!(vpW > 0f) || !(vpH > 0f)) return Rect.EMPTY;
        if (o.y() + o.height() >= vpH - 1f && o.y() > 0f) {
            return new Rect(0f, 0f, 0f, Math.clamp(vpH - o.y(), 0f, vpH));
        }
        if (o.y() <= 1f && o.height() < vpH && o.width() >= vpW * 0.5f) {
            return new Rect(0f, Math.clamp(o.y() + o.height(), 0f, vpH), 0f, 0f);
        }
        if (o.x() <= 1f && o.width() < vpW) {
            return new Rect(Math.clamp(o.x() + o.width(), 0f, vpW), 0f, 0f, 0f);
        }
        if (o.x() + o.width() >= vpW - 1f && o.x() > 0f) {
            return new Rect(0f, 0f, Math.clamp(vpW - o.x(), 0f, vpW), 0f);
        }
        return Rect.EMPTY;
    }

    /// Dispatches a {@link org.glavo.oruto.core.scroll.BringIntoViewEvent} with the unobscured viewport when
    /// the currently focused text input or avoidance-opted widget intersects {@code paneRect}.
    private void avoidFocusedInput(Rect paneRect, Rect imeInsets, SurfaceMetrics metrics) {
        @Nullable FocusTarget target = ui.focusManager().currentFocus();
        if (target == null) return;
        Widget widget = target.widget();
        if (!(widget instanceof TextInputClient) && !widget.avoidsInputPane()) return;
        @Nullable Rect bounds = widget.boundsInRoot();
        if (bounds == null || !bounds.intersects(paneRect)) return;
        float vpW = metrics.logicalSize().width();
        float vpH = metrics.logicalSize().height();
        float left = imeInsets.x();
        float top = imeInsets.y();
        float right = imeInsets.width();
        float bottom = imeInsets.height();
        Rect unobscured = new Rect(left, top,
                Math.max(0f, vpW - left - right),
                Math.max(0f, vpH - top - bottom));
        widget.bringIntoView(BringIntoViewOptions.MINIMAL_INSTANT, unobscured);
    }

    /// Dispatches Back through popups, Escape overlays, LIFO backStack, and backHandler.
    @Nullable Boolean dispatchBack(boolean fromEventBatch) {
        return navigation.dispatchBack(fromEventBatch);
    }

    /// Popup dimensions do not change the logical owner's breakpoints.
    private Environment withSizeClasses(Environment base, SurfaceMetrics metrics) {
        if (surface != ownerWindow) return base;
        var size = metrics.logicalSize();
        return base.with(Environment.WINDOW_SIZE_CLASS, WindowSizeClass.forWidth(size.width()))
                .with(Environment.WINDOW_HEIGHT_SIZE_CLASS, WindowHeightSizeClass.forHeight(size.height()));
    }

    /// Each registration owns a distinct removable entry, even for repeated handlers.
    Runnable pushBackHandler(BooleanSupplier handler) {
        return navigation.pushBackHandler(handler);
    }
}
