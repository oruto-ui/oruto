package org.glavo.oruto.app;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GpuBackendKind;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuSwapchain;
import org.glavo.oruto.spi.gpu.SwapchainColorCapability;
import org.glavo.oruto.spi.gpu.SwapchainColorMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Negotiates on-demand wide-gamut and HDR swapchain promotion with demotion hysteresis.
/// Pure-SDR scenes never promote, while downgrades wait behind a one-shot deadline to prevent thrashing.
@NotNullByDefault
public final class SwapchainColorController {
    /// Default hysteresis delay before demoting an elevated swapchain back to a lower color mode.
    public static final long DEFAULT_DEMOTION_DELAY_NANOS = 2_000_000_000L;
    /// Cached host OS check for Windows scRGB white-level normalization.
    private static final boolean IS_WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("win");

    /// Monotonic delay applied before demoting to a lower-ranked swapchain mode.
    private final long demotionDelayNanos;
    /// Monotonic clock source returning nanoseconds.
    private final LongSupplier clock;
    /// Optional callback invoked once when a one-shot demotion deadline is armed.
    private final @Nullable Consumer<Long> scheduleDemotionDeadline;
    /// Optional observer invoked whenever the effective swapchain mode changes.
    private final @Nullable Consumer<SwapchainColorMode> modeListener;

    /// Display gamut reported for the owning window.
    private volatile DisplayColorSpace displayColorSpace = DisplayColorSpace.SRGB;
    /// Display HDR headroom multiplier relative to SDR diffuse white (`>= 1.0`).
    private volatile float displayHeadroom = 1.0f;
    /// Display SDR diffuse white luminance in nits.
    private volatile float sdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Active color-management policy.
    private volatile ColorManagementPolicy policy = ColorManagementPolicy.MANAGED;
    /// Active tone-mapping operator.
    private volatile ToneMappingMode toneMapping = ToneMappingMode.BT2408;
    /// Latest effective swapchain color mode published to callers.
    private volatile SwapchainColorMode activeMode = SwapchainColorMode.SDR_SRGB;

    /// Swapchain instance for which {@link #rejectedMask} and {@link #demotionDeadlineNanos} apply.
    private @Nullable GpuSwapchain boundSwapchain;
    /// Bitmask of modes that failed {@link SwapchainColorCapability#setMode} on the bound swapchain.
    private int rejectedMask;
    /// Armed monotonic timestamp for pending demotion, or {@link Long#MIN_VALUE} when none is pending.
    private long demotionDeadlineNanos = Long.MIN_VALUE;

    /// Creates a controller with the default 2-second demotion hysteresis and {@link System#nanoTime()}.
    public SwapchainColorController(@Nullable Consumer<Long> scheduleDemotionDeadline,
                                    @Nullable Consumer<SwapchainColorMode> modeListener) {
        this(DEFAULT_DEMOTION_DELAY_NANOS, System::nanoTime, scheduleDemotionDeadline, modeListener);
    }

    /// Creates a controller with explicit hysteresis delay and clock source.
    public SwapchainColorController(long demotionDelayNanos, LongSupplier clock,
                                    @Nullable Consumer<Long> scheduleDemotionDeadline,
                                    @Nullable Consumer<SwapchainColorMode> modeListener) {
        if (demotionDelayNanos < 0L) throw new IllegalArgumentException("demotionDelayNanos must be >= 0");
        this.demotionDelayNanos = demotionDelayNanos;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.scheduleDemotionDeadline = scheduleDemotionDeadline;
        this.modeListener = modeListener;
    }

    /// Updates display color capabilities and user color-management preferences from any thread.
    public void configure(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                          ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        this.displayColorSpace = Objects.requireNonNull(colorSpace, "colorSpace");
        this.displayHeadroom = Float.isFinite(hdrHeadroom) && hdrHeadroom >= 1.0f ? hdrHeadroom : 1.0f;
        this.sdrWhiteNits = Float.isFinite(sdrWhiteNits) && sdrWhiteNits > 0.0f
                ? sdrWhiteNits : Color.REFERENCE_SDR_WHITE_NITS;
        this.policy = Objects.requireNonNull(policy, "policy");
        this.toneMapping = Objects.requireNonNull(toneMapping, "toneMapping");
    }

