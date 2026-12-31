package org.glavo.oruto.particles.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.particles.ParticleAtlas;
import org.glavo.oruto.particles.ParticleEmitter;
import org.glavo.oruto.particles.ParticleForce;
import org.glavo.oruto.particles.ParticlePresets;
import org.glavo.oruto.particles.ParticleSystemController;
import org.glavo.oruto.particles.SpawnRegion;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Headless unit tests verifying SoA particle determinism, compaction, forces, emitters, and atlas generation.
@NotNullByDefault
class ParticleSimulationTest {
    /// Identical seeds, spawns, forces, and fixed steps must produce bit-exact identical state.
    @Test
    void deterministicSimulationMatchesBitForBit() {
        var first = new ParticleSystemController(256).seed(42L)
                .addForce(new ParticleForce.Gravity(0f, 180f))
                .addForce(new ParticleForce.Drag(0.8f))
                .addForce(new ParticleForce.Turbulence(0.02f, 40f, 1.5f));
        var second = new ParticleSystemController(256).seed(42L)
                .addForce(new ParticleForce.Gravity(0f, 180f))
                .addForce(new ParticleForce.Drag(0.8f))
                .addForce(new ParticleForce.Turbulence(0.02f, 40f, 1.5f));

        ParticlePresets.confettiBurst(first, 150f, 120f, 80);
        ParticlePresets.confettiBurst(second, 150f, 120f, 80);

        for (int i = 0; i < 25; i++) {
            assertTrue(first.step(1f / 60f, 400f, 300f));
            assertTrue(second.step(1f / 60f, 400f, 300f));
            assertEquals(first.activeCount(), second.activeCount());
            assertEquals(first.activeBounds(), second.activeBounds());
        }
    }

    /// Bursting beyond capacity clamps cleanly, and O(1) swap-remove compacts all expired particles to zero.
    @Test
    void capacityClampAndCompaction() {
        var controller = new ParticleSystemController(32).seed(7L);
        controller.burst(100, 50f, 60f, p -> p
                .velocity(p.range(-10f, 10f), p.range(-10f, 10f))
                .size(6f)
                .lifetime(0.12f)
                .color(Color.WHITE));

        assertEquals(32, controller.activeCount());
        assertEquals(32, controller.activeCountSignal().peek());
        assertFalse(controller.activeBounds().isEmpty());

        for (int i = 0; i < 5; i++) {
            controller.step(0.04f, 200f, 200f);
        }
        assertEquals(0, controller.activeCount());
        assertEquals(0, controller.activeCountSignal().peek());
        assertTrue(controller.activeBounds().isEmpty());
    }

    /// Gravity, Drag, Attractor, Turbulence, and BoundsBounce each enforce their physical invariants.
    @Test
    void physicsForcesBehaveCorrectly() {
        // Gravity accelerates downward.
        var gravity = new ParticleSystemController(8)
                .addForce(new ParticleForce.Gravity(0f, 500f));
        gravity.burst(1, 50f, 50f, p -> p.size(4f).lifetime(2f));
        gravity.step(0.05f, 200f, 200f);
        float yAfterGravity = gravity.activeBounds().centerY();
        assertTrue(yAfterGravity > 50f, "Gravity must pull particle downward: " + yAfterGravity);

        // Drag reduces travel distance monotonically compared to undamped motion.
        var undamped = new ParticleSystemController(8);
        var damped = new ParticleSystemController(8).addForce(new ParticleForce.Drag(8f));
        undamped.burst(1, 10f, 10f, p -> p.velocity(100f, 0f).size(2f).lifetime(2f));
        damped.burst(1, 10f, 10f, p -> p.velocity(100f, 0f).size(2f).lifetime(2f));
        for (int i = 0; i < 10; i++) {
            undamped.step(0.02f, 400f, 200f);
            damped.step(0.02f, 400f, 200f);
        }
        assertTrue(damped.activeBounds().centerX() < undamped.activeBounds().centerX());

        // Attractor pulls a stationary particle toward the target.
        var attractor = new ParticleSystemController(8)
                .addForce(new ParticleForce.Attractor(100f, 50f, 200_000f, 12f));
        attractor.burst(1, 20f, 50f, p -> p.size(2f).lifetime(2f));
        for (int i = 0; i < 8; i++) {
            attractor.step(0.02f, 200f, 200f);
        }
        assertTrue(attractor.activeBounds().centerX() > 20f);

        // Turbulence keeps positions finite and moves stationary particles.
        var turb = new ParticleSystemController(8)
                .addForce(new ParticleForce.Turbulence(0.05f, 300f, 1f));
        turb.burst(1, 40f, 40f, p -> p.size(4f).lifetime(2f));
        for (int i = 0; i < 10; i++) {
            turb.step(0.02f, 200f, 200f);
        }
        assertTrue(Float.isFinite(turb.activeBounds().centerX()));
        assertTrue(Float.isFinite(turb.activeBounds().centerY()));
        assertNotEquals(40f, turb.activeBounds().centerX());

        // BoundsBounce clamps particles inside [0, width] x [0, height] and killOnBottom removes fallen ones.
        var bounce = new ParticleSystemController(8)
                .addForce(new ParticleForce.BoundsBounce(0.8f, false));
        bounce.burst(1, 95f, 50f, p -> p.velocity(400f, 0f).size(2f).lifetime(2f));
        bounce.step(0.05f, 100f, 100f);
        assertTrue(bounce.activeBounds().centerX() <= 100f);

        var killFloor = new ParticleSystemController(8)
                .addForce(new ParticleForce.BoundsBounce(0.5f, true));
        killFloor.burst(1, 50f, 95f, p -> p.velocity(0f, 500f).size(2f).lifetime(2f));
        killFloor.step(0.05f, 100f, 100f);
        assertEquals(0, killFloor.activeCount());
    }

