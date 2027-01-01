package org.glavo.oruto.core.host;

import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.SubpixelLayoutResolver;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Resolves active-monitor settings and applies presenter changes at frame barriers.
@NotNullByDefault
final class SessionDisplayCalibration {
    /// Surface bound to this session.
    private final Surface surface;
    /// Single-writer UI runtime receiving environment snapshots.
    private final UIRuntime ui;
    /// Shared surface presenter configured with subpixel and hinting policy.
    private final SurfacePresenter presenter;
    /// Frame pump coordinating text-configuration barriers.
    private final FramePump pump;
    /// Optional display topology capability.
    private final @Nullable DisplayTopologyCapability topology;
    /// Explicit medium override bypassing display-reported medium.
    private @Nullable DisplayMedium displayMediumOverride;
    /// Explicit subpixel override bypassing automatic resolution.
    private @Nullable SubpixelLayout subpixelLayoutOverride;
    /// Effective display medium published to the environment.
    private DisplayMedium activeDisplayMedium = DisplayMedium.STANDARD;
    /// Effective display color space published to the environment.
    private DisplayColorSpace activeDisplayColorSpace = DisplayColorSpace.SRGB;
    /// Effective HDR headroom published to the environment.
    private float activeHDRHeadroom = 1.0f;
    /// Effective SDR reference white luminance reported by the active display.
    private float activeSDRWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Effective subpixel layout published to the environment.
    private SubpixelLayout activeSubpixelLayout = SubpixelLayout.NONE;
    /// Last subpixel layout delivered to the presenter, or null if untouched.
    private @Nullable SubpixelLayout configuredSubpixel;
    /// Last glyph hinting mode delivered to the presenter, or null if untouched.
    private @Nullable GlyphHintingMode configuredHinting;
    /// Last display color space delivered to the presenter, or null if untouched.
    private @Nullable DisplayColorSpace configuredColorSpace;
    /// Last HDR headroom delivered to the presenter.
    private float configuredHDRHeadroom = 1.0f;
    /// Last SDR white luminance delivered to the presenter.
    private float configuredSDRWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Last color-management policy delivered to the presenter.
    private ColorManagementPolicy configuredColorPolicy = ColorManagementPolicy.MANAGED;
    /// Last tone-mapping mode delivered to the presenter.
    private ToneMappingMode configuredToneMapping = ToneMappingMode.BT2408;
    /// Registered observers notified when the active display medium changes.
    private final List<Consumer<DisplayMedium>> displayMediumListeners = new java.util.ArrayList<>();

    /// Binds display selection and presenter updates to a single surface.
    SessionDisplayCalibration(Surface surface, UIRuntime ui, SurfacePresenter presenter, FramePump pump,
                              @Nullable DisplayTopologyCapability topology) {
        this.surface = surface;
        this.ui = ui;
        this.presenter = presenter;
        this.pump = pump;
        this.topology = topology;
    }

    /// Sets explicit medium and subpixel overrides for the next display refresh.
    void setDisplayOverrides(@Nullable DisplayMedium mediumOverride, @Nullable SubpixelLayout subpixelOverride) {
        displayMediumOverride = mediumOverride;
        subpixelLayoutOverride = subpixelOverride;
    }

    /// Returns the effective display medium resolved for this window.
    DisplayMedium displayMedium() {
        return activeDisplayMedium;
    }

    /// Returns the effective subpixel layout resolved for this window.
    SubpixelLayout resolvedSubpixelLayout() {
        return activeSubpixelLayout;
    }

    /// Subscribes an observer notified when the active display medium changes.
    Runnable addDisplayMediumListener(Consumer<DisplayMedium> listener) {
        java.util.Objects.requireNonNull(listener, "listener");
        displayMediumListeners.add(listener);
        return () -> displayMediumListeners.remove(listener);
    }

    /// Clears all display-medium observers on session close.
    void clearListeners() {
        displayMediumListeners.clear();
    }

