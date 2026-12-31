package org.glavo.oruto.particles;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Reusable zero-allocation flyweight configuring one newly spawned particle slot.
///
/// Instances are valid only during the enclosing spawn callback invocation.
@NotNullByDefault
public final class ParticleSpawnScope {
    /// Owning controller providing the flat SoA storage arrays.
    private final ParticleSystemController controller;
    /// Deterministic PRNG owned by the controller.
    private final ParticleRandom rng;
    /// Active SoA slot index, or {@code -1} when outside a spawn callback.
    private int index = -1;

    /// Creates a reusable spawn scope bound to {@code controller}.
    ParticleSpawnScope(ParticleSystemController controller, ParticleRandom rng) {
        this.controller = controller;
        this.rng = rng;
    }

    /// Activates this flyweight for slot {@code slotIndex}.
    void begin(int slotIndex) {
        this.index = slotIndex;
    }

    /// Deactivates this flyweight once the spawn callback returns.
    void end() {
        this.index = -1;
    }

    /// Validates that the scope is currently active and returns its slot index.
    private int slot() {
        int i = index;
        if (i < 0) {
            throw new IllegalStateException("ParticleSpawnScope is only valid inside a spawn callback");
        }
        return i;
    }

    /// Sets the initial position in widget-local coordinates.
    public ParticleSpawnScope position(float x, float y) {
        int i = slot();
        controller.x[i] = x;
        controller.y[i] = y;
        return this;
    }

    /// Offsets the current initial position.
    public ParticleSpawnScope offset(float dx, float dy) {
        int i = slot();
        controller.x[i] += dx;
        controller.y[i] += dy;
        return this;
    }

    /// Sets the initial velocity in logical pixels per second.
    public ParticleSpawnScope velocity(float vx, float vy) {
        int i = slot();
        controller.vx[i] = vx;
        controller.vy[i] = vy;
        return this;
    }

    /// Sets the initial velocity from polar magnitude and angle in radians.
    public ParticleSpawnScope velocityPolar(float speed, float angleRadians) {
        return velocity((float) Math.cos(angleRadians) * speed, (float) Math.sin(angleRadians) * speed);
    }

    /// Sets constant per-particle acceleration in logical pixels per second squared.
    public ParticleSpawnScope acceleration(float ax, float ay) {
        int i = slot();
        controller.ax[i] = ax;
        controller.ay[i] = ay;
        return this;
    }

    /// Sets per-particle exponential velocity damping.
    public ParticleSpawnScope drag(float damping) {
        int i = slot();
        controller.drag[i] = Math.max(0f, damping);
        return this;
    }

    /// Sets the initial rotation angle in radians.
    public ParticleSpawnScope rotation(float radians) {
        int i = slot();
        controller.rotation[i] = radians;
        return this;
    }

    /// Sets angular velocity in radians per second.
    public ParticleSpawnScope angularVelocity(float radiansPerSecond) {
        int i = slot();
        controller.angularVelocity[i] = radiansPerSecond;
        return this;
    }

    /// Sets the unscaled particle width and height in logical pixels.
    public ParticleSpawnScope size(float width, float height) {
        int i = slot();
        controller.width[i] = Math.max(0f, width);
        controller.height[i] = Math.max(0f, height);
        return this;
    }

    /// Sets a square unscaled particle size in logical pixels.
    public ParticleSpawnScope size(float size) {
        return size(size, size);
    }

    /// Sets linear start and end scale multipliers over the particle lifetime.
    public ParticleSpawnScope scale(float start, float end) {
        int i = slot();
        controller.startScale[i] = Math.max(0f, start);
        controller.endScale[i] = Math.max(0f, end);
        return this;
    }

    /// Sets the particle lifetime in seconds.
    public ParticleSpawnScope lifetime(float seconds) {
        int i = slot();
        controller.lifetime[i] = Math.max(0.001f, seconds);
        return this;
    }

    /// Sets a constant particle color across its lifetime.
    public ParticleSpawnScope color(Color color) {
        int i = slot();
        int packed = ParticleRandom.packColor(color);
        controller.startColorRgba[i] = packed;
        controller.endColorRgba[i] = packed;
        return this;
    }

    /// Sets start and end particle colors interpolated linearly across lifetime.
    public ParticleSpawnScope color(Color start, Color end) {
        int i = slot();
        controller.startColorRgba[i] = ParticleRandom.packColor(start);
        controller.endColorRgba[i] = ParticleRandom.packColor(end);
        return this;
    }

    /// Sets normalized fade-in and fade-out fractions applied to vertex alpha.
    public ParticleSpawnScope alphaEnvelope(float fadeInFraction, float fadeOutFraction) {
        int i = slot();
        controller.fadeIn[i] = Math.clamp(fadeInFraction, 0f, 1f);
        controller.fadeOut[i] = Math.clamp(fadeOutFraction, 0f, 1f);
        return this;
    }

    /// Selects the sprite sub-rectangle index used by {@link ParticleAtlas.SpriteSheet}.
    public ParticleSpawnScope spriteIndex(int spriteIndex) {
        int i = slot();
        controller.spriteIndex[i] = Math.max(0, spriteIndex);
        return this;
    }

    /// Returns a deterministic pseudorandom float in {@code [0, 1)}.
    public float nextFloat() {
        slot();
        return rng.nextFloat();
    }

    /// Returns a deterministic pseudorandom float in {@code [min, max)}.
    public float range(float min, float max) {
        slot();
        return rng.range(min, max);
    }

    /// Returns a deterministic pseudorandom integer in {@code [0, bound)}.
    public int nextInt(int bound) {
        slot();
        return rng.nextInt(bound);
    }

    /// Picks a random color from {@code palette} using the controller's deterministic PRNG.
    public Color pick(Color... palette) {
        slot();
        return rng.pick(palette);
    }
}
