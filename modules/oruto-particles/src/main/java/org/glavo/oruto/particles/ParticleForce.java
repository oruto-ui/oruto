package org.glavo.oruto.particles;

import org.jetbrains.annotations.NotNullByDefault;

/// Composable simulation force evaluated per particle without heap allocation.
@NotNullByDefault
public sealed interface ParticleForce
        permits ParticleForce.Gravity, ParticleForce.Drag, ParticleForce.Attractor,
                ParticleForce.Turbulence, ParticleForce.BoundsBounce {
    /// Constant linear acceleration in logical pixels per second squared.
    @NotNullByDefault
    record Gravity(float gx, float gy) implements ParticleForce {
        /// Validates finite gravity components.
        public Gravity {
            requireFinite(gx, "gx");
            requireFinite(gy, "gy");
        }
    }

    /// Exponential velocity damping coefficient ({@code exp(-coefficient * dt)}).
    @NotNullByDefault
    record Drag(float coefficient) implements ParticleForce {
        /// Validates finite non-negative damping.
        public Drag {
            if (!Float.isFinite(coefficient) || coefficient < 0f) {
                throw new IllegalArgumentException("coefficient must be finite and >= 0: " + coefficient);
            }
        }
    }

    /// Softened radial attractor (positive {@code strength} pulls, negative repels).
    @NotNullByDefault
    record Attractor(float x, float y, float strength, float softening) implements ParticleForce {
        /// Validates finite coordinates, strength, and strictly positive softening radius.
        public Attractor {
            requireFinite(x, "x");
            requireFinite(y, "y");
            requireFinite(strength, "strength");
            if (!Float.isFinite(softening) || softening <= 0f) {
                throw new IllegalArgumentException("softening must be finite and > 0: " + softening);
            }
        }
    }

    /// Deterministic 2D smooth value-noise curl/wind perturbation.
    @NotNullByDefault
    record Turbulence(float frequency, float strength, float timeScale) implements ParticleForce {
        /// Validates finite parameters and non-negative frequency.
        public Turbulence {
            if (!Float.isFinite(frequency) || frequency < 0f) {
                throw new IllegalArgumentException("frequency must be finite and >= 0: " + frequency);
            }
            requireFinite(strength, "strength");
            requireFinite(timeScale, "timeScale");
        }
    }

    /// Bounces live particles off the {@code [0, viewportWidth] x [0, viewportHeight]} edges.
    @NotNullByDefault
    record BoundsBounce(float restitution, boolean killOnBottom) implements ParticleForce {
        /// Validates restitution inside {@code [0, 1]}.
        public BoundsBounce {
            if (!Float.isFinite(restitution) || restitution < 0f || restitution > 1f) {
                throw new IllegalArgumentException("restitution must be in [0, 1]: " + restitution);
            }
        }
    }

    /// Smooth deterministic 2D value noise returning values in {@code [-1, 1]}.
    static float valueNoise2D(float x, float y) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        float fx = x - ix;
        float fy = y - iy;
        float ux = fx * fx * (3f - 2f * fx);
        float uy = fy * fy * (3f - 2f * fy);
        float n00 = hash2(ix, iy);
        float n10 = hash2(ix + 1, iy);
        float n01 = hash2(ix, iy + 1);
        float n11 = hash2(ix + 1, iy + 1);
        float nx0 = n00 + (n10 - n00) * ux;
        float nx1 = n01 + (n11 - n01) * ux;
        return nx0 + (nx1 - nx0) * uy;
    }

    /// Integer lattice hash mapped deterministically into {@code [-1, 1]}.
    private static float hash2(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= (h >>> 16);
        return ((h & 0x00FF_FFFF) / (float) 0x007F_FFFF) - 1f;
    }

    /// Ensures a scalar parameter is finite.
    private static void requireFinite(float value, String name) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }
}
