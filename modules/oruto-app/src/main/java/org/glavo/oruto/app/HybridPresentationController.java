package org.glavo.oruto.app;

import java.util.Objects;
import java.util.function.LongSupplier;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Decides lazy CPU-to-GPU promotion and hysteresis-gated demotion without mid-frame readback
/// or extra scene tree walks, modeled after {@link SwapchainColorController}.
@NotNullByDefault
public final class HybridPresentationController {
    /// Default sustained CPU frame budget before promotion triggers (10 ms).
    public static final long DEFAULT_CPU_FRAME_BUDGET_NANOS = 10_000_000L;
    /// Default number of consecutive slow active CPU frames required to trigger promotion.
    public static final int DEFAULT_SLOW_FRAME_STREAK = 3;
    /// Default fraction of viewport covered by optical glass or backdrop blur triggering promotion.
    public static final float DEFAULT_GLASS_COVERAGE_THRESHOLD = 0.25f;
    /// Default cumulative indexed mesh triangle threshold triggering promotion (256 particle quads).
    public static final int DEFAULT_PARTICLE_TRIANGLE_THRESHOLD = 512;
    /// Default cooldown after heavy triggers cease before idle demotion is allowed (30 s).
    public static final long DEFAULT_DEMOTION_COOLDOWN_NANOS = 30_000_000_000L;
    /// Default minimum time spent on GPU before demotion is permitted (10 s).
    public static final long DEFAULT_MIN_DWELL_NANOS = 10_000_000_000L;
    /// Default maximum promotions allowed per rolling 60-second window (anti-thrash guard).
    public static final int DEFAULT_MAX_PROMOTIONS_PER_MINUTE = 3;
    /// Rolling rate-limit window duration (60 s).
    private static final long ONE_MINUTE_NANOS = 60_000_000_000L;

    /// Immutable threshold and hysteresis settings for {@link HybridPresentationController}.
    @NotNullByDefault
    public record Config(
            long cpuFrameBudgetNanos,
            int slowFrameStreak,
            float glassCoverageThreshold,
            int particleTriangleThreshold,
            long demotionCooldownNanos,
            long minDwellNanos,
            int maxPromotionsPerMinute
    ) {
        /// Default desktop hybrid promotion/demotion thresholds.
        public static final Config DEFAULT = new Config(
                DEFAULT_CPU_FRAME_BUDGET_NANOS,
                DEFAULT_SLOW_FRAME_STREAK,
                DEFAULT_GLASS_COVERAGE_THRESHOLD,
                DEFAULT_PARTICLE_TRIANGLE_THRESHOLD,
                DEFAULT_DEMOTION_COOLDOWN_NANOS,
                DEFAULT_MIN_DWELL_NANOS,
                DEFAULT_MAX_PROMOTIONS_PER_MINUTE);

        /// Validates all thresholds and hysteresis durations.
        public Config {
            if (cpuFrameBudgetNanos < 0L) {
                throw new IllegalArgumentException("cpuFrameBudgetNanos must be >= 0");
            }
            if (slowFrameStreak < 1) {
                throw new IllegalArgumentException("slowFrameStreak must be >= 1");
            }
            if (!Float.isFinite(glassCoverageThreshold) || glassCoverageThreshold <= 0f || glassCoverageThreshold > 1f) {
                throw new IllegalArgumentException("glassCoverageThreshold must be in (0, 1]");
            }
            if (particleTriangleThreshold < 1) {
                throw new IllegalArgumentException("particleTriangleThreshold must be >= 1");
            }
            if (demotionCooldownNanos < 0L) {
                throw new IllegalArgumentException("demotionCooldownNanos must be >= 0");
            }
            if (minDwellNanos < 0L) {
                throw new IllegalArgumentException("minDwellNanos must be >= 0");
            }
            if (maxPromotionsPerMinute < 1) {
                throw new IllegalArgumentException("maxPromotionsPerMinute must be >= 1");
            }
        }
    }