    /// Finite emitters deactivate automatically after duration or maxCount, while continuous ones stay active.
    @Test
    void finiteAndContinuousEmitters() {
        var controller = new ParticleSystemController(128).seed(11L);
        var finite = ParticleEmitter.rate(40f, new SpawnRegion.Point(10f, 10f), p -> p.lifetime(1f).size(4f))
                .duration(0.1f);
        var continuous = ParticlePresets.snowEmitter(10f);

        controller.addEmitter(finite);
        assertTrue(controller.hasActiveEmitters());
        for (int i = 0; i < 4; i++) {
            controller.step(0.04f, 200f, 200f);
        }
        assertFalse(finite.isActive());
        assertFalse(controller.hasActiveEmitters());

        controller.clearEmitters();
        controller.addEmitter(continuous);
        assertTrue(controller.hasActiveEmitters());
        continuous.enabled(false);
        assertFalse(controller.hasActiveEmitters());
    }

    /// Clamps excessively large frame deltas so pauses never explode positions.
    @Test
    void deltaClampingPreventsExplosion() {
        var controller = new ParticleSystemController(8).maxDeltaSeconds(0.05f);
        controller.burst(1, 10f, 10f, p -> p.velocity(100f, 0f).size(2f).lifetime(5f));
        controller.step(10.0f, 500f, 500f);
        // Clamped to 0.05s * 100 px/s = 5 px displacement.
        assertEquals(15f, controller.activeBounds().centerX(), 0.01f);
    }

    /// Procedural 2x2 sprite atlas has valid RGBA8 layout with opaque sprite centers and transparent gutters.
    @Test
    void proceduralSpriteAtlasHasFourDistinctSprites() {
        var atlas = ParticleAtlas.ProceduralSprites.createDefaultAtlas();
        assertEquals(128, atlas.width());
        assertEquals(128, atlas.height());
        var seg = atlas.segment();
        // Corner pixel inside gutter is transparent.
        assertEquals(0, seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, 3) & 0xFF);
        // Center of glow slot (32, 32) is strongly opaque.
        int glowCenter = ((32 * 128) + 32) * 4 + 3;
        assertTrue((seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, glowCenter) & 0xFF) > 200);
        // Center of ring slot (96, 96) is hollow (transparent), rim at radius ~22px is opaque.
        int ringCenter = ((96 * 128) + 96) * 4 + 3;
        int ringRim = ((96 * 128) + (96 + 22)) * 4 + 3;
        assertEquals(0, seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, ringCenter) & 0xFF);
        assertTrue((seg.get(java.lang.foreign.ValueLayout.JAVA_BYTE, ringRim) & 0xFF) > 200);
    }
}
