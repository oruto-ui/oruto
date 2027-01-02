package org.glavo.oruto.scene3d.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Texture3D;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.glavo.oruto.scene3d.animation.AnimationAction3D;
import org.glavo.oruto.scene3d.animation.AnimationChannel3D;
import org.glavo.oruto.scene3d.animation.AnimationClip3D;
import org.glavo.oruto.scene3d.animation.AnimationInterpolation;
import org.glavo.oruto.scene3d.animation.AnimationLoopMode;
import org.glavo.oruto.scene3d.animation.AnimationMixer3D;
import org.glavo.oruto.scene3d.animation.AnimationProperty;
import org.glavo.oruto.scene3d.animation.Skeleton3D;
import org.glavo.oruto.scene3d.animation.SkinnedMesh3D;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Unit tests covering glTF-ready {@link Texture3D}/{@link Material3D} metadata, keyframe interpolation,
/// {@link AnimationMixer3D} playback/blending, linear-blend vertex skinning, and zero-idle-cost viewport ticking.
@NotNullByDefault
final class AnimationMixer3DTest {
    private static final float EPS = 1e-4f;

    @Test
    void textureAndMaterialMetadataDefaultsAndRoundTrip() {
        byte[] rgba = new byte[] {(byte) 255, 0, 0, (byte) 255};
        Texture3D defaultTex = Texture3D.ofRGBA8(1, 1, rgba, GPUFilterMode.LINEAR);
        assertTrue(defaultTex.srgb());
        assertEquals(GPUSamplerDescriptor.LINEAR_CLAMP, defaultTex.samplerDescriptor());

        Texture3D linearNearest = Texture3D.ofRGBA8(1, 1, rgba, GPUFilterMode.NEAREST, false);
        assertFalse(linearNearest.srgb());
        assertEquals(GPUSamplerDescriptor.NEAREST_CLAMP, linearNearest.samplerDescriptor());

        Texture3D repeatTex = Texture3D.ofRGBA8(1, 1, rgba, GPUSamplerDescriptor.LINEAR_REPEAT, false);
        assertFalse(repeatTex.srgb());
        assertEquals(GPUFilterMode.LINEAR, repeatTex.filterMode());
        assertEquals(GPUSamplerDescriptor.LINEAR_REPEAT, repeatTex.samplerDescriptor());

        Material3D def = Material3D.DEFAULT_LIT;
        assertEquals(0.0f, def.metallic(), EPS);
        assertEquals(0.5f, def.roughness(), EPS);
        assertEquals(Color.TRANSPARENT, def.emissiveColor());
        assertEquals(1.0f, def.emissiveIntensity(), EPS);
        assertEquals(1.0f, def.normalScale(), EPS);
        assertEquals(1.0f, def.occlusionStrength(), EPS);
        assertEquals(1.5f, def.ior(), EPS);
        assertEquals(Material3D.AlphaMode.OPAQUE, def.alphaMode());
        assertFalse(def.doubleSided());
        assertEquals(1.0f, def.uvScaleX(), EPS);
        assertEquals(1.0f, def.uvScaleY(), EPS);

        Material3D masked = Material3D.builder()
                .alphaMode(Material3D.AlphaMode.MASK)
                .doubleSided(true)
                .metallic(2.0f)
                .roughness(0.0f)
                .emissiveColor(Color.srgb(1f, 0.5f, 0.25f))
                .emissiveIntensity(3.0f)
                .normalScale(0.75f)
                .occlusionStrength(0.6f)
                .ior(1.7f)
                .metallicRoughnessTexture(repeatTex)
                .normalTexture(linearNearest)
                .occlusionTexture(linearNearest)
                .emissiveTexture(defaultTex)
                .uvOffset(0.25f, -0.5f)
                .uvScale(2.0f, 3.0f)
                .uvRotation(0.5f)
                .build();

        assertEquals(Material3D.AlphaMode.MASK, masked.alphaMode());
        assertFalse(masked.transparent());
        assertEquals(0.5f, masked.alphaCutoff(), EPS);
        assertEquals(GPUCullMode.NONE, masked.cullMode());
        assertTrue(masked.doubleSided());
        assertEquals(1.0f, masked.metallic(), EPS);
        assertEquals(0.04f, masked.roughness(), EPS);

        Material3D copy = masked.toBuilder().build();
        assertEquals(masked.alphaMode(), copy.alphaMode());
        assertEquals(masked.alphaCutoff(), copy.alphaCutoff(), EPS);
        assertEquals(masked.metallic(), copy.metallic(), EPS);
        assertEquals(masked.roughness(), copy.roughness(), EPS);
        assertEquals(masked.emissiveColor(), copy.emissiveColor());
        assertEquals(masked.emissiveIntensity(), copy.emissiveIntensity(), EPS);
        assertEquals(masked.normalScale(), copy.normalScale(), EPS);
        assertEquals(masked.occlusionStrength(), copy.occlusionStrength(), EPS);
        assertEquals(masked.ior(), copy.ior(), EPS);
        assertSame(repeatTex, copy.metallicRoughnessTexture());
        assertSame(linearNearest, copy.normalTexture());
        assertSame(linearNearest, copy.occlusionTexture());
        assertSame(defaultTex, copy.emissiveTexture());
        assertEquals(0.25f, copy.uvOffsetX(), EPS);
        assertEquals(-0.5f, copy.uvOffsetY(), EPS);
        assertEquals(2.0f, copy.uvScaleX(), EPS);
        assertEquals(3.0f, copy.uvScaleY(), EPS);
        assertEquals(0.5f, copy.uvRotation(), EPS);

        Material3D blended = Material3D.builder().alphaMode(Material3D.AlphaMode.BLEND).build();
        assertEquals(Material3D.AlphaMode.BLEND, blended.alphaMode());
        assertTrue(blended.transparent());
    }