    /// Action recommended at a frame or lifecycle boundary.
    @NotNullByDefault
    public enum DecisionKind {
        /// Remain on pure CPU presentation.
        HOLD_CPU,
        /// Atomically promote the surface to GPU presentation.
        PROMOTE_TO_GPU,
        /// Remain on GPU presentation.
        HOLD_GPU,
        /// Atomically demote the surface back to CPU and release GPU resources.
        DEMOTE_TO_CPU
    }

    /// Machine-readable reason explaining the latest hybrid decision for telemetry and HUD diagnostics.
    @NotNullByDefault
    public enum Reason {
        /// Hybrid presentation policy is disabled.
        POLICY_DISABLED,
        /// Cold-starting on pure CPU with zero GPU driver initialization.
        COLD_START_CPU,
        /// Scene contains an active external surface such as a 3D viewport or video surface.
        ACTIVE_3D_SURFACE,
        /// Scene contains a high triangle count indicative of dense particle layers.
        HIGH_PARTICLE_COUNT,
        /// Scene requires HDR or wide-gamut swapchain presentation.
        HDR_OR_WIDE_GAMUT,
        /// CPU render time exceeded the frame budget for consecutive active frames.
        SUSTAINED_SLOW_CPU_FRAMES,
        /// Large-area optical glass or backdrop blur exceeded viewport coverage threshold.
        HEAVY_GLASS_COVERAGE,
        /// Promotion suppressed by the rolling per-minute anti-thrash guard.
        PROMOTION_RATE_LIMITED,
        /// No compatible GPU backend candidate was available on promotion.
        NO_GPU_AVAILABLE,
        /// Heavy workload remains active on GPU.
        HEAVY_WORKLOAD_ACTIVE,
        /// Minimum GPU dwell period has not elapsed yet.
        DWELL_TIME_PENDING,
        /// Idle cooldown period has not elapsed yet.
        COOLDOWN_PENDING,
        /// Idle cooldown elapsed without heavy triggers; demoting to CPU.
        IDLE_COOLDOWN_ELAPSED,
        /// Window hibernated under adaptive hybrid policy; releasing GPU memory.
        HIBERNATED
    }

    /// Immutable transition recommendation with its explanation.
    @NotNullByDefault
    public record Decision(DecisionKind kind, Reason reason) {
        /// Validates non-null kind and reason.
        public Decision {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /// Active hybrid presentation policy.
    private final HybridPresentationPolicy policy;
    /// Threshold and hysteresis configuration.
    private final Config config;
    /// Monotonic clock source returning nanoseconds.
    private final LongSupplier clock;
    /// Circular buffer retaining timestamps of recent successful promotions for rate limiting.
    private final long[] promotionTimestamps;
    /// Next write slot inside {@link #promotionTimestamps}.
    private int promotionWriteIndex;
    /// Number of valid timestamps currently stored inside {@link #promotionTimestamps}.
    private int promotionHistoryCount;
    /// Consecutive active CPU frames exceeding {@link Config#cpuFrameBudgetNanos()}.
    private int slowStreak;
    /// Total successful promotions since creation or reset.
    private int promotionCount;
    /// Total successful demotions since creation or reset.
    private int demotionCount;
    /// Whether the presenter is currently promoted to GPU presentation.
    private boolean promoted;
    /// Monotonic timestamp of the most recent promotion to GPU.
    private long promotedAtNanos = Long.MIN_VALUE;
    /// Monotonic timestamp when heavy triggers were last observed on GPU.
    private long lastHeavyNanos = Long.MIN_VALUE;
    /// Latest published transition or hold reason.
    private volatile Reason lastReason;

    /// Creates a controller with default thresholds and {@link System#nanoTime()}.
    public HybridPresentationController(HybridPresentationPolicy policy) {
        this(policy, Config.DEFAULT, System::nanoTime);
    }

    /// Creates a controller with explicit thresholds and monotonic clock source.
    public HybridPresentationController(HybridPresentationPolicy policy, Config config, LongSupplier clock) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.config = Objects.requireNonNull(config, "config");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.promotionTimestamps = new long[config.maxPromotionsPerMinute()];
        this.lastReason = policy == HybridPresentationPolicy.DISABLED ? Reason.POLICY_DISABLED : Reason.COLD_START_CPU;
    }