    /// Returns the configured display HDR headroom multiplier (`>= 1.0`).
    public float displayHeadroom() {
        return displayHeadroom;
    }

    /// Returns the configured SDR diffuse white luminance in nits.
    public float sdrWhiteNits() {
        return sdrWhiteNits;
    }

    /// Returns the configured color-management policy.
    public ColorManagementPolicy policy() {
        return policy;
    }

    /// Returns the configured tone-mapping operator.
    public ToneMappingMode toneMapping() {
        return toneMapping;
    }

    /// Returns the latest effective swapchain color mode.
    public SwapchainColorMode activeMode() {
        return activeMode;
    }

    /// Clears swapchain-bound rejection flags and pending demotion state after device teardown.
    public void reset() {
        boundSwapchain = null;
        rejectedMask = 0;
        demotionDeadlineNanos = Long.MIN_VALUE;
        publishMode(SwapchainColorMode.SDR_SRGB);
    }

    /// Negotiates swapchain mode using the host's OS policy and delivers the matching {@link SceneColorConfig}.
    /// Returns {@code true} when the swapchain mode changed and the caller must invalidate retained damage.
    public boolean prepareFrame(GpuDevice device, GpuSwapchain swapchain,
                                Consumer<SceneColorConfig> configSink, Scene scene) {
        return prepareFrame(device.capabilities().backendKind(), IS_WINDOWS, swapchain, configSink, scene);
    }

    /// Negotiates swapchain mode for an explicit backend kind and delivers the matching {@link SceneColorConfig}.
    /// Returns {@code true} when the swapchain mode changed and the caller must invalidate retained damage.
    public boolean prepareFrame(GpuBackendKind backendKind, boolean windowsHost, GpuSwapchain swapchain,
                                Consumer<SceneColorConfig> configSink, Scene scene) {
        Objects.requireNonNull(backendKind, "backendKind");
        Objects.requireNonNull(swapchain, "swapchain");
        Objects.requireNonNull(configSink, "configSink");
        Objects.requireNonNull(scene, "scene");
        if (swapchain != boundSwapchain) {
            boundSwapchain = swapchain;
            rejectedMask = 0;
            demotionDeadlineNanos = Long.MIN_VALUE;
        }
        DisplayColorSpace ds = displayColorSpace;
        float dh = displayHeadroom;
        float wn = sdrWhiteNits;
        ColorManagementPolicy pol = policy;
        ToneMappingMode tm = toneMapping;
        boolean displayHdr = dh > 1.0f;
        boolean displayWide = displayHdr || ds != DisplayColorSpace.SRGB;
        boolean sceneHdr = scene.hasHdrContent();
        boolean sceneWide = scene.hasWideGamutContent();
        boolean wantHdr = displayHdr && (sceneHdr || pol == ColorManagementPolicy.EXACT_BYPASS);
        boolean wantWide = displayWide && (sceneWide || sceneHdr || pol == ColorManagementPolicy.EXACT_BYPASS);

        @Nullable SwapchainColorCapability cap = swapchain.queryCapability(SwapchainColorCapability.class);
        SwapchainColorMode current = cap == null ? SwapchainColorMode.SDR_SRGB : cap.activeMode();
        boolean switched = false;

        if (cap != null) {
            int maxAttempts = SwapchainColorMode.values().length;
            for (int attempt = 0; attempt < maxAttempts; attempt++) {
                SwapchainColorMode desired = chooseDesired(cap, wantHdr, wantWide, displayWide);
                if (desired == current) {
                    demotionDeadlineNanos = Long.MIN_VALUE;
                    break;
                }
                if (rank(desired) < rank(current)) {
                    long now = clock.getAsLong();
                    if (demotionDeadlineNanos == Long.MIN_VALUE) {
                        demotionDeadlineNanos = deadlineAfter(now, demotionDelayNanos);
                        if (scheduleDemotionDeadline != null) {
                            scheduleDemotionDeadline.accept(demotionDeadlineNanos);
                        }
                        break;
                    }
                    if (now < demotionDeadlineNanos) {
                        break;
                    }
                    demotionDeadlineNanos = Long.MIN_VALUE;
                    if (cap.setMode(desired)) {
                        switched = true;
                        current = cap.activeMode();
                        break;
                    }
                    rejectedMask |= 1 << desired.ordinal();
                    current = cap.activeMode();
                    if (desired == SwapchainColorMode.SDR_SRGB) break;
                } else {
                    demotionDeadlineNanos = Long.MIN_VALUE;
                    if (cap.setMode(desired)) {
                        switched = true;
                        current = cap.activeMode();
                        break;
                    }
                    rejectedMask |= 1 << desired.ordinal();
                    current = cap.activeMode();
                }
            }
        }

        boolean windowsScrgb = windowsHost
                && (backendKind == GpuBackendKind.D3D11 || backendKind == GpuBackendKind.VULKAN);
        SceneColorConfig config = switch (current) {
            case SDR_SRGB -> new SceneColorConfig(DisplayColorSpace.SRGB, 1.0f, 1.0f, tm, pol, wn, false);
            case WIDE_GAMUT_P3 -> new SceneColorConfig(DisplayColorSpace.DISPLAY_P3, 1.0f, 1.0f, tm, pol, wn, false);
            case HDR_SCRGB_LINEAR -> new SceneColorConfig(
                    DisplayColorSpace.EXTENDED_LINEAR_SRGB,
                    displayHdr ? dh : 1.0f,
                    windowsScrgb ? (wn / 80.0f) : 1.0f,
                    tm, pol, wn, false);
            case HDR_PQ10 -> new SceneColorConfig(
                    DisplayColorSpace.REC_2020,
                    displayHdr ? dh : 1.0f,
                    1.0f, tm, pol, wn, true);
        };
        configSink.accept(config);
        publishMode(current);
        return switched;
    }