    @Test
    void stepLinearAndCubicSplineInterpolationIncludingShortestPathSlerp() {
        AnimationChannel3D step = new AnimationChannel3D(
                "node", AnimationProperty.TRANSLATION, AnimationInterpolation.STEP,
                new float[] {0f, 1f, 2f},
                new float[] {
                        0f, 0f, 0f,
                        5f, 0f, 0f,
                        10f, 0f, 0f
                });
        assertVec3Equals(new Vec3(0f, 0f, 0f), step.sampleVec3(-1f));
        assertVec3Equals(new Vec3(0f, 0f, 0f), step.sampleVec3(0.99f));
        assertVec3Equals(new Vec3(5f, 0f, 0f), step.sampleVec3(1.0f));
        assertVec3Equals(new Vec3(5f, 0f, 0f), step.sampleVec3(1.9f));
        assertVec3Equals(new Vec3(10f, 0f, 0f), step.sampleVec3(3f));

        // Second quaternion is negated (-q1) to verify shortest-path slerp avoids the long 270+ degree arc.
        Quat q0 = Quat.IDENTITY;
        Quat q1 = Quat.fromAxisAngle(Vec3.UNIT_Y, (float) Math.toRadians(90.0));
        Quat q1Neg = new Quat(-q1.x(), -q1.y(), -q1.z(), -q1.w());
        AnimationChannel3D linearRot = new AnimationChannel3D(
                "node", AnimationProperty.ROTATION, AnimationInterpolation.LINEAR,
                new float[] {0f, 1f},
                new float[] {
                        q0.x(), q0.y(), q0.z(), q0.w(),
                        q1Neg.x(), q1Neg.y(), q1Neg.z(), q1Neg.w()
                });
        Quat mid = linearRot.sampleQuat(0.5f);
        Quat expectedMid = Quat.fromAxisAngle(Vec3.UNIT_Y, (float) Math.toRadians(45.0));
        float dot = Math.abs(mid.x() * expectedMid.x() + mid.y() * expectedMid.y()
                + mid.z() * expectedMid.z() + mid.w() * expectedMid.w());
        assertEquals(1f, dot, 1e-4f, "Expected shortest-path slerp midpoint at 45 degrees");

        // Exact glTF 2.0 cubic Hermite spline with dt = 2.0, s = 0.5:
        // p(0.5) = 0.5*v0 + 0.5*v1 + dt*(0.125*out0 - 0.125*in1)
        AnimationChannel3D cubic = new AnimationChannel3D(
                "node", AnimationProperty.TRANSLATION, AnimationInterpolation.CUBICSPLINE,
                new float[] {0f, 2f},
                new float[] {
                        // k = 0: inTangent, value, outTangent
                        0f, 0f, 0f,
                        0f, 0f, 0f,
                        4f, 0f, 0f,
                        // k = 1: inTangent, value, outTangent
                        -4f, 0f, 0f,
                        2f, 0f, 0f,
                        0f, 0f, 0f
                });
        // Expected x at t=1 (s=0.5, dt=2): 0.5*0 + 0.5*2 + 2*(0.125*4 - 0.125*(-4)) = 1 + 2*(0.5 + 0.5) = 3.0
        assertVec3Equals(new Vec3(3f, 0f, 0f), cubic.sampleVec3(1f));

        AnimationChannel3D cubicRot = new AnimationChannel3D(
                "node", AnimationProperty.ROTATION, AnimationInterpolation.CUBICSPLINE,
                new float[] {0f, 1f},
                new float[] {
                        0f, 0f, 0f, 0f,  0f, 0f, 0f, 1f,  0f, 1f, 0f, 0f,
                        0f, -1f, 0f, 0f, q1.x(), q1.y(), q1.z(), q1.w(), 0f, 0f, 0f, 0f
                });
        Quat cr = cubicRot.sampleQuat(0.5f);
        float len = (float) Math.sqrt(cr.x() * cr.x() + cr.y() * cr.y() + cr.z() * cr.z() + cr.w() * cr.w());
        assertEquals(1f, len, 1e-4f, "CUBICSPLINE rotation sample must be normalized");
    }