    /// Returns the configured hybrid presentation policy.
    public HybridPresentationPolicy policy() {
        return policy;
    }

    /// Returns the configured thresholds and hysteresis parameters.
    public Config config() {
        return config;
    }

    /// Returns the latest decision reason safe to read from any thread.
    public Reason lastReason() {
        return lastReason;
    }

    /// Returns whether the controller considers the presenter currently promoted to GPU.
    public boolean isPromoted() {
        return promoted;
    }

    /// Returns the current consecutive slow CPU frame streak.
    public int slowFrameStreak() {
        return slowStreak;
    }

    /// Returns the cumulative number of successful promotions.
    public int promotionCount() {
        return promotionCount;
    }

    /// Returns the cumulative number of successful demotions.
    public int demotionCount() {
        return demotionCount;
    }

    /// Evaluates a completed CPU frame and determines whether to promote to GPU.
    public Decision evaluateCPUFrame(Scene scene, @Nullable PresentationMetrics metrics) {
        Objects.requireNonNull(scene, "scene");
        if (policy == HybridPresentationPolicy.DISABLED) {
            lastReason = Reason.POLICY_DISABLED;
            return new Decision(DecisionKind.HOLD_CPU, Reason.POLICY_DISABLED);
        }
        long now = clock.getAsLong();
        @Nullable Reason trigger = detectHeavySceneTrigger(scene);
        if (trigger == null) {
            if (metrics != null && metrics.rasterNanos() > config.cpuFrameBudgetNanos()) {
                slowStreak++;
                if (slowStreak >= config.slowFrameStreak()) {
                    trigger = Reason.SUSTAINED_SLOW_CPU_FRAMES;
                }
            } else {
                slowStreak = 0;
            }
        } else {
            slowStreak = 0;
        }
        if (trigger == null) {
            lastReason = Reason.COLD_START_CPU;
            return new Decision(DecisionKind.HOLD_CPU, Reason.COLD_START_CPU);
        }
        if (isRateLimited(now)) {
            lastReason = Reason.PROMOTION_RATE_LIMITED;
            return new Decision(DecisionKind.HOLD_CPU, Reason.PROMOTION_RATE_LIMITED);
        }
        lastReason = trigger;
        return new Decision(DecisionKind.PROMOTE_TO_GPU, trigger);
    }

    /// Evaluates GPU retention or adaptive idle demotion for the current scene.
    public Decision evaluateGPUFrame(Scene scene, boolean idle) {
        Objects.requireNonNull(scene, "scene");
        if (policy == HybridPresentationPolicy.DISABLED) {
            lastReason = Reason.POLICY_DISABLED;
            return new Decision(DecisionKind.HOLD_GPU, Reason.POLICY_DISABLED);
        }
        if (policy == HybridPresentationPolicy.LAZY_PROMOTE) {
            return new Decision(DecisionKind.HOLD_GPU, lastReason);
        }
        long now = clock.getAsLong();
        @Nullable Reason trigger = detectHeavySceneTrigger(scene);
        if (trigger != null) {
            lastHeavyNanos = now;
            lastReason = Reason.HEAVY_WORKLOAD_ACTIVE;
            return new Decision(DecisionKind.HOLD_GPU, Reason.HEAVY_WORKLOAD_ACTIVE);
        }
        if (!idle) {
            lastReason = Reason.HEAVY_WORKLOAD_ACTIVE;
            return new Decision(DecisionKind.HOLD_GPU, Reason.HEAVY_WORKLOAD_ACTIVE);
        }
        if (promotedAtNanos != Long.MIN_VALUE && now - promotedAtNanos < config.minDwellNanos()) {
            lastReason = Reason.DWELL_TIME_PENDING;
            return new Decision(DecisionKind.HOLD_GPU, Reason.DWELL_TIME_PENDING);
        }
        long reference = lastHeavyNanos == Long.MIN_VALUE ? promotedAtNanos : lastHeavyNanos;
        if (reference != Long.MIN_VALUE && now - reference < config.demotionCooldownNanos()) {
            lastReason = Reason.COOLDOWN_PENDING;
            return new Decision(DecisionKind.HOLD_GPU, Reason.COOLDOWN_PENDING);
        }
        lastReason = Reason.IDLE_COOLDOWN_ELAPSED;
        return new Decision(DecisionKind.DEMOTE_TO_CPU, Reason.IDLE_COOLDOWN_ELAPSED);
    }