    /// Applies host-controlled display keys to a new base environment.
    Environment withDisplay(Environment base) {
        return base.with(Environment.DISPLAY_MEDIUM, activeDisplayMedium)
                .with(Environment.DISPLAY_COLOR_SPACE, activeDisplayColorSpace)
                .with(Environment.HDR_HEADROOM, activeHDRHeadroom)
                .with(Environment.SUBPIXEL_LAYOUT, activeSubpixelLayout);
    }

    /// Finds the connected display containing the largest portion of this window, or the primary display.
    private @Nullable DisplayInfo resolveActiveDisplay() {
        if (topology == null) return null;
        @Unmodifiable List<DisplayInfo> displays = topology.displays();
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
    void refresh(SessionEnvironmentCoordinator owner, boolean allowBarrier) {
        @Nullable DisplayInfo display = resolveActiveDisplay();
        DisplayCapabilities caps = display == null ? DisplayCapabilities.DEFAULT : display.capabilities();
        DisplayMedium nextMedium = displayMediumOverride != null ? displayMediumOverride : caps.medium();
        DisplayColorSpace nextColorSpace = caps.colorSpace();
        float nextHeadroom = caps.hdrHeadroom();
        SubpixelLayout nextSubpixel = SubpixelLayoutResolver.resolve(
                caps.subpixelOrder(), nextMedium, surface.metrics().scaleFactor(), subpixelLayoutOverride);
        var environment = owner.rawEnvironment();
        GlyphHintingMode nextHinting = environment.get(Environment.GLYPH_HINTING);
        boolean mediumChanged = nextMedium != activeDisplayMedium;
        boolean envChanged = environment.get(Environment.DISPLAY_MEDIUM) != nextMedium
                || environment.get(Environment.SUBPIXEL_LAYOUT) != nextSubpixel
                || environment.get(Environment.DISPLAY_COLOR_SPACE) != nextColorSpace
                || Float.compare(environment.get(Environment.HDR_HEADROOM), nextHeadroom) != 0;
        activeDisplayMedium = nextMedium;
        activeDisplayColorSpace = nextColorSpace;
        activeHDRHeadroom = nextHeadroom;
        activeSDRWhiteNits = caps.sdrWhiteNits();
        activeSubpixelLayout = nextSubpixel;
        if (envChanged || mediumChanged) {
            owner.applyDisplayEnvironment(envChanged ? withDisplay(environment) : environment);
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
        syncPresenterColor(owner.rawEnvironment(), allowBarrier);
        if (mediumChanged && !displayMediumListeners.isEmpty()) {
            for (var listener : List.copyOf(displayMediumListeners)) {
                listener.accept(nextMedium);
            }
        }
    }

    /// Forwards changed display color capabilities and color-management preferences to the presenter.
    void syncPresenterColor(Environment environment, boolean allowBarrier) {
        DisplayColorSpace nextColorSpace = activeDisplayColorSpace;
        float nextHeadroom = activeHDRHeadroom;
        float nextWhite = activeSDRWhiteNits;
        ColorManagementPolicy nextPolicy = environment.get(Environment.COLOR_MANAGEMENT_POLICY);
        ToneMappingMode nextTone = environment.get(Environment.TONE_MAPPING_MODE);
        if (configuredColorSpace == nextColorSpace
                && Float.compare(configuredHDRHeadroom, nextHeadroom) == 0
                && Float.compare(configuredSDRWhiteNits, nextWhite) == 0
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
            configuredHDRHeadroom = nextHeadroom;
            configuredSDRWhiteNits = nextWhite;
            configuredColorPolicy = nextPolicy;
            configuredToneMapping = nextTone;
            return;
        }
        if (allowBarrier) {
            pump.runBarrier(() -> presenter.configureColor(
                    nextColorSpace, nextHeadroom, nextWhite, nextPolicy, nextTone));
            configuredColorSpace = nextColorSpace;
            configuredHDRHeadroom = nextHeadroom;
            configuredSDRWhiteNits = nextWhite;
            configuredColorPolicy = nextPolicy;
            configuredToneMapping = nextTone;
            if (ui.root() != null) ui.requestCommit(DirtyDomain.PAINT);
        }
    }
}