    @Test
    void loopModesOnceClampRepeatAndPingPong() {
        AnimationClip3D clip = AnimationClip3D.of("move", List.of(
                new AnimationChannel3D("box", AnimationProperty.TRANSLATION, AnimationInterpolation.LINEAR,
                        new float[] {0f, 2f},
                        new float[] {0f, 0f, 0f, 10f, 0f, 0f})));

        AnimationMixer3D onceMixer = new AnimationMixer3D();
        AnimationAction3D once = onceMixer.play(clip).loopMode(AnimationLoopMode.ONCE_CLAMP);
        assertTrue(onceMixer.hasActiveAnimations());
        assertTrue(onceMixer.update(1.0f));
        assertEquals(1.0f, once.timeSeconds(), EPS);
        assertFalse(once.finished());
        assertTrue(onceMixer.update(2.0f));
        assertEquals(2.0f, once.timeSeconds(), EPS);
        assertTrue(once.finished());
        assertFalse(onceMixer.hasActiveAnimations());
        assertFalse(onceMixer.update(0.5f));

        AnimationMixer3D repeatMixer = new AnimationMixer3D();
        AnimationAction3D repeat = repeatMixer.play(clip).loopMode(AnimationLoopMode.REPEAT);
        repeatMixer.update(2.5f);
        assertEquals(0.5f, repeat.timeSeconds(), EPS);
        assertTrue(repeatMixer.hasActiveAnimations());

        AnimationMixer3D pingPongMixer = new AnimationMixer3D();
        AnimationAction3D pp = pingPongMixer.play(clip).loopMode(AnimationLoopMode.PING_PONG);
        pingPongMixer.update(1.5f);
        assertEquals(1.5f, pp.timeSeconds(), EPS);
        pingPongMixer.update(1.0f); // 1.5 -> 2.0 -> 1.5
        assertEquals(1.5f, pp.timeSeconds(), EPS);
        pingPongMixer.update(2.0f); // 1.5 -> 0.0 -> 0.5
        assertEquals(0.5f, pp.timeSeconds(), EPS);
    }

