package org.glavo.oruto.particles;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Reusable zero-allocation flyweight exposing one live particle slot during a custom update pass.
///
/// Instances are valid only during the enclosing update callback invocation.
@NotNullByDefault
public final class ParticleUpdateScope {
    /// Owning controller providing the flat SoA storage arrays.
    private final ParticleSystemController controller;
    /// Active SoA slot index, or {@code -1} when outside an update callback.
    private int index = -1;
    /// Current clamped step duration in seconds.
    private float dt;
    /// Active container width in logical pixels.
    private float viewportWidth;
    /// Active container height in logical pixels.
    private float viewportHeight;
    /// Whether the callback requested immediate termination of this particle.
    private boolean killed;

    /// Creates a reusable update scope bound to {@code controller}.
    ParticleUpdateScope(ParticleSystemController controller) {
        this.controller = controller;
    }

    /// Activates this flyweight for {@code slotIndex} and the current simulation step.
    void begin(int slotIndex, float dt, float viewportWidth, float viewportHeight) {
        this.index = slotIndex;
        this.dt = dt;
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
        this.killed = false;
    }

    /// Deactivates this flyweight once the update callback returns.
    void end() {
        this.index = -1;
    }

    /// Returns whether {@link #kill()} was called for the current particle.
    boolean isKilled() {
        return killed;
    }

    /// Validates that the scope is active and returns its slot index.
    private int slot() {
        int i = index;
        if (i < 0) {
            throw new IllegalStateException("ParticleUpdateScope is only valid inside an update callback");
        }
        return i;
    }

    /// Current X coordinate in logical pixels.
    public float x() { return controller.x[slot()]; }
    /// Updates the X coordinate in logical pixels.
    public void x(float value) { controller.x[slot()] = value; }

    /// Current Y coordinate in logical pixels.
    public float y() { return controller.y[slot()]; }
    /// Updates the Y coordinate in logical pixels.
    public void y(float value) { controller.y[slot()] = value; }

    /// Current horizontal velocity in logical pixels per second.
    public float vx() { return controller.vx[slot()]; }
    /// Updates horizontal velocity.
    public void vx(float value) { controller.vx[slot()] = value; }

    /// Current vertical velocity in logical pixels per second.
    public float vy() { return controller.vy[slot()]; }
    /// Updates vertical velocity.
    public void vy(float value) { controller.vy[slot()] = value; }

    /// Current horizontal acceleration.
    public float ax() { return controller.ax[slot()]; }
    /// Updates horizontal acceleration.
    public void ax(float value) { controller.ax[slot()] = value; }

    /// Current vertical acceleration.
    public float ay() { return controller.ay[slot()]; }
    /// Updates vertical acceleration.
    public void ay(float value) { controller.ay[slot()] = value; }

    /// Current rotation in radians.
    public float rotation() { return controller.rotation[slot()]; }
    /// Updates rotation in radians.
    public void rotation(float value) { controller.rotation[slot()] = value; }

    /// Current angular velocity in radians per second.
    public float angularVelocity() { return controller.angularVelocity[slot()]; }
    /// Updates angular velocity in radians per second.
    public void angularVelocity(float value) { controller.angularVelocity[slot()] = value; }

    /// Unscaled particle width in logical pixels.
    public float sizeX() { return controller.width[slot()]; }
    /// Updates unscaled particle width.
    public void sizeX(float value) { controller.width[slot()] = Math.max(0f, value); }

    /// Unscaled particle height in logical pixels.
    public float sizeY() { return controller.height[slot()]; }
    /// Updates unscaled particle height.
    public void sizeY(float value) { controller.height[slot()] = Math.max(0f, value); }

    /// Elapsed age in seconds.
    public float age() { return controller.age[slot()]; }
    /// Total lifetime in seconds.
    public float lifetime() { return controller.lifetime[slot()]; }

    /// Normalized progress {@code clamp(age / lifetime, 0, 1)}.
    public float normalizedAge() {
        int i = slot();
        return Math.clamp(controller.age[i] / controller.lifetime[i], 0f, 1f);
    }

    /// Current clamped step duration in seconds.
    public float dt() {
        slot();
        return dt;
    }

    /// Current container width in logical pixels.
    public float viewportWidth() {
        slot();
        return viewportWidth;
    }

    /// Current container height in logical pixels.
    public float viewportHeight() {
        slot();
        return viewportHeight;
    }

    /// Returns the particle start color.
    public Color color() {
        return ParticleRandom.unpackColor(controller.startColorRgba[slot()]);
    }

    /// Sets both start and end colors to {@code color}.
    public void color(Color color) {
        int i = slot();
        int packed = ParticleRandom.packColor(color);
        controller.startColorRgba[i] = packed;
        controller.endColorRgba[i] = packed;
    }

    /// Sets distinct start and end colors.
    public void color(Color start, Color end) {
        int i = slot();
        controller.startColorRgba[i] = ParticleRandom.packColor(start);
        controller.endColorRgba[i] = ParticleRandom.packColor(end);
    }

    /// Marks the current particle for O(1) swap-removal after the callback returns.
    public void kill() {
        slot();
        this.killed = true;
    }
}
