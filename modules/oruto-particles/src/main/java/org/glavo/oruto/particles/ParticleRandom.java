package org.glavo.oruto.particles;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Deterministic allocation-free PRNG backed by SplitMix64 state.
@NotNullByDefault
public final class ParticleRandom {
    /// Current 64-bit generator state.
    private long state;

    /// Creates a generator initialized with {@code seed}.
    public ParticleRandom(long seed) {
        this.state = seed;
    }

    /// Resets the generator state to {@code seed}.
    public void setSeed(long seed) {
        this.state = seed;
    }

    /// Returns the next pseudorandom 64-bit value.
    public long nextLong() {
        long z = (state += 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /// Returns a uniformly distributed float in {@code [0, 1)}.
    public float nextFloat() {
        return (nextLong() >>> 40) * (1.0f / (1 << 24));
    }

    /// Returns a uniformly distributed float in {@code [min, max)}.
    public float range(float min, float max) {
        return min + (max - min) * nextFloat();
    }

    /// Returns a uniformly distributed integer in {@code [0, bound)}.
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive: " + bound);
        }
        return Math.floorMod(nextLong(), bound);
    }

    /// Returns a random element from {@code palette}.
    public Color pick(Color... palette) {
        if (palette.length == 0) {
            throw new IllegalArgumentException("palette must not be empty");
        }
        return palette[nextInt(palette.length)];
    }

    /// Packs {@code color} into straight sRGB with red in the low byte to match {@code TriangleMesh}.
    static int packColor(Color color) {
        Color srgb = color.toSRGB();
        int r = Math.round(Math.clamp(srgb.c0(), 0f, 1f) * 255f);
        int g = Math.round(Math.clamp(srgb.c1(), 0f, 1f) * 255f);
        int b = Math.round(Math.clamp(srgb.c2(), 0f, 1f) * 255f);
        int a = Math.round(Math.clamp(srgb.alpha(), 0f, 1f) * 255f);
        return r | (g << 8) | (b << 16) | (a << 24);
    }

    /// Unpacks a straight sRGB packed integer (red in the low byte) into a {@link Color}.
    static Color unpackColor(int packed) {
        return Color.srgb8(packed & 0xFF, (packed >>> 8) & 0xFF, (packed >>> 16) & 0xFF, (packed >>> 24) & 0xFF);
    }
}