    @Test
    void crossFadeBlendsSmoothlyAndStopsOutgoingClip() {
        AnimationClip3D clipA = AnimationClip3D.of("A", List.of(
                new AnimationChannel3D("arm", AnimationProperty.TRANSLATION, AnimationInterpolation.LINEAR,
                        new float[] {0f, 2f},
                        new float[] {0f, 0f, 0f, 0f, 0f, 0f})));
        AnimationClip3D clipB = AnimationClip3D.of("B", List.of(
                new AnimationChannel3D("arm", AnimationProperty.TRANSLATION, AnimationInterpolation.LINEAR,
                        new float[] {0f, 2f},
                        new float[] {10f, 0f, 0f, 10f, 0f, 0f})));

        Group3D baseScene = Group3D.of("root", List.of(
                Group3D.empty("arm")));

        AnimationMixer3D mixer = new AnimationMixer3D();
        AnimationAction3D a = mixer.play(clipA);
        AnimationAction3D b = mixer.clipAction(clipB);
        a.crossFadeTo(b, 1.0f);

        assertTrue(mixer.update(0.5f));
        assertEquals(0.5f, a.weight(), EPS);
        assertEquals(0.5f, b.weight(), EPS);
        Group3D midPose = mixer.evaluate(baseScene);
        assertVec3Equals(new Vec3(5f, 0f, 0f), midPose.children().getFirst().localTransform().position());
        // Base scene must remain immutable.
        assertVec3Equals(Vec3.ZERO, baseScene.children().getFirst().localTransform().position());

        assertTrue(mixer.update(0.5f));
        assertEquals(0.0f, a.weight(), EPS);
        assertFalse(a.playing());
        assertEquals(1.0f, b.weight(), EPS);
        assertTrue(b.playing());
        Group3D finalPose = mixer.evaluate(baseScene);
        assertVec3Equals(new Vec3(10f, 0f, 0f), finalPose.children().getFirst().localTransform().position());
    }

    @Test
    void skinnedMeshTwoJointArmDeformsPositionsAndNormals() {
        Mesh3D.Builder mb = Mesh3D.builder(GPUTopology.TRIANGLES);
        // Vertex 0: anchored at joint 0 (base), normal +Y.
        mb.vertex(new Vec3(0f, 0f, 0f), Vec3.UNIT_Y, 0.1f, 0.2f, Color.WHITE);
        // Vertex 1: anchored at joint 1 (tip at x=2), normal +Y.
        mb.vertex(new Vec3(2f, 0f, 0f), Vec3.UNIT_Y, 0.5f, 0.6f, Color.srgb(1f, 0f, 0f));
        // Vertex 2: blended 50/50 between joint 0 and joint 1.
        mb.vertex(new Vec3(2f, 0f, 0f), Vec3.UNIT_Y, 0.9f, 0.8f, Color.WHITE);
        mb.triangle(0, 1, 2);
        Mesh3D restMesh = mb.build();

        // Joint 0 at origin; Joint 1 at (1, 0, 0) in bind pose -> IBM = translation(-1, 0, 0).
        Skeleton3D skeleton = new Skeleton3D(
                "armSkeleton",
                List.of("j0", "j1"),
                List.of(Mat4.IDENTITY, Mat4.translation(-1f, 0f, 0f)));

        SkinnedMesh3D skinned = new SkinnedMesh3D(
                restMesh,
                skeleton,
                new int[] {
                        0, 0, 0, 0,
                        1, 0, 0, 0,
                        0, 1, 0, 0
                },
                new float[] {
                        1f, 0f, 0f, 0f,
                        2f, 0f, 0f, 0f, // Intentionally unnormalized -> should normalize to 1.0
                        0.5f, 0.5f, 0f, 0f
                });

        // Rotate joint 1 by +90 degrees around +Z at (1, 0, 0).
        // Vertex 1 local to j1 is (1, 0, 0) -> rotated to (0, 1, 0) -> world (1, 1, 0).
        // Normal (0, 1, 0) -> rotated to (-1, 0, 0).
        MeshNode3D skinNode = MeshNode3D.builder("armMesh", restMesh, Material3D.DEFAULT_LIT)
                .skin(skinned)
                .build();
        Group3D baseScene = Group3D.of("root", List.of(
                skinNode,
                Group3D.builder("j0").child(
                        Group3D.builder("j1")
                                .transform(Transform3D.ofTranslation(new Vec3(1f, 0f, 0f)))
                                .build())
                        .build()));

        AnimationClip3D bend = AnimationClip3D.of("bend", List.of(
                new AnimationChannel3D("j1", AnimationProperty.ROTATION, AnimationInterpolation.STEP,
                        new float[] {0f},
                        new float[] {
                                Quat.fromAxisAngle(Vec3.UNIT_Z, (float) (Math.PI * 0.5)).x(),
                                Quat.fromAxisAngle(Vec3.UNIT_Z, (float) (Math.PI * 0.5)).y(),
                                Quat.fromAxisAngle(Vec3.UNIT_Z, (float) (Math.PI * 0.5)).z(),
                                Quat.fromAxisAngle(Vec3.UNIT_Z, (float) (Math.PI * 0.5)).w()
                        })));

        AnimationMixer3D mixer = new AnimationMixer3D();
        mixer.play(bend);
        Group3D evaluated = mixer.evaluate(baseScene);
        MeshNode3D deformedNode = (MeshNode3D) evaluated.children().getFirst();
        Mesh3D deformed = deformedNode.mesh();

        // Vertex 0 stays at origin with normal +Y and preserved UV.
        assertVec3Equals(Vec3.ZERO, vertexPos(deformed, 0));
        assertVec3Equals(Vec3.UNIT_Y, vertexNormal(deformed, 0));
        assertEquals(0.1f, deformed.vertexFloat(8), EPS);
        assertEquals(0.2f, deformed.vertexFloat(9), EPS);

        // Vertex 1 bends to (1, 1, 0) with normal (-1, 0, 0) and preserved UV.
        assertVec3Equals(new Vec3(1f, 1f, 0f), vertexPos(deformed, 1));
        assertVec3Equals(new Vec3(-1f, 0f, 0f), vertexNormal(deformed, 1));
        assertEquals(0.5f, deformed.vertexFloat(Mesh3D.FLOATS_PER_VERTEX + 8), EPS);
        assertEquals(0.6f, deformed.vertexFloat(Mesh3D.FLOATS_PER_VERTEX + 9), EPS);

        // Vertex 2 blends halfway between rest (2, 0, 0) and bent (1, 1, 0) -> (1.5, 0.5, 0).
        assertVec3Equals(new Vec3(1.5f, 0.5f, 0f), vertexPos(deformed, 2));
        assertEquals(deformed.indexCount(), restMesh.indexCount());
        assertEquals(deformed.topology(), restMesh.topology());

        // Rest mesh on baseScene was never mutated.
        assertVec3Equals(new Vec3(2f, 0f, 0f), vertexPos(baseScene.children().getFirst() instanceof MeshNode3D m ? m.mesh() : restMesh, 1));

        // Direct deform with invalid skeleton size check.
        assertThrows(IllegalArgumentException.class, () -> new Skeleton3D("empty", List.of(), List.of()));
        assertEquals(64, Skeleton3D.MAX_JOINTS);
    }