    /// Selects the highest-ranked available mode satisfying scene demand and display capability.
    private SwapchainColorMode chooseDesired(SwapchainColorCapability cap, boolean wantHdr,
                                             boolean wantWide, boolean displayWide) {
        if (wantHdr) {
            if (isAvailable(cap, SwapchainColorMode.HDR_SCRGB_LINEAR)) return SwapchainColorMode.HDR_SCRGB_LINEAR;
            if (isAvailable(cap, SwapchainColorMode.HDR_PQ10)) return SwapchainColorMode.HDR_PQ10;
            if (displayWide && isAvailable(cap, SwapchainColorMode.WIDE_GAMUT_P3)) {
                return SwapchainColorMode.WIDE_GAMUT_P3;
            }
            return SwapchainColorMode.SDR_SRGB;
        }
        if (wantWide) {
            if (isAvailable(cap, SwapchainColorMode.WIDE_GAMUT_P3)) return SwapchainColorMode.WIDE_GAMUT_P3;
            if (isAvailable(cap, SwapchainColorMode.HDR_SCRGB_LINEAR)) return SwapchainColorMode.HDR_SCRGB_LINEAR;
            return SwapchainColorMode.SDR_SRGB;
        }
        return SwapchainColorMode.SDR_SRGB;
    }

    /// Returns whether {@code mode} is supported and has not failed on the current swapchain.
    private boolean isAvailable(SwapchainColorCapability cap, SwapchainColorMode mode) {
        if (mode == SwapchainColorMode.SDR_SRGB) return true;
        return (rejectedMask & (1 << mode.ordinal())) == 0 && cap.supportsMode(mode);
    }

    /// Ranks modes from lowest (SDR) to highest (extended linear scRGB).
    private static int rank(SwapchainColorMode mode) {
        return switch (mode) {
            case SDR_SRGB -> 0;
            case WIDE_GAMUT_P3 -> 1;
            case HDR_PQ10 -> 2;
            case HDR_SCRGB_LINEAR -> 3;
        };
    }

    /// Adds a nonnegative delay with saturation below {@link Long#MAX_VALUE}.
    private static long deadlineAfter(long now, long delay) {
        try {
            return Math.min(Long.MAX_VALUE - 1, Math.addExact(now, delay));
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE - 1;
        }
    }

    /// Updates {@link #activeMode} and notifies the optional listener on change.
    private void publishMode(SwapchainColorMode next) {
        if (activeMode == next) return;
        activeMode = next;
        if (modeListener != null) modeListener.accept(next);
    }
}
