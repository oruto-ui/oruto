package org.glavo.oruto.particles;

import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Continuous or finite-duration particle emitter attached to a {@link ParticleSystemController}.
@NotNullByDefault
public final class ParticleEmitter {
    /// Emission rate in particles per second.
    private float particlesPerSecond;
    /// Spawn region evaluated in widget-local coordinates.
    private SpawnRegion region;
    /// Callback initializing each emitted particle slot.
    private Consumer<ParticleSpawnScope> spawner;
    /// Total emission duration in seconds ({@link Float#POSITIVE_INFINITY} for continuous).
    private float duration = Float.POSITIVE_INFINITY;
    /// Maximum particles emitted before stopping ({@link Integer#MAX_VALUE} for unlimited).
    private int maxCount = Integer.MAX_VALUE;
    /// Whether emission is currently enabled.
    private boolean enabled = true;
    /// Fractional emission accumulator carried across variable frame deltas.
    private float accumulator;
    /// Elapsed active emission time in seconds.
    private float elapsedSeconds;
    /// Total particles emitted since creation or last {@link #reset()}.
    private int emittedCount;
    /// Optional owner notification invoked when enabled state changes.
    private @Nullable Runnable stateListener;

    /// Creates an emitter configuration.
    private ParticleEmitter(float particlesPerSecond, SpawnRegion region, Consumer<ParticleSpawnScope> spawner) {
        if (!Float.isFinite(particlesPerSecond) || particlesPerSecond < 0f) {
            throw new IllegalArgumentException("particlesPerSecond must be finite and >= 0: " + particlesPerSecond);
        }
        this.particlesPerSecond = particlesPerSecond;
        this.region = Objects.requireNonNull(region, "region");
        this.spawner = Objects.requireNonNull(spawner, "spawner");
    }

    /// Creates a continuous emitter spawning {@code particlesPerSecond} particles inside {@code region}.
    public static ParticleEmitter rate(float particlesPerSecond, SpawnRegion region,
                                       Consumer<ParticleSpawnScope> spawner) {
        return new ParticleEmitter(particlesPerSecond, region, spawner);
    }

    /// Sets total emission duration in seconds ({@link Float#POSITIVE_INFINITY} for continuous).
    public ParticleEmitter duration(float seconds) {
        if (Float.isNaN(seconds) || seconds < 0f) {
            throw new IllegalArgumentException("duration must be non-negative: " + seconds);
        }
        this.duration = seconds;
        notifyStateChanged();
        return this;
    }

    /// Sets the maximum total particle count emitted by this emitter.
    public ParticleEmitter maxCount(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("maxCount must be >= 0: " + limit);
        }
        this.maxCount = limit;
        notifyStateChanged();
        return this;
    }

    /// Enables or disables emission.
    public ParticleEmitter enabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            notifyStateChanged();
        }
        return this;
    }

    /// Updates the emission rate in particles per second.
    public ParticleEmitter rate(float particlesPerSecond) {
        if (!Float.isFinite(particlesPerSecond) || particlesPerSecond < 0f) {
            throw new IllegalArgumentException("particlesPerSecond must be finite and >= 0: " + particlesPerSecond);
        }
        if (this.particlesPerSecond != particlesPerSecond) {
            this.particlesPerSecond = particlesPerSecond;
            notifyStateChanged();
        }
        return this;
    }

    /// Replaces the spawn region.
    public ParticleEmitter region(SpawnRegion region) {
        this.region = Objects.requireNonNull(region, "region");
        return this;
    }

    /// Replaces the particle spawner callback.
    public ParticleEmitter spawner(Consumer<ParticleSpawnScope> spawner) {
        this.spawner = Objects.requireNonNull(spawner, "spawner");
        return this;
    }

    /// Resets accumulator, elapsed duration, and emitted count so finite emitters can replay.
    public ParticleEmitter reset() {
        accumulator = 0f;
        elapsedSeconds = 0f;
        emittedCount = 0;
        notifyStateChanged();
        return this;
    }

    /// Emission rate in particles per second.
    public float particlesPerSecond() { return particlesPerSecond; }
    /// Configured spawn region.
    public SpawnRegion region() { return region; }
    /// Configured spawner callback.
    public Consumer<ParticleSpawnScope> spawner() { return spawner; }
    /// Emission duration in seconds.
    public float duration() { return duration; }
    /// Maximum particles allowed to emit.
    public int maxCount() { return maxCount; }
    /// Whether emission is enabled.
    public boolean isEnabled() { return enabled; }
    /// Elapsed active emission time in seconds.
    public float elapsedSeconds() { return elapsedSeconds; }
    /// Number of particles emitted so far.
    public int emittedCount() { return emittedCount; }

    /// Reports whether this emitter can still emit additional particles.
    public boolean isActive() {
        return enabled && particlesPerSecond > 0f && elapsedSeconds < duration && emittedCount < maxCount;
    }

    /// Advances emission time by {@code dt} and returns the whole number of particles due now.
    int advance(float dt) {
        if (!isActive() || dt <= 0f) {
            return 0;
        }
        float remaining = duration - elapsedSeconds;
        float step = Math.min(dt, remaining);
        elapsedSeconds += step;
        accumulator += particlesPerSecond * step;
        int due = (int) accumulator;
        if (due > 0) {
            accumulator -= due;
            int budget = maxCount - emittedCount;
            if (due > budget) {
                due = budget;
                accumulator = 0f;
            }
            emittedCount += due;
        }
        return due;
    }

    /// Installs or clears the owning controller notification hook.
    void setStateListener(@Nullable Runnable listener) {
        this.stateListener = listener;
    }

    /// Notifies the owning controller when activity conditions change.
    private void notifyStateChanged() {
        @Nullable Runnable listener = stateListener;
        if (listener != null) {
            listener.run();
        }
    }
}