    @Test
    void viewportAnimationTickerDropsToZeroWhenFinishedPausedHiddenOrUnmounted() {
        Mesh3D cube = Primitives3D.box(1f, 1f, 1f, Color.WHITE);
        Group3D root = Group3D.of("root", List.of(
                MeshNode3D.of("cube", cube, Material3D.DEFAULT_LIT)));
        Scene3D scene = Scene3D.ofGraph(
                new PerspectiveCamera(new Vec3(0f, 1f, 5f), Vec3.ZERO, Vec3.UNIT_Y,
                        (float) Math.toRadians(45.0), 0.1f, 50f),
                LightRig3D.STUDIO_DEFAULT,
                Color.BLACK,
                root);

        AnimationClip3D clip = AnimationClip3D.of("slide", List.of(
                new AnimationChannel3D("cube", AnimationProperty.TRANSLATION, AnimationInterpolation.LINEAR,
                        new float[] {0f, 0.2f},
                        new float[] {0f, 0f, 0f, 4f, 0f, 0f})));

        AnimationMixer3D mixer = new AnimationMixer3D();
        AnimationAction3D action = mixer.play(clip).loopMode(AnimationLoopMode.ONCE_CLAMP);
        AtomicInteger frames = new AtomicInteger();

        var mode = Signal.of(ActivityMode.VISIBLE);
        var viewport = Viewport3DWidget.of(scene).animationMixer(mixer, frames::incrementAndGet);
        var activity = ActivityWidget.of(mode, viewport);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 240f), 1f, Color.BLACK);
            ui.mount(activity);
            ui.commitFrame(1_000_000L);

            assertEquals(1, ui.activeTickers(), "Playing ONCE_CLAMP clip must keep 1 active ticker");
            assertTrue(viewport.isAnimationTickerActive());

            // Advance in 50ms steps until clip finishes at 0.2s (first tick after mount seeds the clock with dt=0).
            ui.commitFrame(51_000_000L);
            ui.commitFrame(101_000_000L);
            ui.commitFrame(151_000_000L);
            ui.commitFrame(201_000_000L);
            ui.commitFrame(251_000_000L);
            ui.commitFrame(301_000_000L);

            assertTrue(action.finished());
            assertEquals(0, ui.activeTickers(), "Finished ONCE_CLAMP clip must drop active tickers to 0");
            assertFalse(viewport.isAnimationTickerActive());
            assertTrue(frames.get() > 0);
            Group3D finalRoot = viewport.currentScene().root();
            assertNotNull(finalRoot);
            assertVec3Equals(new Vec3(4f, 0f, 0f), finalRoot.children().getFirst().localTransform().position());

            // Restart looping clip -> 1 ticker; pause -> 0 tickers.
            action.loopMode(AnimationLoopMode.REPEAT).play();
            ui.commitFrame(350_000_000L);
            assertEquals(1, ui.activeTickers());
            action.pause();
            assertEquals(0, ui.activeTickers(), "Paused clip must drop active tickers to 0 immediately");
            assertFalse(viewport.isAnimationTickerActive());

            // Resume -> 1 ticker; hide Activity -> 0 tickers; show -> 1 ticker.
            action.play();
            ui.commitFrame(400_000_000L);
            assertEquals(1, ui.activeTickers());
            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(450_000_000L);
            assertEquals(0, ui.activeTickers(), "Hidden Activity must drop active tickers to 0");
            assertFalse(viewport.isAnimationTickerActive());
            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(500_000_000L);
            assertEquals(1, ui.activeTickers(), "Visible Activity must resume active ticker");

            // Disable animations via widget override -> 0 tickers, then clear back to inherit (null).
            viewport.animationsEnabled(false);
            ui.commitFrame(550_000_000L);
            assertEquals(0, ui.activeTickers(), "Disabled animations must drop active tickers to 0");
            viewport.animationsEnabled(null);
            ui.commitFrame(600_000_000L);
            assertEquals(1, ui.activeTickers());

            // Also verify Environment.ANIMATIONS_ENABLED == false suppresses ticking.
            ui.updateEnvironment(Environment.empty().with(Environment.ANIMATIONS_ENABLED, false));
            ui.commitFrame(650_000_000L);
            assertEquals(0, ui.activeTickers(), "Environment.ANIMATIONS_ENABLED=false must drop active tickers to 0");
            ui.updateEnvironment(Environment.empty().with(Environment.ANIMATIONS_ENABLED, true));
            ui.commitFrame(700_000_000L);
            assertEquals(1, ui.activeTickers());

            // Unmount -> 0 tickers.
            ui.unmount();
            ui.commitFrame(750_000_000L);
            assertEquals(0, ui.activeTickers(), "Unmounted viewport must have 0 active tickers");
        }
    }

    private static Vec3 vertexPos(Mesh3D mesh, int vertexIndex) {
        int o = vertexIndex * Mesh3D.FLOATS_PER_VERTEX;
        return new Vec3(mesh.vertexFloat(o), mesh.vertexFloat(o + 1), mesh.vertexFloat(o + 2));
    }

    private static Vec3 vertexNormal(Mesh3D mesh, int vertexIndex) {
        int o = vertexIndex * Mesh3D.FLOATS_PER_VERTEX + 4;
        return new Vec3(mesh.vertexFloat(o), mesh.vertexFloat(o + 1), mesh.vertexFloat(o + 2));
    }

    private static void assertVec3Equals(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x(), actual.x(), EPS, "x mismatch: expected " + expected + ", got " + actual);
        assertEquals(expected.y(), actual.y(), EPS, "y mismatch: expected " + expected + ", got " + actual);
        assertEquals(expected.z(), actual.z(), EPS, "z mismatch: expected " + expected + ", got " + actual);
    }
}