    /// Evaluates window hibernation; demotes to CPU immediately when running under {@link HybridPresentationPolicy#ADAPTIVE_HYBRID}.
    public Decision onHibernated() {
        slowStreak = 0;
        if (policy == HybridPresentationPolicy.ADAPTIVE_HYBRID && promoted) {
            lastReason = Reason.HIBERNATED;
            return new Decision(DecisionKind.DEMOTE_TO_CPU, Reason.HIBERNATED);
        }
        return new Decision(promoted ? DecisionKind.HOLD_GPU : DecisionKind.HOLD_CPU, lastReason);
    }

    /// Records a successful promotion to GPU presentation.
    public void onPromoted(Reason reason) {
        long now = clock.getAsLong();
        promoted = true;
        promotedAtNanos = now;
        lastHeavyNanos = now;
        slowStreak = 0;
        promotionCount++;
        lastReason = Objects.requireNonNull(reason, "reason");
        promotionTimestamps[promotionWriteIndex] = now;
        promotionWriteIndex = (promotionWriteIndex + 1) % promotionTimestamps.length;
        if (promotionHistoryCount < promotionTimestamps.length) promotionHistoryCount++;
    }

    /// Records that no GPU backend candidate could be opened during an attempted promotion.
    public void onPromotionFailed() {
        slowStreak = 0;
        lastReason = Reason.NO_GPU_AVAILABLE;
    }

    /// Records a completed demotion back to pure CPU presentation.
    public void onDemoted(Reason reason) {
        promoted = false;
        promotedAtNanos = Long.MIN_VALUE;
        lastHeavyNanos = Long.MIN_VALUE;
        slowStreak = 0;
        demotionCount++;
        lastReason = Objects.requireNonNull(reason, "reason");
    }

    /// Clears transient streak and promotion state while preserving configured policy and thresholds.
    public void reset() {
        promoted = false;
        promotedAtNanos = Long.MIN_VALUE;
        lastHeavyNanos = Long.MIN_VALUE;
        slowStreak = 0;
        promotionWriteIndex = 0;
        promotionHistoryCount = 0;
        lastReason = policy == HybridPresentationPolicy.DISABLED ? Reason.POLICY_DISABLED : Reason.COLD_START_CPU;
    }

    /// Inspects pre-aggregated {@link Scene} summary fields in O(1) without walking the scene tree.
    private @Nullable Reason detectHeavySceneTrigger(Scene scene) {
        if (scene.hasExternalSurfaces()) {
            return Reason.ACTIVE_3D_SURFACE;
        }
        if (scene.hasHDRContent() || scene.hasWideGamutContent()) {
            return Reason.HDR_OR_WIDE_GAMUT;
        }
        if (scene.meshTriangleCount() >= config.particleTriangleThreshold()) {
            return Reason.HIGH_PARTICLE_COUNT;
        }
        double viewportArea = (double) scene.viewportSize().width() * scene.viewportSize().height();
        if (viewportArea > 0.0 && scene.backdropEffectArea() >= viewportArea * config.glassCoverageThreshold()) {
            return Reason.HEAVY_GLASS_COVERAGE;
        }
        return null;
    }

    /// Returns {@code true} when {@link Config#maxPromotionsPerMinute()} promotions occurred in the last 60 seconds.
    private boolean isRateLimited(long now) {
        int recent = 0;
        for (int i = 0; i < promotionHistoryCount; i++) {
            if (now - promotionTimestamps[i] < ONE_MINUTE_NANOS) {
                recent++;
            }
        }
        return recent >= config.maxPromotionsPerMinute();
    }
}
