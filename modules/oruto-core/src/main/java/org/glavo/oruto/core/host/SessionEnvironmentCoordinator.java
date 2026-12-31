package org.glavo.oruto.core.host;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.environment.WindowHeightSizeClass;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.environment.SubpixelLayoutResolver;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.controller.ConfirmButtonPolicy;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.host.AppMenuCapability;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.PlatformBehaviorCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.glavo.oruto.spi.host.SystemPowerCapability;
import org.glavo.oruto.spi.host.SystemPowerState;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages shared host capability subscriptions (appearance, power, clipboard, display topology,
/// and system Back), active-monitor display capabilities, and the session environment snapshot.
@NotNullByDefault
final class SessionEnvironmentCoordinator {
    /// Routes Back to the most recently opened eligible window.
    private static final SharedCapabilitySubscription<SystemBackCapability, Supplier<@Nullable Boolean>> BACK_SUBS =
            new SharedCapabilitySubscription<>(group -> () -> {
                for (var action : group.reversed()) {
                    @Nullable var handled = action.get();
                    if (handled != null) return handled;
                }
                return false;
            }, (back, listener) -> back.setBackHandler(
                    listener == null ? null : () -> Boolean.TRUE.equals(listener.get())));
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
    /// Shared surface presenter configured with subpixel and hinting policy.
    private final SurfacePresenter presenter;
    /// Frame pump coordinating text-configuration barriers.
    private final FramePump pump;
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
    /// Optional clipboard capability.
    private final @Nullable ClipboardCapability clipboard;
    /// Executes callbacks inside the session's guarded input path.
    private final Consumer<Runnable> input;
    /// Defers callbacks until the session's UI writer is idle.
    private final Consumer<Runnable> whenIdle;
    /// Reports whether session retirement has started.
    private final BooleanSupplier isClosed;
    /// Reports whether the surface is currently active.
    private final BooleanSupplier isActive;
    /// Reports whether the native window currently holds focus.
    private final BooleanSupplier isWindowFocused;
    /// Closes the deepest open popup when Back is pressed.
    private final BooleanSupplier dismissPopup;
    /// Current active input modality.
    private final Supplier<InputModality> modality;
    /// Current controller glyph style.
    private final Supplier<ControllerGlyphStyle> glyphs;
    /// Current confirm button policy.
    private final Supplier<ConfirmButtonPolicy> confirmPolicy;

    /// Releases this window's share of the Back listener.
    private @Nullable Runnable unsubscribeBack;
    /// Releases this window's share of the power listener.
    private @Nullable Runnable unsubscribePower;
    /// Releases this window's share of the appearance listener.
    private @Nullable Runnable unsubscribeAppearance;
    /// Releases this window's share of the interaction-hints listener.
    private @Nullable Runnable unsubscribeInteractionHints;
    /// Releases this window's share of the platform-behavior listener.
    private @Nullable Runnable unsubscribePlatformBehavior;
    /// Releases this window's share of the display-topology listener.
    private @Nullable Runnable unsubscribeTopology;
    /// Outstanding clipboard subscriptions owned by this session.
    private final List<Runnable> clipboardRemovals = new ArrayList<>();

    /// Application navigation handler invoked after transient surfaces decline Back.
    private @Nullable BooleanSupplier backHandler;
    /// Nested navigation handlers in registration order.
    private final List<BooleanSupplier> backStack = new ArrayList<>();
    /// Last delivered system power state snapshot.
    private SystemPowerState powerState;
    /// Optional application power-state observer.
    private @Nullable Consumer<SystemPowerState> powerListener;
    /// Optional application appearance observer.
    private @Nullable Consumer<SystemAppearance> appearanceListener;
    /// Explicit medium override bypassing display-reported medium.
    private @Nullable DisplayMedium displayMediumOverride;
    /// Explicit subpixel override bypassing automatic resolution.
    private @Nullable SubpixelLayout subpixelLayoutOverride;
    /// Effective display medium published to the environment.
    private DisplayMedium activeDisplayMedium = DisplayMedium.STANDARD;
    /// Effective display color space published to the environment.
    private DisplayColorSpace activeDisplayColorSpace = DisplayColorSpace.SRGB;
    /// Effective HDR headroom published to the environment.
    private float activeHdrHeadroom = 1.0f;
    /// Effective SDR reference white luminance reported by the active display.
    private float activeSdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Effective subpixel layout published to the environment.
    private SubpixelLayout activeSubpixelLayout = SubpixelLayout.NONE;
    /// Last subpixel layout delivered to the presenter, or null if untouched.
    private @Nullable SubpixelLayout configuredSubpixel;
    /// Last glyph hinting mode delivered to the presenter, or null if untouched.
    private @Nullable GlyphHintingMode configuredHinting;
    /// Last display color space delivered to the presenter, or null if untouched.
    private @Nullable DisplayColorSpace configuredColorSpace;
    /// Last HDR headroom delivered to the presenter.
    private float configuredHdrHeadroom = 1.0f;
    /// Last SDR white luminance delivered to the presenter.
    private float configuredSdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Last color-management policy delivered to the presenter.
    private ColorManagementPolicy configuredColorPolicy = ColorManagementPolicy.MANAGED;
    /// Last tone-mapping mode delivered to the presenter.
    private ToneMappingMode configuredToneMapping = ToneMappingMode.BT2408;
    /// Optional observer notified when the active display medium changes.
    private @Nullable Consumer<DisplayMedium> displayMediumListener;
    /// Explicit host privacy redaction toggle (e.g., screen sharing or mirroring observers).
    private boolean privacyRedacted;
    /// Automatically applies {@link RedactionReason#PRIVACY} while the window is unfocused.
    private boolean autoRedactWhenUnfocused;
    /// Root bindings inherited by popups.
    private Environment environment = Environment.empty();
    /// Clear color retained across changes to physical scale.
    private Color background = Color.WHITE;

    /// Creates an environment and shared-capability coordinator for a single session.
    SessionEnvironmentCoordinator(WindowHostSession session, PlatformHost host, WindowSurface ownerWindow,
                                  Surface surface, UIRuntime ui, SurfacePresenter presenter, FramePump pump,
                                  @Nullable ClipboardCapability clipboard, Consumer<Runnable> input,
                                  Consumer<Runnable> whenIdle, BooleanSupplier isClosed,
                                  BooleanSupplier isActive, BooleanSupplier isWindowFocused,
                                  BooleanSupplier dismissPopup, Supplier<InputModality> modality,
                                  Supplier<ControllerGlyphStyle> glyphs,
                                  Supplier<ConfirmButtonPolicy> confirmPolicy) {
        this.session = session;
        this.host = host;
        this.ownerWindow = ownerWindow;
        this.surface = surface;
        this.ui = ui;
        this.presenter = presenter;
        this.pump = pump;
        this.clipboard = clipboard;
        this.input = input;
        this.whenIdle = whenIdle;
        this.isClosed = isClosed;
        this.isActive = isActive;
        this.isWindowFocused = isWindowFocused;
        this.dismissPopup = dismissPopup;
        this.modality = modality;
        this.glyphs = glyphs;
        this.confirmPolicy = confirmPolicy;
        @Nullable var hostTopology = host.queryCapability(DisplayTopologyCapability.class);
        topology = hostTopology != null ? hostTopology : ownerWindow.queryCapability(DisplayTopologyCapability.class);
        desktop = host.queryCapability(DesktopLaunchCapability.class);
        power = host.queryCapability(SystemPowerCapability.class);
        powerState = power == null ? SystemPowerState.UNKNOWN : power.currentPowerState();
        appearance = host.queryCapability(SystemAppearanceCapability.class);
        interactionHints = host.queryCapability(InteractionHintsCapability.class);
        platformBehavior = host.queryCapability(PlatformBehaviorCapability.class);
    }

    /// Registers all shared host capability subscriptions.
    void attachSubscriptions() {
        unsubscribePower = power == null ? () -> {} : POWER_SUBS.observe(power, value -> input.accept(() -> {
            if (value.equals(powerState)) return;
            powerState = value;
            environment = environment.with(Environment.SYSTEM_POWER, value);
            if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
            if (powerListener != null) powerListener.accept(value);
        }));
        unsubscribeAppearance = appearance == null ? () -> {} : APPEARANCE_SUBS.observe(appearance, value ->
                input.accept(() -> {
                    if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment(value, currentInteractionHints(), currentPlatformBehavior()));
                    if (appearanceListener != null) appearanceListener.accept(value);
                }));
        unsubscribeInteractionHints = interactionHints == null ? () -> {} : INTERACTION_HINTS_SUBS.observe(interactionHints, value ->
                input.accept(() -> {
                    if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment(appearance == null ? null : systemAppearance(), value, currentPlatformBehavior()));
                }));
        unsubscribePlatformBehavior = platformBehavior == null ? () -> {} : PLATFORM_BEHAVIOR_SUBS.observe(platformBehavior, value ->
                input.accept(() -> {
                    ui.cancelPendingKeySequence();
                    if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment(appearance == null ? null : systemAppearance(), currentInteractionHints(), value));
                }));
        unsubscribeTopology = topology == null ? () -> {} : TOPOLOGY_SUBS.observe(topology,
                () -> whenIdle.accept(this::onDisplayTopologyChanged));
        @Nullable var back = surface == ownerWindow ? host.queryCapability(SystemBackCapability.class) : null;
        unsubscribeBack = back == null ? () -> {} : BACK_SUBS.observe(back, this::systemBack);
    }

    /// Releases this session's Back handler registration if active.
    void unsubscribeBack() {
        if (unsubscribeBack != null) {
            unsubscribeBack.run();
            unsubscribeBack = null;
        }
    }

    /// Releases this session's display topology registration if active.
    void unsubscribeTopology() {
        if (unsubscribeTopology != null) {
            unsubscribeTopology.run();
            unsubscribeTopology = null;
        }
    }

    /// Releases this session's system appearance registration if active.
    void unsubscribeAppearance() {
        if (unsubscribeAppearance != null) {
            unsubscribeAppearance.run();
            unsubscribeAppearance = null;
        }
    }

    /// Releases this session's interaction-hints registration if active.
    void unsubscribeInteractionHints() {
        if (unsubscribeInteractionHints != null) {
            unsubscribeInteractionHints.run();
            unsubscribeInteractionHints = null;
        }
    }

    /// Releases this session's platform-behavior registration if active.
    void unsubscribePlatformBehavior() {
        if (unsubscribePlatformBehavior != null) {
            unsubscribePlatformBehavior.run();
            unsubscribePlatformBehavior = null;
        }
    }

    /// Releases this session's system power registration if active.
    void unsubscribePower() {
        if (unsubscribePower != null) {
            unsubscribePower.run();
            unsubscribePower = null;
        }
    }

    /// Releases outstanding clipboard change registrations and clears the power listener.
    void detachClipboard() {
        powerListener = null;
        clipboardRemovals.forEach(Runnable::run);
        clipboardRemovals.clear();
    }

    /// Clears the session-local Back handler after teardown finishes.
    void clearBackHandler() {
        backHandler = null;
        backStack.clear();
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
    void setAppearanceListener(@Nullable Consumer<SystemAppearance> listener) {
        appearanceListener = listener;
    }

    /// Latest power snapshot delivered by the host.
    SystemPowerState systemPowerState() {
        return powerState;
    }

    /// Replaces the application power callback without affecting environment propagation.
    void setPowerStateListener(@Nullable Consumer<SystemPowerState> listener) {
        powerListener = listener;
    }

    /// Sets explicit display medium and subpixel overrides and refreshes environment and text config.
    void setDisplayOverrides(@Nullable DisplayMedium mediumOverride, @Nullable SubpixelLayout subpixelOverride) {
        displayMediumOverride = mediumOverride;
        subpixelLayoutOverride = subpixelOverride;
        refreshDisplayEnvironment(true);
    }

    /// Returns the effective display medium resolved for this window.
    DisplayMedium displayMedium() {
        return activeDisplayMedium;
    }

    /// Returns the effective subpixel layout resolved for this window.
    SubpixelLayout resolvedSubpixelLayout() {
        return activeSubpixelLayout;
    }

    /// Installs or clears an observer notified when the active display medium changes.
    void setDisplayMediumListener(@Nullable Consumer<DisplayMedium> listener) {
        displayMediumListener = listener;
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
        backHandler = handler;
    }

    /// Subscribes until the returned removal action runs or this session closes.
    Runnable observeClipboardChanges(Runnable listener) {
        Objects.requireNonNull(listener);
        if (clipboard == null) return () -> {};
        var remove = CLIPBOARD_SUBS.observe(clipboard, () -> input.accept(listener));
        clipboardRemovals.add(remove);
        return () -> {
            if (clipboardRemovals.remove(remove)) remove.run();
        };
    }

    /// Updates the platform viewport and display-derived environment without remounting.
    void configure(SurfaceMetrics metrics, boolean allowBarrier) {
        var next = withSizeClasses(environment, metrics);
        if (next != environment || environment.get(Environment.RENDER_SCALE) != metrics.scaleFactor()
                || !environment.get(Environment.SAFE_INSETS).equals(metrics.safeInsets())) {
            environment = next.with(Environment.RENDER_SCALE, metrics.scaleFactor())
                    .with(Environment.SAFE_INSETS, metrics.safeInsets());
            if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
        }
        refreshDisplayEnvironment(allowBarrier);
        ui.configureViewport(metrics.logicalSize(), metrics.scaleFactor(), background);
    }

    /// Populates host-owned capabilities and returns the effective environment to mount.
    Environment prepareMountEnvironment(Environment env) {
        environment = withSizeClasses(env, surface.metrics()).with(WindowHostSession.CURRENT, session)
                .with(Environment.WINDOW_FOCUSED, isWindowFocused.getAsBoolean())
                .with(Environment.RENDER_SCALE, surface.metrics().scaleFactor())
                .with(Environment.SAFE_INSETS, surface.metrics().safeInsets())
                .with(Environment.INPUT_MODALITY, modality.get())
                .with(Environment.CONTROLLER_GLYPH_STYLE, glyphs.get())
                .with(Environment.CONFIRM_BUTTON_POLICY, confirmPolicy.get());
        @Nullable var menu = host.queryCapability(AppMenuCapability.class);
        if (menu != null) environment = environment.with(Environment.APP_MENU, menu);
        @Nullable var history = host.queryCapability(org.glavo.oruto.spi.host.NavigationHistoryCapability.class);
        if (history != null) environment = environment.with(Environment.NAVIGATION_HISTORY, history);
        if (desktop != null) environment = environment.with(Environment.DESKTOP_LAUNCH, desktop);
        environment = environment.with(Environment.SYSTEM_POWER, powerState);
        if (clipboard != null) environment = environment.with(Environment.CLIPBOARD, clipboard);
        @Nullable var primarySelection = host.queryCapability(org.glavo.oruto.spi.clipboard.PrimarySelectionCapability.class);
        if (primarySelection != null) environment = environment.with(Environment.PRIMARY_SELECTION, primarySelection);
        environment = environment.with(Environment.UI_EXECUTOR, task -> host.eventLoop().post(() -> input.accept(task)));
        @Nullable var dialogs = host.queryCapability(FileDialogCapability.class);
        if (dialogs != null) environment = environment.with(Environment.FILE_DIALOG, dialogs);
        @Nullable var transfer = host.queryCapability(FileTransferCapability.class);
        if (transfer == null && dialogs != null) {
            transfer = new HostFileTransfer(host, dialogs, host.queryCapability(FileDownloadCapability.class));
        }
        if (transfer != null) environment = environment.with(Environment.FILE_TRANSFER, transfer);
        refreshDisplayEnvironment(true);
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
                .with(Environment.CONFIRM_BUTTON_POLICY, confirmPolicy.get());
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
                .with(TextWidget.FONTS, fonts);
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
    }

    /// Overlays updated base environment bindings while preserving host-owned surface bindings.
    void updateBaseEnvironment(Environment overrides) {
        if (isClosed.getAsBoolean()) return;
        environment = withSizeClasses(environment.overlay(overrides), surface.metrics())
                .with(Environment.SAFE_INSETS, surface.metrics().safeInsets())
                .with(WindowHostSession.CURRENT, session)
                .with(Environment.WINDOW_FOCUSED, isWindowFocused.getAsBoolean())
                .with(Environment.RENDER_SCALE, surface.metrics().scaleFactor())
                .with(Environment.DISPLAY_MEDIUM, activeDisplayMedium)
                .with(Environment.DISPLAY_COLOR_SPACE, activeDisplayColorSpace)
                .with(Environment.HDR_HEADROOM, activeHdrHeadroom)
                .with(Environment.SUBPIXEL_LAYOUT, activeSubpixelLayout)
                .with(Environment.INPUT_MODALITY, modality.get())
                .with(Environment.CONTROLLER_GLYPH_STYLE, glyphs.get())
                .with(Environment.CONFIRM_BUTTON_POLICY, confirmPolicy.get());
        if (ui.root() != null) ui.updateEnvironment(effectiveEnvironment());
        syncPresenterColor(true);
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
        if (activeDisplayMedium == DisplayMedium.E_PAPER) {
            result = result.with(Environment.REDUCED_MOTION, true);
        }
        if (activeDisplayMedium == DisplayMedium.E_PAPER || powerState.powerSaver()) {
            result = result.with(Environment.TRANSPARENCY_ENABLED, false);
        }
        if (privacyRedacted || (autoRedactWhenUnfocused && !isWindowFocused.getAsBoolean())) {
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
        DisplayColorSpace nextColorSpace = caps.colorSpace();
        float nextHeadroom = caps.hdrHeadroom();
        SubpixelLayout nextSubpixel = SubpixelLayoutResolver.resolve(
                caps.subpixelOrder(), nextMedium, surface.metrics().scaleFactor(), subpixelLayoutOverride);
        GlyphHintingMode nextHinting = environment.get(Environment.GLYPH_HINTING);
        boolean mediumChanged = nextMedium != activeDisplayMedium;
        boolean envChanged = environment.get(Environment.DISPLAY_MEDIUM) != nextMedium
                || environment.get(Environment.SUBPIXEL_LAYOUT) != nextSubpixel
                || environment.get(Environment.DISPLAY_COLOR_SPACE) != nextColorSpace
                || Float.compare(environment.get(Environment.HDR_HEADROOM), nextHeadroom) != 0;
        activeDisplayMedium = nextMedium;
        activeDisplayColorSpace = nextColorSpace;
        activeHdrHeadroom = nextHeadroom;
        activeSdrWhiteNits = caps.sdrWhiteNits();
        activeSubpixelLayout = nextSubpixel;
        if (envChanged) {
            environment = environment.with(Environment.DISPLAY_MEDIUM, nextMedium)
                    .with(Environment.DISPLAY_COLOR_SPACE, nextColorSpace)
                    .with(Environment.HDR_HEADROOM, nextHeadroom)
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
        syncPresenterColor(allowBarrier);
        if (mediumChanged && displayMediumListener != null) {
            displayMediumListener.accept(nextMedium);
        }
    }

    /// Forwards changed display color capabilities and color-management preferences to the presenter.
    private void syncPresenterColor(boolean allowBarrier) {
        DisplayColorSpace nextColorSpace = activeDisplayColorSpace;
        float nextHeadroom = activeHdrHeadroom;
        float nextWhite = activeSdrWhiteNits;
        ColorManagementPolicy nextPolicy = environment.get(Environment.COLOR_MANAGEMENT_POLICY);
        ToneMappingMode nextTone = environment.get(Environment.TONE_MAPPING_MODE);
        if (configuredColorSpace == nextColorSpace
                && Float.compare(configuredHdrHeadroom, nextHeadroom) == 0
                && Float.compare(configuredSdrWhiteNits, nextWhite) == 0
                && configuredColorPolicy == nextPolicy
                && configuredToneMapping == nextTone) {
            return;
        }
        if (configuredColorSpace == null
                && nextColorSpace == DisplayColorSpace.SRGB
                && Float.compare(nextHeadroom, 1.0f) == 0
                && Float.compare(nextWhite, Color.REFERENCE_SDR_WHITE_NITS) == 0
                && nextPolicy == ColorManagementPolicy.MANAGED
                && nextTone == ToneMappingMode.BT2408) {
            configuredColorSpace = nextColorSpace;
            configuredHdrHeadroom = nextHeadroom;
            configuredSdrWhiteNits = nextWhite;
            configuredColorPolicy = nextPolicy;
            configuredToneMapping = nextTone;
            return;
        }
        if (allowBarrier) {
            pump.runBarrier(() -> presenter.configureColor(
                    nextColorSpace, nextHeadroom, nextWhite, nextPolicy, nextTone));
            configuredColorSpace = nextColorSpace;
            configuredHdrHeadroom = nextHeadroom;
            configuredSdrWhiteNits = nextWhite;
            configuredColorPolicy = nextPolicy;
            configuredToneMapping = nextTone;
            if (ui.root() != null) ui.requestCommit(DirtyDomain.PAINT);
        }
    }

    /// Handles monitor connect, disconnect, refresh, rotation, or capability updates.
    private void onDisplayTopologyChanged() {
        if (isClosed.getAsBoolean()) return;
        refreshDisplayEnvironment(true);
    }

    /// Returns null for an ineligible window and false to delegate to the OS without trying another window.
    private @Nullable Boolean systemBack() {
        return dispatchBack(false);
    }

    /// Dispatches Back through popups, Escape overlays, LIFO backStack, and backHandler.
    @Nullable Boolean dispatchBack(boolean fromEventBatch) {
        if (isClosed.getAsBoolean() || !isActive.getAsBoolean()) return null;
        if (!fromEventBatch && ui.currentPhase() != CommitPhase.IDLE) return null;
        if (dismissPopup.getAsBoolean()) return true;
        if (!fromEventBatch && !isWindowFocused.getAsBoolean()) return null;
        if (!fromEventBatch) {
            @Nullable var frame = ui.lastHitTestSnapshot();
            if (frame != null && !frame.overlays().isEmpty() && shouldSendEscape()) {
                var escape = new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE,
                        org.glavo.oruto.core.input.LogicalKey.named(PhysicalKey.ESCAPE), null, false, null, 0, host.nanoTime());
                if (ui.inputDispatcher().dispatchConsumed(escape)) return true;
            }
        }
        // A handler may unmount a subtree or register another handler during dispatch.
        for (var entry : List.copyOf(backStack).reversed()) {
            if (backStack.contains(entry) && entry.getAsBoolean()) return true;
        }
        return backHandler != null && backHandler.getAsBoolean();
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
        BooleanSupplier entry = Objects.requireNonNull(handler)::getAsBoolean;
        backStack.add(entry);
        return () -> backStack.remove(entry);
    }

    /// Only the overlay receiving the key can defer dismissal to the Back stack.
    private boolean shouldSendEscape() {
        @Nullable var focus = ui.focusManager().currentFocus();
        for (@Nullable Widget node = focus == null ? null : focus.widget(); node != null; node = node.parent()) {
            if (node.isOverlay()) return node.isEscapeOnBackEnabled();
        }
        return true;
    }
}
