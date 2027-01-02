package org.glavo.oruto.scene3d.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.GPU3DSceneRenderer;
import org.glavo.oruto.scene3d.InfiniteGrid3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.RenderOptions3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.Viewport3DShadingMode;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUProgrammableDevice;
import org.glavo.oruto.spi.gpu.GPUReadbackCapability;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit and live-GPU tests verifying {@link InfiniteGrid3D} shader compilation across all 7 targets,
/// X/Z axis rendering, depth intersection with opaque geometry, and {@link Viewport3DShadingMode} modes.
@NotNullByDefault
final class InfiniteGrid3DTest {
    /// Image dimension for software and GPU checks.
    private static final int SIZE = 160;

    /// Builds a studio scene with an opaque box straddling {@code y = 0} at the origin.
    private static Scene3D gridSceneWithBox() {
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(5.5f, 4.2f, 6.2f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 120f);
        Node3D box = Node3D.of(
                "straddle-box",
                Primitives3D.box(1.8f, 1.8f, 1.8f, Color.srgb(0.75f, 0.75f, 0.75f)),
                Material3D.builder().baseColor(Color.srgb(0.75f, 0.75f, 0.75f)).build(),
                Mat4.IDENTITY);
        return new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(box));
    }

    /// Discovers the highest-priority headless programmable GPU device supporting readback.
    private static @Nullable GPUDevice openProgrammableReadbackDevice() {
        List<GPUBackendProvider> providers = ServiceLoader.load(GPUBackendProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(GPUBackendProvider::isAvailable)
                .sorted(Comparator.comparingInt(GPUBackendProvider::priority).reversed())
                .toList();
        for (GPUBackendProvider provider : providers) {
            try {
                GPUDevice candidate = provider.create().createDevice();
                if (candidate.capabilities().supportsProgrammablePipelines()
                        && candidate.queryCapability(GPUProgrammableDevice.class) != null
                        && candidate.queryCapability(GPUReadbackCapability.class) != null) {
                    return candidate;
                }
                candidate.close();
            } catch (Throwable ex) {
                System.err.println("InfiniteGrid3DTest: skipping backend '" + provider.id() + "': " + ex);
            }
        }
        return null;
    }

    /// Verifies {@link Oruto3DShaders#compileInfiniteGridBundle()} emits valid payloads for all 7 graphics targets.
    @Test
    void infiniteGridShaderCompilesAcrossAllSevenTargets() {
        ShaderBundle bundle = Oruto3DShaders.compileInfiniteGridBundle();
        ShaderTarget[] graphicsTargets = {
                ShaderTarget.SPIRV_1_3,
                ShaderTarget.DXBC_5_0,
                ShaderTarget.HLSL_SM_5_0,
                ShaderTarget.MSL_2_1,
                ShaderTarget.WGSL,
                ShaderTarget.GLSL_330,
                ShaderTarget.ESSL_3_0
        };
        for (ShaderTarget target : graphicsTargets) {
            byte[] vs = bundle.payload(Oruto3DShaders.VS_INFINITE_GRID, target);
            byte[] fs = bundle.payload(Oruto3DShaders.FS_INFINITE_GRID, target);
            assertTrue(vs.length > 0, "Empty VS_INFINITE_GRID payload for " + target);
            assertTrue(fs.length > 0, "Empty FS_INFINITE_GRID payload for " + target);
        }
    }

    /// Verifies software rasterizer renders red X-axis, blue Z-axis, grid lines, and occludes behind opaque box.
    @Test
    void softwareInfiniteGridRendersAxesAndOccludesBehindBox() {
        Scene3D scene = gridSceneWithBox();
        var sw = new Software3DRasterizer(1);
        int[] noGrid = sw.render(scene, SIZE, SIZE, RenderOptions3D.DEFAULT);
        int[] withGrid = sw.render(scene, SIZE, SIZE, RenderOptions3D.DEFAULT.withInfiniteGrid(InfiniteGrid3D.DEFAULT));

        int redAxisPixels = 0;
        int blueAxisPixels = 0;
        int gridDiffPixels = 0;
        for (int i = 0; i < withGrid.length; i++) {
            int p = withGrid[i];
            int r = (p >>> 24) & 0xFF;
            int g = (p >>> 16) & 0xFF;
            int b = (p >>> 8) & 0xFF;
            if (p != noGrid[i]) {
                gridDiffPixels++;
                if (r > g + 35 && r > b + 35) redAxisPixels++;
                if (b > r + 35 && b > g + 35) blueAxisPixels++;
            }
        }
        assertTrue(gridDiffPixels > 200, "Expected visible infinite grid pixels, got " + gridDiffPixels);
        assertTrue(redAxisPixels > 10, "Expected red X-axis pixels along z=0, got " + redAxisPixels);
        assertTrue(blueAxisPixels > 10, "Expected blue Z-axis pixels along x=0, got " + blueAxisPixels);

        // Center pixel lies squarely on the opaque grey box and must NOT be overwritten by the red/blue origin axes.
        int centerWithGrid = withGrid[(SIZE / 2) * SIZE + (SIZE / 2)];
        int centerNoGrid = noGrid[(SIZE / 2) * SIZE + (SIZE / 2)];
        assertEquals(centerNoGrid, centerWithGrid, "Opaque box center must occlude the ground grid at y=0");
    }

    /// Verifies live programmable GPU renders InfiniteGrid3D X/Z axes with proper depth occlusion behind an opaque box.
    @Test
    void liveGPUInfiniteGridRendersAxesAndDepthOccludes() {
        @Nullable GPUDevice device = openProgrammableReadbackDevice();
        Assumptions.assumeTrue(device != null, "No headless programmable GPU backend with readback available");
        try (device) {
            GPUReadbackCapability readback = device.queryCapability(GPUReadbackCapability.class);
            Assumptions.assumeTrue(readback != null, "GPU readback unavailable");

            Scene3D scene = gridSceneWithBox();
            GPUTexture color = device.createTexture(new GPUTextureDescriptor(
                    SIZE, SIZE, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "GridTestColor"));
            GPUTexture depth = device.createTexture(new GPUTextureDescriptor(
                    SIZE, SIZE, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask(),
                    "GridTestDepth"));

            int stride = SIZE * 4;
            try (color; depth; var renderer = new GPU3DSceneRenderer(device); var arena = Arena.ofConfined()) {
                MemorySegment bufNoGrid = arena.allocate((long) stride * SIZE, 4);
                MemorySegment bufGrid = arena.allocate((long) stride * SIZE, 4);

                try (var encoder = device.beginFrame()) {
                    renderer.render(scene, encoder, color, depth, RenderOptions3D.DEFAULT);
                    device.submit(encoder);
                }
                readback.readback(color, bufNoGrid, stride);

                try (var encoder = device.beginFrame()) {
                    renderer.render(scene, encoder, color, depth,
                            RenderOptions3D.DEFAULT.withInfiniteGrid(InfiniteGrid3D.DEFAULT));
                    device.submit(encoder);
                }
                readback.readback(color, bufGrid, stride);

                int redAxis = 0;
                int blueAxis = 0;
                int changed = 0;
                for (int i = 0; i < SIZE * SIZE; i++) {
                    long off = (long) i * 4L;
                    int r0 = Byte.toUnsignedInt(bufNoGrid.get(ValueLayout.JAVA_BYTE, off));
                    int g0 = Byte.toUnsignedInt(bufNoGrid.get(ValueLayout.JAVA_BYTE, off + 1));
                    int b0 = Byte.toUnsignedInt(bufNoGrid.get(ValueLayout.JAVA_BYTE, off + 2));

                    int r1 = Byte.toUnsignedInt(bufGrid.get(ValueLayout.JAVA_BYTE, off));
                    int g1 = Byte.toUnsignedInt(bufGrid.get(ValueLayout.JAVA_BYTE, off + 1));
                    int b1 = Byte.toUnsignedInt(bufGrid.get(ValueLayout.JAVA_BYTE, off + 2));

                    if (r0 != r1 || g0 != g1 || b0 != b1) {
                        changed++;
                        if (r1 > g1 + 25 && r1 > b1 + 25) redAxis++;
                        if (b1 > r1 + 25 && b1 > g1 + 25) blueAxis++;
                    }
                }
                assertTrue(changed > 200, "Expected GPU infinite grid pixels, got " + changed);
                assertTrue(redAxis > 8, "Expected GPU red X-axis pixels, got " + redAxis);
                assertTrue(blueAxis > 8, "Expected GPU blue Z-axis pixels, got " + blueAxis);

                long centerOff = (long) ((SIZE / 2) * SIZE + (SIZE / 2)) * 4L;
                int cr0 = Byte.toUnsignedInt(bufNoGrid.get(ValueLayout.JAVA_BYTE, centerOff));
                int cg0 = Byte.toUnsignedInt(bufNoGrid.get(ValueLayout.JAVA_BYTE, centerOff + 1));
                int cb0 = Byte.toUnsignedInt(bufNoGrid.get(ValueLayout.JAVA_BYTE, centerOff + 2));
                int cr1 = Byte.toUnsignedInt(bufGrid.get(ValueLayout.JAVA_BYTE, centerOff));
                int cg1 = Byte.toUnsignedInt(bufGrid.get(ValueLayout.JAVA_BYTE, centerOff + 1));
                int cb1 = Byte.toUnsignedInt(bufGrid.get(ValueLayout.JAVA_BYTE, centerOff + 2));
                assertEquals(cr0, cr1, "GPU opaque box center R must occlude grid");
                assertEquals(cg0, cg1, "GPU opaque box center G must occlude grid");
                assertEquals(cb0, cb1, "GPU opaque box center B must occlude grid");

                System.out.printf("InfiniteGrid3DTest: backend=%s changed=%d redAxis=%d blueAxis=%d passes=%s%n",
                        device.capabilities().backendKind(), changed, redAxis, blueAxis,
                        renderer.lastRenderGraphStats().passNames());
            }
        }
    }

    /// Verifies all 4 {@link Viewport3DShadingMode} values render cleanly with distinct expected visual signatures.
    @Test
    void shadingModesProduceDistinctExpectedSignatures() {
        PerspectiveCamera frontCam = new PerspectiveCamera(
                new Vec3(0f, 0f, 4.5f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 50f);
        Node3D box = Node3D.of(
                "unit-box",
                Primitives3D.box(2f, 2f, 2f, Color.srgb(0.8f, 0.25f, 0.2f)),
                Material3D.builder().baseColor(Color.srgb(0.8f, 0.25f, 0.2f)).build(),
                Mat4.IDENTITY);
        Scene3D scene = new Scene3D(frontCam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(box));

        var sw = new Software3DRasterizer(1);
        int[] shaded = sw.render(scene, 96, 96, RenderOptions3D.DEFAULT.withShadingMode(Viewport3DShadingMode.SHADED));
        int[] wire = sw.render(scene, 96, 96, RenderOptions3D.DEFAULT.withShadingMode(Viewport3DShadingMode.WIREFRAME));
        int[] shadedWire = sw.render(scene, 96, 96,
                RenderOptions3D.DEFAULT.withShadingMode(Viewport3DShadingMode.SHADED_WIREFRAME));
        int[] normals = sw.render(scene, 96, 96, RenderOptions3D.DEFAULT.withShadingMode(Viewport3DShadingMode.NORMALS));

        int centerIdx = 48 * 96 + 48;
        // Center of +Z face in NORMALS mode maps (0, 0, 1) -> (0.5, 0.5, 1.0) = (128, 128, 255).
        int nPx = normals[centerIdx];
        int nr = (nPx >>> 24) & 0xFF;
        int ng = (nPx >>> 16) & 0xFF;
        int nb = (nPx >>> 8) & 0xFF;
        assertEquals(128, nr, 4, "Expected +Z normal R ≈ 128");
        assertEquals(128, ng, 4, "Expected +Z normal G ≈ 128");
        assertEquals(255, nb, 4, "Expected +Z normal B ≈ 255");

        // WIREFRAME mode leaves face interior (away from the quad diagonal) empty background while rendering edges.
        int offDiagonalInteriorIdx = 38 * 96 + 52;
        assertEquals(0x000000FF, wire[offDiagonalInteriorIdx],
                "Wireframe triangle interior must stay empty background");
        int wireLit = 0;
        int shadedWireDiff = 0;
        for (int i = 0; i < wire.length; i++) {
            if (wire[i] != 0x000000FF) wireLit++;
            if (shadedWire[i] != shaded[i]) shadedWireDiff++;
        }
        assertTrue(wireLit > 50, "Wireframe must render box edge lines");
        assertTrue(shadedWireDiff > 30, "SHADED_WIREFRAME must overlay visible edges on shaded geometry");
    }
}
