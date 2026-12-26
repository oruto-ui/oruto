package org.glavo.oruto.scene3d.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.scene3d.Camera3d;
import org.glavo.oruto.scene3d.Gpu3dSceneRenderer;
import org.glavo.oruto.scene3d.LightRig3d;
import org.glavo.oruto.scene3d.Material3d;
import org.glavo.oruto.scene3d.Node3d;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.OrthographicCamera;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.PickHit3d;
import org.glavo.oruto.scene3d.Scene3d;
import org.glavo.oruto.scene3d.Software3dRasterizer;
import org.glavo.oruto.scene3d.Viewport3D;
import org.glavo.oruto.scene3d.math.Aabb;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.scene3d.mesh.Mesh3d;
import org.glavo.oruto.scene3d.mesh.ObjLoader;
import org.glavo.oruto.scene3d.mesh.Primitives3d;
import org.glavo.oruto.spi.gpu.Gpu3dCapability;
import org.glavo.oruto.spi.gpu.Gpu3dPipelineKind;
import org.glavo.oruto.spi.gpu.GpuBackendKind;
import org.glavo.oruto.spi.gpu.GpuBlendState;
import org.glavo.oruto.spi.gpu.GpuBuffer;
import org.glavo.oruto.spi.gpu.GpuBufferDescriptor;
import org.glavo.oruto.spi.gpu.GpuBufferUsage;
import org.glavo.oruto.spi.gpu.GpuCapabilities;
import org.glavo.oruto.spi.gpu.GpuCommandEncoder;
import org.glavo.oruto.spi.gpu.GpuCullMode;
import org.glavo.oruto.spi.gpu.GpuDepthState;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuFilterMode;
import org.glavo.oruto.spi.gpu.GpuLoadOp;
import org.glavo.oruto.spi.gpu.GpuSwapchain;
import org.glavo.oruto.spi.gpu.GpuTexture;
import org.glavo.oruto.spi.gpu.GpuTextureDescriptor;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.gpu.GpuTextureUsage;
import org.glavo.oruto.spi.gpu.GpuTopology;
import org.glavo.oruto.spi.gpu.GpuViewport;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Comprehensive tests for Slice 37B: 3D math, primitives, OBJ parser, ray picking,
/// software Z-buffer intersecting triangles, interactive Viewport3D, and Gpu3dSceneRenderer.
@NotNullByDefault
class Scene3d37BTest {
    /// Verifies canonical [0, 1] depth projection, matrix inversion, quaternion slerp, and center ray unprojection.
    @Test
    void mathAndProjectionContract() {
        float near = 0.5f;
        float far = 50f;
        Mat4 proj = Mat4.perspective((float) Math.toRadians(60.0), 16f / 9f, near, far);
        Vec3 pNear = proj.transformPoint(new Vec3(0f, 0f, -near));
        Vec3 pFar = proj.transformPoint(new Vec3(0f, 0f, -far));
        assertEquals(0.0f, pNear.z(), 1e-4f, "Expected -near to map to NDC z = 0.0");
        assertEquals(1.0f, pFar.z(), 1e-4f, "Expected -far to map to NDC z = 1.0");

        Mat4 m = Mat4.trs(new Vec3(3f, -2f, 5f), Quat.fromEulerYXZ(0.7f, -0.3f, 0.2f), new Vec3(2f, 0.5f, 3f));
        Mat4 inv = Objects.requireNonNull(m.invert());
        Mat4 id = m.multiply(inv);
        assertEquals(1f, id.m00, 1e-4f);
        assertEquals(1f, id.m11, 1e-4f);
        assertEquals(1f, id.m22, 1e-4f);
        assertEquals(1f, id.m33, 1e-4f);
        assertEquals(0f, id.m03, 1e-4f);
        assertEquals(0f, id.m12, 1e-4f);

        Quat q0 = Quat.fromAxisAngle(Vec3.UNIT_Y, 0f);
        Quat q1 = Quat.fromAxisAngle(Vec3.UNIT_Y, 2.0f);
        Quat mid = q0.slerp(q1, 0.5f);
        assertEquals(1f, (float) Math.sqrt(mid.x() * mid.x() + mid.y() * mid.y() + mid.z() * mid.z() + mid.w() * mid.w()), 1e-5f);

        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(2f, 3f, 8f), new Vec3(-1f, 0.5f, -2f), Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 100f);
        Ray centerRay = cam.screenToRay(0.5f, 0.5f, 1.5f);
        Vec3 expectedDir = cam.target().sub(cam.position()).normalized();
        assertEquals(expectedDir.x(), centerRay.direction().x(), 1e-5f);
        assertEquals(expectedDir.y(), centerRay.direction().y(), 1e-5f);
        assertEquals(expectedDir.z(), centerRay.direction().z(), 1e-5f);
        assertEquals(cam.position(), centerRay.origin());
    }

    /// Validates all procedural primitives and Wavefront .obj quad + negative-index parsing without vn.
    @Test
    void primitivesAndObjLoader() {
        List<Mesh3d> meshes = List.of(
                Primitives3d.cube(1.2f),
                Primitives3d.uvSphere(1f, 16, 10),
                Primitives3d.torus(1.2f, 0.3f, 24, 12),
                Primitives3d.cylinder(0.5f, 0.8f, 2f, 16, true),
                Primitives3d.gridLines(4f, 8, Color.WHITE, Color.BLACK),
                Primitives3d.axesLines(2f));

        for (Mesh3d mesh : meshes) {
            assertTrue(mesh.vertexCount() > 0);
            assertTrue(mesh.indexCount() > 0);
            for (int i = 0; i < mesh.vertexCount(); i++) {
                int o = i * Mesh3d.FLOATS_PER_VERTEX;
                for (int k = 0; k < 16; k++) {
                    assertTrue(Float.isFinite(mesh.vertexFloat(o + k)), "Non-finite vertex float");
                }
                if (mesh.topology() == GpuTopology.TRIANGLES) {
                    Vec3 n = new Vec3(mesh.vertexFloat(o + 4), mesh.vertexFloat(o + 5), mesh.vertexFloat(o + 6));
                    assertEquals(1f, n.length(), 1e-3f, "Expected unit normal on triangle mesh");
                }
            }
            for (int i = 0; i < mesh.indexCount(); i++) {
                int idx = mesh.indexAt(i);
                assertTrue(idx >= 0 && idx < mesh.vertexCount());
            }
        }

        String obj = """
                # Quad and negative relative triangle without vn
                v -1 -1 0
                v  1 -1 0
                v  1  1 0
                v -1  1 0
                f 1 2 3 4
                f -4 -3 -2
                """;
        Mesh3d parsed = ObjLoader.parse(obj);
        assertEquals(GpuTopology.TRIANGLES, parsed.topology());
        assertEquals(9, parsed.indexCount(), "Quad (2 tris) + negative-index tri (1 tri) = 9 indices");
        for (int i = 0; i < parsed.vertexCount(); i++) {
            int o = i * Mesh3d.FLOATS_PER_VERTEX;
            Vec3 n = new Vec3(parsed.vertexFloat(o + 4), parsed.vertexFloat(o + 5), parsed.vertexFloat(o + 6));
            assertEquals(1f, n.length(), 1e-4f, "Generated OBJ normal must be unit length");
        }
    }

    /// Verifies closest hit picking and skipping non-pickable occluders.
    @Test
    void rayPickingRespectsDistanceAndPickableFlag() {
        Mesh3d box = Primitives3d.cube(1.0f);
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0f, 2f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 50f);

        Node3d front = Node3d.of("front", box, Material3d.DEFAULT_LIT, Mat4.translation(0f, 0f, -2f));
        Node3d back = Node3d.of("back", box, Material3d.DEFAULT_LIT, Mat4.translation(0f, 0f, -5f));
        Scene3d scene = new Scene3d(cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(back, front));

        Ray ray = cam.screenToRay(0.5f, 0.5f, 1.0f);
        PickHit3d hit = Objects.requireNonNull(scene.pick(ray));
        assertEquals("front", hit.node().id());
        assertEquals(3.5f, hit.distance(), 1e-3f);
        assertEquals(1f, hit.worldNormal().z(), 1e-3f);

        Scene3d skipped = new Scene3d(cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK,
                List.of(back, front.withPickable(false)));
        PickHit3d hitBack = Objects.requireNonNull(skipped.pick(ray));
        assertEquals("back", hitBack.node().id());
        assertEquals(6.5f, hitBack.distance(), 1e-3f);
    }

    /// Proves true per-pixel Z-buffering using two intersecting tilted triangles in both draw orders,
    /// plus near-plane clipping and back-face culling.
    @Test
    void softwareZBufferIntersectingTrianglesClipAndCull() {
        int w = 64, h = 64;
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0f, 3f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(60.0), 0.1f, 50f);

        // Red tilted triangle: closer on left (z = +0.6), farther on right (z = -0.6).
        var rb = Mesh3d.builder(GpuTopology.TRIANGLES);
        rb.vertex(new Vec3(-1.2f, -1.0f, 0.6f), Vec3.UNIT_Z, 0f, 0f, Color.srgb(1f, 0f, 0f));
        rb.vertex(new Vec3(1.2f, -1.0f, -0.6f), Vec3.UNIT_Z, 1f, 0f, Color.srgb(1f, 0f, 0f));
        rb.vertex(new Vec3(0.0f, 1.2f, 0.0f), Vec3.UNIT_Z, 0.5f, 1f, Color.srgb(1f, 0f, 0f));
        rb.triangle(0, 1, 2);
        Mesh3d redMesh = rb.build();

        // Blue tilted triangle: farther on left (z = -0.6), closer on right (z = +0.6).
        var bb = Mesh3d.builder(GpuTopology.TRIANGLES);
        bb.vertex(new Vec3(-1.2f, -1.0f, -0.6f), Vec3.UNIT_Z, 0f, 0f, Color.srgb(0f, 0f, 1f));
        bb.vertex(new Vec3(1.2f, -1.0f, 0.6f), Vec3.UNIT_Z, 1f, 0f, Color.srgb(0f, 0f, 1f));
        bb.vertex(new Vec3(0.0f, 1.2f, 0.0f), Vec3.UNIT_Z, 0.5f, 1f, Color.srgb(0f, 0f, 1f));
        bb.triangle(0, 1, 2);
        Mesh3d blueMesh = bb.build();

        Material3d unlit = Material3d.builder().lit(false).cullMode(GpuCullMode.NONE).build();
        Node3d redNode = Node3d.of("red", redMesh, unlit, Mat4.IDENTITY);
        Node3d blueNode = Node3d.of("blue", blueMesh, unlit, Mat4.IDENTITY);

        Software3dRasterizer rast = new Software3dRasterizer();
        int[] orderA = rast.render(new Scene3d(cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(redNode, blueNode)), w, h);
        int[] orderB = rast.render(new Scene3d(cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(blueNode, redNode)), w, h);

        int leftIdx = (h / 2 + 12) * w + (w / 2 - 10);
        int rightIdx = (h / 2 + 12) * w + (w / 2 + 10);
        assertEquals(orderA[leftIdx], orderB[leftIdx], "Z-buffer must produce identical left pixel in both orders");
        assertEquals(orderA[rightIdx], orderB[rightIdx], "Z-buffer must produce identical right pixel in both orders");
        assertTrue(((orderA[leftIdx] >>> 24) & 0xff) > 200, "Left pixel must be red");
        assertTrue(((orderA[leftIdx] >>> 8) & 0xff) < 30, "Left pixel must not be blue");
        assertTrue(((orderA[rightIdx] >>> 8) & 0xff) > 200, "Right pixel must be blue");
        assertTrue(((orderA[rightIdx] >>> 24) & 0xff) < 30, "Right pixel must not be red");

        // Near-plane clipping: triangle spanning from z = +4.0 (behind camera at +3) to z = -2.0 (in front).
        var clipB = Mesh3d.builder(GpuTopology.TRIANGLES);
        clipB.vertex(new Vec3(-1.5f, -1.0f, 4.0f), Vec3.UNIT_Z, 0f, 0f, Color.srgb(0f, 1f, 0f));
        clipB.vertex(new Vec3(1.5f, -1.0f, 4.0f), Vec3.UNIT_Z, 1f, 0f, Color.srgb(0f, 1f, 0f));
        clipB.vertex(new Vec3(0.0f, 1.5f, -2.0f), Vec3.UNIT_Z, 0.5f, 1f, Color.srgb(0f, 1f, 0f));
        clipB.triangle(0, 1, 2);
        int[] clipped = rast.render(new Scene3d(cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK,
                List.of(Node3d.of("clip", clipB.build(), unlit, Mat4.IDENTITY))), w, h);
        boolean sawGreen = false;
        for (int px : clipped) {
            if (((px >>> 16) & 0xff) > 200) { sawGreen = true; break; }
        }
        assertTrue(sawGreen, "Near-clipped triangle should still draw visible front portion");

        // Back-face culling: clockwise triangle must be completely culled under GpuCullMode.BACK.
        var cwB = Mesh3d.builder(GpuTopology.TRIANGLES);
        cwB.vertex(new Vec3(-1f, -1f, 0f), Vec3.UNIT_Z, 0f, 0f, Color.WHITE);
        cwB.vertex(new Vec3(0f, 1f, 0f), Vec3.UNIT_Z, 0.5f, 1f, Color.WHITE);
        cwB.vertex(new Vec3(1f, -1f, 0f), Vec3.UNIT_Z, 1f, 0f, Color.WHITE);
        cwB.triangle(0, 1, 2);
        int[] culled = rast.render(new Scene3d(cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK,
                List.of(Node3d.of("cw", cwB.build(), Material3d.builder().lit(false).cullMode(GpuCullMode.BACK).build(), Mat4.IDENTITY))),
                w, h);
        for (int px : culled) {
            assertEquals(0x0000_00ff, px, "Clockwise triangle should be culled under BACK mode");
        }
    }

    /// Selecting software explicitly must produce the same RGBA bytes as the lazy fallback.
    @Test void softwareViewportMatchesFallback() {
        var controller = new OrbitCameraController(Vec3.ZERO, 6.0f, 0f, 0f, 45f);
        var viewport = Viewport3D.orbit(controller, camera ->
                new Scene3d(camera, LightRig3d.STUDIO_DEFAULT, Color.argb8(0xff3274a8), List.of()));
        try (var runtime = new UiRuntime()) {
            runtime.configureViewport(new Size(65, 40), 1f, Color.WHITE);
            runtime.mount(viewport, Environment.empty());
            runtime.commitFrame(1_000_000L);
            var channel = viewport.surfaceChannel();
            assertNotNull(channel.frame3d());
            var fallback = Objects.requireNonNull(channel.pixelFrame());
            viewport.preferHardwareGpu(false);
            runtime.commitFrame(2_000_000L);
            assertNull(channel.frame3d());
            var pixels = Objects.requireNonNull(channel.pixelFrame());
            assertFalse(pixels.pixels().isNative());
            assertEquals(-1L, fallback.pixels().mismatch(pixels.pixels()));
            viewport.preferHardwareGpu(true);
            runtime.commitFrame(3_000_000L);
            assertNotNull(channel.frame3d());
        }
    }

    /// Tests Viewport3D orbit drag, scroll zoom, double-click reset, ray pick callback, and zero idle wakeups.
    @Test
    void viewport3dInteractionAndIdleBudget() {
        var controller = new OrbitCameraController(Vec3.ZERO, 6.0f, 0.0f, 0.0f, 45f);
        Mesh3d cube = Primitives3d.cube(2.0f);
        var picked = new AtomicReference<@Nullable PickHit3d>();
        var viewport = Viewport3D.orbit(controller, cam -> new Scene3d(
                cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK,
                List.of(Node3d.of("heroCube", cube, Material3d.DEFAULT_LIT, Mat4.IDENTITY))));
        viewport.onPick(picked::set);

        try (var runtime = new UiRuntime()) {
            runtime.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            runtime.mount(viewport, Environment.empty());
            runtime.commitFrame(1_000_000L);
            assertEquals(0, runtime.activeTickers(), "Stationary Viewport3D must have 0 active tickers");
            long initialRev = viewport.surfaceChannel().viewRevision();
            assertTrue(initialRev > 0L);

            // Committing again without changes must not resubmit.
            runtime.commitFrame(2_000_000L);
            assertEquals(initialRev, viewport.surfaceChannel().viewRevision());

            long gen = runtime.surfaceGeneration();
            long ver = runtime.commitVersion();
            // Single click hits center cube.
            runtime.inputDispatcher().dispatch(pointer(PointerAction.DOWN, 200f, 150f, 1, 1, 0f, 10_000_000L, gen, ver));
            runtime.inputDispatcher().dispatch(pointer(PointerAction.UP, 200f, 150f, 1, 0, 0f, 20_000_000L, gen, ver));
            assertNotNull(picked.get());
            assertEquals("heroCube", Objects.requireNonNull(picked.get()).node().id());

            // Left drag orbits camera azimuth/elevation.
            runtime.inputDispatcher().dispatch(pointer(PointerAction.DOWN, 200f, 150f, 1, 1, 0f, 500_000_000L, gen, ver));
            runtime.inputDispatcher().dispatch(pointer(PointerAction.MOVE, 240f, 130f, 0, 1, 0f, 510_000_000L, gen, ver));
            runtime.inputDispatcher().dispatch(pointer(PointerAction.UP, 240f, 130f, 1, 0, 0f, 520_000_000L, gen, ver));
            assertNotEquals(0f, controller.azimuthRad());
            assertNotEquals(0f, controller.elevationRad());

            // Scroll zooms camera distance.
            float beforeZoom = controller.distance();
            runtime.inputDispatcher().dispatch(pointer(PointerAction.SCROLL, 200f, 150f, 0, 0, 1f, 530_000_000L, gen, ver));
            assertTrue(controller.distance() > beforeZoom);

            // Double-click resets orbit camera.
            runtime.inputDispatcher().dispatch(pointer(PointerAction.DOWN, 200f, 150f, 1, 1, 0f, 600_000_000L, gen, ver));
            runtime.inputDispatcher().dispatch(pointer(PointerAction.UP, 200f, 150f, 1, 0, 0f, 610_000_000L, gen, ver));
            runtime.inputDispatcher().dispatch(pointer(PointerAction.DOWN, 200f, 150f, 1, 1, 0f, 700_000_000L, gen, ver));
            runtime.inputDispatcher().dispatch(pointer(PointerAction.UP, 200f, 150f, 1, 0, 0f, 710_000_000L, gen, ver));
            assertEquals(0f, controller.azimuthRad(), 1e-5f);
            assertEquals(0f, controller.elevationRad(), 1e-5f);
            assertEquals(6.0f, controller.distance(), 1e-5f);

            runtime.commitFrame(720_000_000L);
            assertTrue(viewport.surfaceChannel().viewRevision() > initialRev);
        }
    }

    /// Verifies Gpu3dSceneRenderer records begin3dPass -> opaque -> sorted transparent -> end3dPass
    /// and closes all created buffers on close().
    @Test
    void gpu3dSceneRendererOrderingAndCleanup() {
        var events = new ArrayList<String>();
        var liveBuffers = new AtomicInteger();
        var device = new MockGpuDevice(events, liveBuffers);
        var color = new MockGpuTexture(128, 128, GpuTextureFormat.RGBA8_UNORM,
                GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.SAMPLED.mask());
        var depth = new MockGpuTexture(128, 128, GpuTextureFormat.DEPTH32_FLOAT,
                GpuTextureUsage.DEPTH_ATTACHMENT.mask());

        Mesh3d box = Primitives3d.cube(1f);
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0f, 6f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 100f);
        Node3d nearGlass = Node3d.of("nearGlass", box, Material3d.builder().transparent(true).build(), Mat4.translation(0f, 0f, 1f));
        Node3d farGlass = Node3d.of("farGlass", box, Material3d.builder().transparent(true).build(), Mat4.translation(0f, 0f, -2f));
        Node3d opaque = Node3d.of("opaque", box, Material3d.DEFAULT_LIT, Mat4.IDENTITY);

        try (var renderer = new Gpu3dSceneRenderer(device)) {
            GpuCommandEncoder encoder = device.beginFrame();
            renderer.render(new Scene3d(cam, LightRig3d.STUDIO_DEFAULT, Color.BLACK,
                    List.of(nearGlass, opaque, farGlass)), encoder, color, depth);
            device.submit(encoder);
        }

        assertEquals(List.of("begin3d", "draw:SRC", "draw:SRC_OVER_PREMULTIPLIED", "draw:SRC_OVER_PREMULTIPLIED", "end3d"),
                events);
        assertEquals(0, liveBuffers.get(), "All GPU buffers must be released on close()");
    }

    /// Heap uploads preserve the source mesh and apply the material tint only to the vertex colors.
    @Test
    void gpuMeshUploadsUseHeapStorage() {
        var device = new MockGpuDevice(new ArrayList<>(), new AtomicInteger());
        var color = new MockGpuTexture(32, 32, GpuTextureFormat.RGBA8_UNORM, GpuTextureUsage.RENDER_TARGET.mask());
        var depth = new MockGpuTexture(32, 32, GpuTextureFormat.DEPTH32_FLOAT, GpuTextureUsage.DEPTH_ATTACHMENT.mask());
        var camera = new PerspectiveCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y, 1, 0.1f, 10);
        var mesh = Primitives3d.box(1, 1, 1, Color.linearSrgb(0.5f, 0.25f, 1, 0.75f));
        var original = mesh.vertexData();
        var tint = Color.srgb(0.25f, 0.5f, 0.75f, 0.8f);
        var material = Material3d.builder().baseColor(tint).build();
        var node = Node3d.of("tinted", mesh, material, Mat4.IDENTITY);
        var scene = new Scene3d(camera, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(node));
        try (var renderer = new Gpu3dSceneRenderer(device); var encoder = device.beginFrame()) {
            renderer.render(scene, encoder, color, depth);
            device.submit(encoder);
        }
        assertArrayEquals(original, mesh.vertexData());
        var linear = tint.toLinearSrgb();
        var tinted = Color.linearSrgb(0.5f * linear.c0(), 0.25f * linear.c1(), linear.c2(), 0.75f * linear.alpha());
        var expected = Primitives3d.box(1, 1, 1, tinted);
        var vertices = device.buffers.get(GpuBufferUsage.VERTEX.mask());
        var indices = device.buffers.get(GpuBufferUsage.INDEX.mask());
        assertArrayEquals(expected.vertexData(), vertices.toArray(ValueLayout.JAVA_FLOAT_UNALIGNED));
        assertArrayEquals(expected.indices(), indices.toArray(ValueLayout.JAVA_INT_UNALIGNED));
    }

    /// Verifies OrthographicCamera viewDir lighting, polar camera basis parity, FRONT/reflected picking,
    /// Liang-Barsky line clipping, Aabb NaN immunity, partial OBJ normals, cone/grid primitives, and fence eviction.
    @Test
    void part6Regressions() {
        // 1. Aabb NaN immunity.
        Aabb box = Aabb.EMPTY.include(new Vec3(1f, 2f, 3f)).include(new Vec3(Float.NaN, 0f, 0f));
        assertFalse(box.isEmpty());
        assertEquals(new Vec3(1f, 2f, 3f), box.min());
        assertTrue(Aabb.ofPoint(new Vec3(Float.NaN, 0f, 0f)).isEmpty());

        // 2. Polar camera basis parity with Mat4.lookAt.
        PerspectiveCamera topDown = new PerspectiveCamera(
                new Vec3(0f, 10f, 0f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(60.0), 0.1f, 100f);
        Mat4.CameraBasis basis = Mat4.cameraBasis(topDown.position(), topDown.target(), topDown.up());
        assertEquals(Vec3.UNIT_Z.x(), basis.right().x(), 1e-4f);
        assertEquals(Vec3.UNIT_Z.z(), basis.right().z(), 1e-4f);
        Ray rightRay = topDown.screenToRay(0.9f, 0.5f, 1.0f);
        assertTrue(rightRay.direction().z() > 0.2f, "Top-down right ray must tilt toward +Z matching lookAt");

        // 3. OrthographicCamera viewDir lighting (quad facing +X viewed from +X vs -X produces non-degenerate shading).
        var quadB = Mesh3d.builder(GpuTopology.TRIANGLES);
        quadB.vertex(new Vec3(0f, -1f, -1f), Vec3.UNIT_X, 0f, 0f, Color.WHITE);
        quadB.vertex(new Vec3(0f, -1f, 1f), Vec3.UNIT_X, 1f, 0f, Color.WHITE);
        quadB.vertex(new Vec3(0f, 1f, 1f), Vec3.UNIT_X, 1f, 1f, Color.WHITE);
        quadB.vertex(new Vec3(0f, 1f, -1f), Vec3.UNIT_X, 0f, 1f, Color.WHITE);
        quadB.quad(0, 1, 2, 3);
        Mesh3d quad = quadB.build();
        var ortho = new OrthographicCamera(new Vec3(5f, 0f, 0f), Vec3.ZERO, Vec3.UNIT_Y, 2f, 0.1f, 20f);
        var light = new LightRig3d(new Vec3(1f, 0f, 0f), Color.WHITE, 1.0f, Color.BLACK, Color.BLACK, 0f);
        var rast = new Software3dRasterizer();
        int[] orthoPx = rast.render(new Scene3d(ortho, light, Color.BLACK,
                List.of(Node3d.of("q", quad, Material3d.builder().cullMode(GpuCullMode.NONE).specularStrength(1f).shininess(16f).build(), Mat4.IDENTITY))), 32, 32);
        int centerPx = orthoPx[16 * 32 + 16];
        assertTrue(((centerPx >>> 24) & 0xff) > 180, "Orthographic camera facing lit quad must be brightly lit: " + Integer.toHexString(centerPx));

        // 4. FRONT cull & negative-determinant reflection picking.
        var frontOnly = Node3d.of("front", Primitives3d.cube(2f), Material3d.builder().cullMode(GpuCullMode.FRONT).build(), Mat4.IDENTITY);
        var reflected = Node3d.of("reflected", Primitives3d.cube(2f), Material3d.builder().cullMode(GpuCullMode.FRONT).build(), Mat4.scale(-1f, 1f, 1f));
        var centerRay = new Ray(new Vec3(0f, 0f, 5f), new Vec3(0f, 0f, -1f));
        PickHit3d frontHit = Objects.requireNonNull(new Scene3d(ortho, light, Color.BLACK, List.of(frontOnly)).pick(centerRay));
        assertEquals(6.0f, frontHit.distance(), 1e-3f, "FRONT cull must hit the far inner face at z = -1");
        PickHit3d reflectedHit = Objects.requireNonNull(new Scene3d(ortho, light, Color.BLACK, List.of(reflected)).pick(centerRay));
        assertEquals(6.0f, reflectedHit.distance(), 1e-3f, "Reflected FRONT cull must un-swap winding and hit the far inner face");

        // 5. Liang-Barsky line clipping renders long line extending well past screen bounds without dropping it.
        var lineB = Mesh3d.builder(GpuTopology.LINES);
        lineB.vertex(new Vec3(-500f, 0f, 0f), Vec3.UNIT_Y, 0f, 0f, Color.srgb(1f, 0f, 0f));
        lineB.vertex(new Vec3(500f, 0f, 0f), Vec3.UNIT_Y, 1f, 0f, Color.srgb(1f, 0f, 0f));
        lineB.line(0, 1);
        int[] linePx = rast.render(new Scene3d(
                new PerspectiveCamera(new Vec3(0f, 0f, 2f), Vec3.ZERO, Vec3.UNIT_Y, (float) Math.toRadians(60.0), 0.1f, 50f),
                LightRig3d.STUDIO_DEFAULT, Color.BLACK,
                List.of(Node3d.helper("line", lineB.build(), Material3d.DEFAULT_UNLIT, Mat4.IDENTITY))), 32, 32);
        boolean sawRedLine = false;
        for (int px : linePx) if (((px >>> 24) & 0xff) > 200) { sawRedLine = true; break; }
        assertTrue(sawRedLine, "Liang-Barsky clipped line extending past screen edges must still draw");

        // 6. ObjLoader partial normals recompute smooth normals; cone skips degenerate tris; odd grid has no major line.
        String partialObj = """
                v 0 0 0
                v 1 0 0
                v 0 0 1
                vn 0 1 0
                f 1//1 2 3
                """;
        Mesh3d partial = ObjLoader.parse(partialObj);
        assertEquals(3, partial.indexCount());
        Mesh3d cone = Primitives3d.cylinder(0f, 1f, 2f, 8, true);
        assertEquals(8 * 2 * 3, cone.indexCount(), "Cone should emit 8 side triangles + 8 bottom cap triangles");
        Mesh3d oddGrid = Primitives3d.gridLines(2f, 3, Color.srgb(1f, 0f, 0f), Color.srgb(0f, 0f, 1f));
        for (int i = 0; i < oddGrid.vertexCount(); i++) {
            float red = oddGrid.vertexFloat(i * Mesh3d.FLOATS_PER_VERTEX + 12);
            assertTrue(red < 0.1f, "Odd-division grid must not mark an off-center line as major");
        }

        // 7. Gpu3dSceneRenderer.trimUnused() releases unused mesh buffers immediately.
        var liveBuffers = new AtomicInteger();
        var events = new ArrayList<String>();
        var device = new MockGpuDevice(events, liveBuffers);
        var color = new MockGpuTexture(32, 32, GpuTextureFormat.RGBA8_UNORM, GpuTextureUsage.RENDER_TARGET.mask());
        var depth = new MockGpuTexture(32, 32, GpuTextureFormat.DEPTH32_FLOAT, GpuTextureUsage.DEPTH_ATTACHMENT.mask());
        try (var renderer = new Gpu3dSceneRenderer(device)) {
            renderer.render(new Scene3d(ortho, light, Color.BLACK, List.of(Node3d.of("a", Primitives3d.cube(1f), Material3d.DEFAULT_LIT, Mat4.IDENTITY))),
                    device.beginFrame(), color, depth);
            int withOne = liveBuffers.get();
            renderer.render(new Scene3d(ortho, light, Color.BLACK, List.of(Node3d.of("b", Primitives3d.cube(2f), Material3d.DEFAULT_LIT, Mat4.IDENTITY))),
                    device.beginFrame(), color, depth);
            assertTrue(liveBuffers.get() > withOne);
            renderer.trimUnused();
            assertEquals(withOne, liveBuffers.get(), "trimUnused() must release buffers not in the latest frame");
        }
        assertEquals(0, liveBuffers.get());
    }

    /// Helper creating a pointer event for headless Viewport3D tests.
    private static PointerEvent pointer(PointerAction action, float x, float y, int button, int buttonsMask,
                                        float scrollY, long nanos, long surfaceGen, long commitVer) {
        return new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, action, x, y,
                buttonsMask == 0 ? 0f : 1f, 0f, scrollY, false, button, buttonsMask, 0, nanos, surfaceGen, commitVer);
    }

    /// Minimal mock GPU device tracking buffer lifetime and 3D pass command order.
    @NotNullByDefault
    private static final class MockGpuDevice implements GpuDevice, GpuCommandEncoder, Gpu3dCapability {
        /// Recorded pass and draw call sequence.
        private final List<String> events;
        /// Live buffer counter verifying leak-free cleanup.
        private final AtomicInteger liveBuffers;
        /// Last allocation for each usage, retained for upload assertions.
        private final Map<Integer, MemorySegment> buffers = new HashMap<>();
        /// Submission queue key.
        private final QueueKey queue = new QueueKey(1L, 0);
        /// Advertised 3D-capable GPU flags.
        private final GpuCapabilities caps = new GpuCapabilities(GpuBackendKind.VULKAN, 8192,
                false, true, "MockGPU", true);

        /// Creates a mock device bound to {@code events} and {@code liveBuffers}.
        MockGpuDevice(List<String> events, AtomicInteger liveBuffers) {
            this.events = events;
            this.liveBuffers = liveBuffers;
        }

        @Override public long deviceGeneration() { return 1L; }
        @Override public QueueKey primaryQueue() { return queue; }
        @Override public GpuCapabilities capabilities() { return caps; }
        @Override public GpuCommandEncoder beginFrame() { return this; }
        @Override public long submit(GpuCommandEncoder encoder) { return 1L; }
        @Override public long completedFence() { return 1L; }
        @Override public boolean isLost() { return false; }
        @Override public void close() {}
        @Override public GpuTexture createTexture(GpuTextureDescriptor d) {
            return new MockGpuTexture(d.width(), d.height(), d.format(), d.usageMask());
        }
        @Override public GpuBuffer createBuffer(GpuBufferDescriptor d) {
            liveBuffers.incrementAndGet();
            var data = MemorySegment.ofArray(new byte[Math.toIntExact(d.byteSize())]);
            buffers.put(d.usageMask(), data);
            return new MockGpuBuffer(data, d.usageMask(), liveBuffers);
        }
        @Override public GpuSwapchain createSwapchain(Surface s, int w, int h, FramePacingConfig p) {
            throw new UnsupportedOperationException();
        }
        @Override public <T> @Nullable T queryCapability(Class<T> type) {
            return type == Gpu3dCapability.class ? type.cast(this) : null;
        }
        @Override public void beginRenderPass(GpuTexture t, GpuLoadOp l, GpuViewport v) {}
        @Override public void setScissor(int x, int y, int w, int h) {}
        @Override public void drawInstanced(org.glavo.oruto.spi.gpu.GpuPipelineKind p, GpuBlendState b,
                                            GpuBuffer i, int o, int c, int stride, @Nullable GpuTexture t0,
                                            GpuFilterMode f0, @Nullable GpuTexture t1, GpuFilterMode f1,
                                            float u0, float u1, float u2, float u3) {}
        @Override public void endRenderPass() {}
        @Override public void begin3dPass(GpuTexture c, GpuTexture d, GpuLoadOp l, boolean cd, float cdv, GpuViewport v) {
            events.add("begin3d");
        }
        @Override public void set3dScissor(int x, int y, int w, int h) {}
        @Override public void drawMesh3d(Gpu3dPipelineKind p, GpuBlendState b, GpuDepthState ds, GpuCullMode cm,
                                         GpuTopology t, GpuBuffer vb, int vo, int vc, @Nullable GpuBuffer ib,
                                         int io, int ic, GpuBuffer ub, int uo, @Nullable GpuTexture tex, GpuFilterMode f) {
            events.add("draw:" + b.name());
        }
        @Override public void end3dPass() {
            events.add("end3d");
        }
    }

    /// Minimal mock GPU buffer counting close calls.
    @NotNullByDefault
    private static final class MockGpuBuffer implements GpuBuffer {
        /// Contents after the latest upload.
        private final MemorySegment data;
        /// Usage mask.
        private final int usage;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a tracked mock buffer.
        MockGpuBuffer(MemorySegment data, int usage, AtomicInteger live) {
            this.data = data;
            this.usage = usage;
            this.live = live;
        }

        @Override public long byteSize() { return data.byteSize(); }
        @Override public int usageMask() { return usage; }
        /// Emulates an immediate copy on a backend without native memory.
        @Override public void upload(MemorySegment s, long so, long dof, long len) {
            assertFalse(s.isNative());
            MemorySegment.copy(s, so, data, dof, len);
        }
        @Override public <T> @Nullable T queryCapability(Class<T> type) { return null; }
        @Override public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }

    /// Minimal mock GPU texture.
    @NotNullByDefault
    private record MockGpuTexture(int width, int height, GpuTextureFormat format, int usageMask) implements GpuTexture {
        @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment p, int stride) {}
        @Override public <T> @Nullable T queryCapability(Class<T> type) { return null; }
        @Override public void close() {}
    }
}
