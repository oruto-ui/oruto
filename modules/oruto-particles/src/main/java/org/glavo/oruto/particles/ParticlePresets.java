package org.glavo.oruto.particles;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Turnkey presets for common celebratory, kinetic, and ambient particle effects.
///
/// Presets store gravity and damping directly per particle so distinct burst styles can share
/// a single {@link ParticleSystemController} without conflicting global forces.
@NotNullByDefault
public final class ParticlePresets {
    /// Vivid palette used by {@link #confettiBurst}.
    private static final Color[] CONFETTI_PALETTE = {
            Color.argb8(0xFF_FF5F56),
            Color.argb8(0xFF_FFBD2E),
            Color.argb8(0xFF_27C93F),
            Color.argb8(0xFF_3B82F6),
            Color.argb8(0xFF_A855F7),
            Color.argb8(0xFF_EC4899)
    };
    /// Warm additive palette used by {@link #sparksBurst}.
    private static final Color[] SPARKS_PALETTE = {
            Color.argb8(0xFF_FFF3B0),
            Color.argb8(0xFF_FFD166),
            Color.argb8(0xFF_FF8A3D),
            Color.argb8(0xFF_FF5436)
    };

    /// Utility holder only.
    private ParticlePresets() {}

    /// Emits a celebratory upward fan of rotating multi-color confetti pieces at {@code (x, y)}.
    public static void confettiBurst(ParticleSystemController controller, float x, float y, int count) {
        controller.burst(count, x, y, p -> p
                .velocityPolar(p.range(120f, 360f), p.range((float) (-Math.PI * 0.88), (float) (-Math.PI * 0.12)))
                .acceleration(p.range(-30f, 30f), 460f)
                .drag(1.6f)
                .rotation(p.range(0f, SpawnRegion.TWO_PI))
                .angularVelocity(p.range(-9f, 9f))
                .size(p.range(5f, 10f), p.range(4f, 7f))
                .scale(1f, 0.75f)
                .lifetime(p.range(1.1f, 2.2f))
                .color(p.pick(CONFETTI_PALETTE))
                .alphaEnvelope(0.03f, 0.25f)
                .spriteIndex(ParticleAtlas.ProceduralSprites.SLOT_DISC));
    }

    /// Emits a radial burst of warm high-velocity sparks designed for {@code BlendMode.PLUS}.
    public static void sparksBurst(ParticleSystemController controller, float x, float y, int count) {
        controller.burst(count, x, y, p -> {
            Color hot = p.pick(SPARKS_PALETTE);
            Color ember = Color.srgb(hot.toSRGB().c0(), hot.toSRGB().c1() * 0.35f, 0.08f, 0f);
            p.velocityPolar(p.range(90f, 320f), p.range(0f, SpawnRegion.TWO_PI))
                    .acceleration(0f, 260f)
                    .drag(2.2f)
                    .size(p.range(8f, 18f))
                    .scale(1.1f, 0.35f)
                    .lifetime(p.range(0.35f, 0.9f))
                    .color(hot, ember)
                    .alphaEnvelope(0.04f, 0.55f)
                    .spriteIndex(ParticleAtlas.ProceduralSprites.SLOT_GLOW);
        });
    }

    /// Creates a continuous top-edge snowfall emitter covering the full container width.
    public static ParticleEmitter snowEmitter(float particlesPerSecond) {
        return ParticleEmitter.rate(particlesPerSecond, new SpawnRegion.NormalizedRect(0f, 0f, 1f, 0f), p -> p
                .offset(0f, -6f)
                .velocity(p.range(-22f, 22f), p.range(28f, 68f))
                .rotation(p.range(0f, SpawnRegion.TWO_PI))
                .angularVelocity(p.range(-0.8f, 0.8f))
                .size(p.range(4f, 9f))
                .scale(1f, 0.8f)
                .lifetime(p.range(4.5f, 8.5f))
                .color(Color.srgb(0.92f, 0.96f, 1f, p.range(0.45f, 0.92f)))
                .alphaEnvelope(0.08f, 0.22f)
                .spriteIndex(ParticleAtlas.ProceduralSprites.SLOT_DISC));
    }

    /// Creates a subtle continuous ambient dust emitter distributed across the entire container.
    public static ParticleEmitter ambientDustEmitter(float particlesPerSecond) {
        return ParticleEmitter.rate(particlesPerSecond, new SpawnRegion.NormalizedRect(0f, 0f, 1f, 1f), p -> p
                .velocity(p.range(-10f, 10f), p.range(-14f, -3f))
                .size(p.range(4f, 12f))
                .scale(0.6f, 1.15f)
                .lifetime(p.range(3.5f, 7.0f))
                .color(Color.srgb(0.85f, 0.92f, 1f, p.range(0.18f, 0.42f)))
                .alphaEnvelope(0.25f, 0.35f)
                .spriteIndex(ParticleAtlas.ProceduralSprites.SLOT_GLOW));
    }
}
