package org.glavo.oruto.scene3d.tests;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene3d.Camera3D;
import org.glavo.oruto.scene3d.DirectionalLight3D;
import org.glavo.oruto.scene3d.Environment3D;
import org.glavo.oruto.scene3d.EnvironmentBackdrop;
import org.glavo.oruto.scene3d.Fog3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.HemisphereLight3D;
import org.glavo.oruto.scene3d.LightNode3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.OrthographicCamera;
import org.glavo.oruto.scene3d.PBRMaterial3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.PointLight3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.ShadowFrustum3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.SpotLight3D;
import org.glavo.oruto.scene3d.Texture3D;
import org.glavo.oruto.scene3d.ToneMapping3D;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit and software-rasterizer tests for PBR materials, multi-light rigs, octahedral IBL,
/// shadows, fog, and tone mapping.
@NotNullByDefault
class PBRMaterialAndIBLTest {
    /// Extracts linear red channel from packed {@code 0xRRGGBBAA}.
    private static float redLin(int rgba) {
        return Color.srgb8ToLinear((rgba >>> 24) & 0xff);
    }

    /// Extracts linear green channel from packed {@code 0xRRGGBBAA}.
    private static float greenLin(int rgba) {
        return Color.srgb8ToLinear((rgba >>> 16) & 0xff);
    }

    /// Extracts linear blue channel from packed {@code 0xRRGGBBAA}.
    private static float blueLin(int rgba) {
        return Color.srgb8ToLinear((rgba >>> 8) & 0xff);
    }

    /// Computes relative luminance from packed {@code 0xRRGGBBAA}.
    private static float luma(int rgba) {
        return 0.2126f * redLin(rgba) + 0.7152f * greenLin(rgba) + 0.0722f * blueLin(rgba);
    }

    /// Creates a flat XY quad facing {@code +Z} with computed tangents for normal-map tests.
    private static Mesh3D tangentQuad(float halfSize) {
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        b.vertex(new Vec3(-halfSize, -halfSize, 0f), Vec3.UNIT_Z, 0f, 1f, Color.WHITE);
        b.vertex(new Vec3(halfSize, -halfSize, 0f), Vec3.UNIT_Z, 1f, 1f, Color.WHITE);
        b.vertex(new Vec3(halfSize, halfSize, 0f), Vec3.UNIT_Z, 1f, 0f, Color.WHITE);
        b.vertex(new Vec3(-halfSize, halfSize, 0f), Vec3.UNIT_Z, 0f, 0f, Color.WHITE);
        b.quad(0, 1, 2, 3);
        return b.build().computeTangents();
    }

    /// Verifies legacy material default stays Blinn-Phong while {@link PBRMaterial3D} enables PBR and IOR F0 math.
    @Test
    void materialDefaultsAndDielectricF0() {
        assertFalse(Material3D.DEFAULT_LIT.pbr());
        assertEquals(0.04f, Material3D.DEFAULT_LIT.dielectricF0(), 1e-6f);

        PBRMaterial3D gold = PBRMaterial3D.metallic(Color.srgb(1f, 0.76f, 0.34f), 1f, 0.2f);
        assertTrue(gold.toMaterial3D().pbr());
        assertTrue(gold.toMaterial3D().lit());
        assertEquals(1f, gold.metallic(), 1e-6f);
        assertEquals(0.2f, gold.roughness(), 1e-6f);

        PBRMaterial3D glass = PBRMaterial3D.builder().ior(1.8f).roughness(0.1f).build();
        float expectedF0 = (0.8f / 2.8f) * (0.8f / 2.8f);
        assertEquals(expectedF0, glass.dielectricF0(), 1e-6f);
    }

    /// Verifies metallic x roughness sphere matrix under {@link Environment3D#studio()}.
    @Test
    void metallicRoughnessMatrixUnderStudioIBL() {
        Environment3D studio = Environment3D.studio();
        assertEquals(Environment3D.ATLAS_BYTE_SIZE, studio.octahedralAtlas().byteSize());
        assertTrue(studio.octahedralAtlas().byteSize() < 256 * 1024);

        LightRig3D rig = LightRig3D.builder()
                .environment(studio)
                .toneMapping(ToneMapping3D.NEUTRAL_KHR)
                .build();

        Camera3D cam = new OrthographicCamera(new Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UNIT_Y, 2.2f, 0.1f, 20f);
        Mesh3D sphere = Primitives3D.uvSphere(0.55f, 32, 20);
        Color baseColor = Color.srgb(0.95f, 0.65f, 0.20f); // gold-like warm color

        float[] metals = {0.0f, 0.5f, 1.0f};
        float[] roughnesses = {0.05f, 0.5f, 1.0f};
        List<Node3D> nodes = new ArrayList<>();
        for (int row = 0; row < metals.length; row++) {
            for (int col = 0; col < roughnesses.length; col++) {
                float x = (col - 1) * 1.35f;
                float y = (1 - row) * 1.35f;
                Material3D mat = PBRMaterial3D.metallic(baseColor, metals[row], roughnesses[col]).toMaterial3D();
                nodes.add(Node3D.of("s_" + row + "_" + col, sphere, mat, Mat4.translation(x, y, 0f)));
            }
        }

        int w = 240, h = 240;
        int[] pixels = new Software3DRasterizer(2).render(new Scene3D(cam, rig, Color.BLACK, nodes), w, h);

        // Compute peak luminance and average color per sphere.
        float[][] peak = new float[3][3];
        float[][] avgR = new float[3][3];
        float[][] avgB = new float[3][3];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int cx = Math.round(((col - 1) * 1.35f / (2.2f * w / h) * 0.5f + 0.5f) * w);
                int cy = Math.round((0.5f - ((1 - row) * 1.35f / 2.2f * 0.5f)) * h);
                int count = 0;
                for (int dy = -22; dy <= 22; dy++) {
                    for (int dx = -22; dx <= 22; dx++) {
                        int px = cx + dx, py = cy + dy;
                        if (px < 0 || py < 0 || px >= w || py >= h) continue;
                        int argb = pixels[py * w + px];
                        assertEquals(255, argb & 0xff);
                        float l = luma(argb);
                        assertTrue(Float.isFinite(l) && l >= 0f && l <= 1.0001f);
                        if (l > peak[row][col]) peak[row][col] = l;
                        if (l > 0.01f) {
                            avgR[row][col] += redLin(argb);
                            avgB[row][col] += blueLin(argb);
                            count++;
                        }
                    }
                }
                assertTrue(count > 100, "Sphere (" + row + "," + col + ") should cover many pixels");
                avgR[row][col] /= count;
                avgB[row][col] /= count;
            }
        }

        // Smooth metallic sphere should have a higher peak specular highlight than rough metallic sphere.
        assertTrue(peak[2][0] > peak[2][2],
                "Smooth metal peak (" + peak[2][0] + ") should exceed rough metal peak (" + peak[2][2] + ")");
        // Smooth dielectric sphere should also have a sharper peak than rough dielectric.
        assertTrue(peak[0][0] > peak[0][2],
                "Smooth dielectric peak (" + peak[0][0] + ") should exceed rough dielectric peak (" + peak[0][2] + ")");
        // Metallic gold sphere strongly tints its specular reflections (R >> B).
        assertTrue(avgR[2][0] > avgB[2][0] * 2.0f,
                "Metallic gold reflection should remain strongly warm-tinted");

        // Compare peak pixel chroma of smooth dielectric vs smooth metal:
        // Dielectric Fresnel highlights mix in white specular from studio softboxes, raising blue ratio relative to metal.
        float dielectricBlueRatio = avgB[0][0] / Math.max(1e-4f, avgR[0][0]);
        float metalBlueRatio = avgB[2][0] / Math.max(1e-4f, avgR[2][0]);
        assertTrue(dielectricBlueRatio > metalBlueRatio,
                "Dielectric sphere (" + dielectricBlueRatio + ") should have whiter specular/higher B/R ratio than metal (" + metalBlueRatio + ")");
    }

    /// Verifies Fresnel grazing brightening at the rim of a smooth dielectric sphere under studio IBL.
    @Test
    void fresnelGrazingBrightensDielectricRim() {
        Environment3D studio = Environment3D.studio();
        LightRig3D rig = LightRig3D.builder()
                .environment(studio)
                .toneMapping(ToneMapping3D.NONE)
                .build();
        Camera3D cam = new OrthographicCamera(new Vec3(0f, 0f, 4f), Vec3.ZERO, Vec3.UNIT_Y, 1.0f, 0.1f, 10f);
        Mesh3D sphere = Primitives3D.uvSphere(0.8f, 48, 32);

        // Dark smooth dielectric: center reflection is dominated by F0 (~0.04), grazing rim rises toward 1.0.
        Material3D glossyBlack = PBRMaterial3D.dielectric(Color.srgb(0.02f, 0.02f, 0.02f), 0.08f).toMaterial3D();
        int size = 128;
        int[] pixels = new Software3DRasterizer(1).render(
                new Scene3D(cam, rig, Color.BLACK, List.of(Node3D.of("s", sphere, glossyBlack, Mat4.IDENTITY))),
                size, size);

        // Average near center (N dot V ~ 1) vs near grazing rim (r ~ 0.72..0.77 of sphere radius = 51 px).
        float centerSum = 0f;
        int centerCount = 0;
        for (int dy = -6; dy <= 6; dy++) {
            for (int dx = -6; dx <= 6; dx++) {
                centerSum += luma(pixels[(size / 2 + dy) * size + (size / 2 + dx)]);
                centerCount++;
            }
        }
        float centerLuma = centerSum / centerCount;

        float rimSum = 0f;
        int rimCount = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x + 0.5f) - size * 0.5f;
                float dy = (y + 0.5f) - size * 0.5f;
                float dist = (float) Math.sqrt(dx * dx + dy * dy);
                if (dist >= 46f && dist <= 49.5f) {
                    rimSum += luma(pixels[y * size + x]);
                    rimCount++;
                }
            }
        }
        float rimLuma = rimSum / rimCount;
        assertTrue(rimCount > 50);
        assertTrue(rimLuma > centerLuma * 1.5f,
                "Grazing rim (" + rimLuma + ") should be significantly brighter than center (" + centerLuma + ") due to Fresnel");
    }

    /// Verifies tangent-space normal maps perturb lighting deterministically relative to a flat normal map.
    @Test
    void normalMapShiftsLightingResponse() {
        byte[] flatBytes = new byte[4];
        flatBytes[0] = (byte) 128;
        flatBytes[1] = (byte) 128;
        flatBytes[2] = (byte) 255;
        flatBytes[3] = (byte) 255;
        Texture3D flatNormal = Texture3D.ofRGBA8(1, 1, flatBytes, GPUFilterMode.NEAREST, false);

        // Tilted normal pointing strongly toward -X (away from a +X key light).
        byte[] tiltedBytes = new byte[4];
        tiltedBytes[0] = (byte) 32;
        tiltedBytes[1] = (byte) 128;
        tiltedBytes[2] = (byte) 200;
        tiltedBytes[3] = (byte) 255;
        Texture3D tiltedNormal = Texture3D.ofRGBA8(1, 1, tiltedBytes, GPUFilterMode.NEAREST, false);

        LightRig3D rig = LightRig3D.builder()
                .addLight(new DirectionalLight3D(new Vec3(0.8f, 0f, 0.6f), Color.WHITE, 2.0f, false))
                .toneMapping(ToneMapping3D.NONE)
                .build();
        Camera3D cam = new OrthographicCamera(new Vec3(0f, 0f, 3f), Vec3.ZERO, Vec3.UNIT_Y, 1f, 0.1f, 10f);
        Mesh3D quad = tangentQuad(0.8f);

        Material3D flatMat = PBRMaterial3D.builder()
                .baseColor(Color.WHITE)
                .roughness(0.8f)
                .normalTexture(flatNormal)
                .buildMaterial3D();
        Material3D tiltedMat = PBRMaterial3D.builder()
                .baseColor(Color.WHITE)
                .roughness(0.8f)
                .normalTexture(tiltedNormal)
                .buildMaterial3D();

        Software3DRasterizer rast = new Software3DRasterizer(1);
        int flatPx = rast.render(new Scene3D(cam, rig, Color.BLACK, List.of(Node3D.of("q", quad, flatMat, Mat4.IDENTITY))), 32, 32)[16 * 32 + 16];
        int tiltedPx = rast.render(new Scene3D(cam, rig, Color.BLACK, List.of(Node3D.of("q", quad, tiltedMat, Mat4.IDENTITY))), 32, 32)[16 * 32 + 16];

        assertTrue(luma(flatPx) > luma(tiltedPx) + 0.15f,
                "Flat normal (" + luma(flatPx) + ") facing key light should be much brighter than tilted-away normal (" + luma(tiltedPx) + ")");
    }

    /// Verifies {@link PointLight3D} inverse-square attenuation and strict zero cutoff beyond {@code range}.
    @Test
    void pointLightDistanceAttenuationAndRange() {
        assertThrows(IllegalArgumentException.class, () -> new PointLight3D(Vec3.ZERO, Color.WHITE, -1f, 5f));
        assertThrows(IllegalArgumentException.class, () -> new PointLight3D(Vec3.ZERO, Color.WHITE, 1f, 0f));

        PointLight3D point = new PointLight3D(new Vec3(-1.5f, 0f, 1.2f), Color.WHITE, 12.0f, 3.0f);
        assertEquals(0f, point.attenuation(3.0f));
        assertEquals(0f, point.attenuation(5.0f));
        assertTrue(point.attenuation(0.5f) > point.attenuation(2.0f));

        LightRig3D rig = LightRig3D.builder()
                .addLight(point)
                .toneMapping(ToneMapping3D.NONE)
                .build();
        Camera3D cam = new OrthographicCamera(new Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UNIT_Y, 2f, 0.1f, 15f);
        Mesh3D quad = tangentQuad(0.45f);
        Material3D mat = PBRMaterial3D.dielectric(Color.WHITE, 0.9f).toMaterial3D();

        Node3D nearNode = Node3D.of("near", quad, mat, Mat4.translation(-1.5f, 0f, 0f)); // dist ~ 1.2 < 3.0
        Node3D farNode = Node3D.of("far", quad, mat, Mat4.translation(2.2f, 0f, 0f));   // dist ~ 3.89 > 3.0
        int w = 128, h = 64;
        int[] pixels = new Software3DRasterizer(1).render(
                new Scene3D(cam, rig, Color.BLACK, List.of(nearNode, farNode)), w, h);

        int nearPx = pixels[32 * w + 40];
        int farPx = pixels[32 * w + 99];
        assertTrue(luma(nearPx) > 0.3f, "Near quad should be well lit by point light");
        assertEquals(0f, luma(farPx), 1e-5f, "Quad beyond point light range must receive zero contribution");
    }

    /// Verifies {@link SpotLight3D} smooth cone falloff and angle validation.
    @Test
    void spotLightConeFalloff() {
        assertThrows(IllegalArgumentException.class,
                () -> new SpotLight3D(Vec3.ZERO, Vec3.UNIT_Y, Color.WHITE, 1f, 5f, 0.5f, 0.3f));
        assertThrows(IllegalArgumentException.class,
                () -> new SpotLight3D(Vec3.ZERO, Vec3.UNIT_Y, Color.WHITE, 1f, 5f, 0.1f, 2.0f));

        SpotLight3D spot = new SpotLight3D(
                new Vec3(0f, 0f, 2.5f),
                new Vec3(0f, 0f, -1f),
                Color.WHITE,
                16.0f,
                10.0f,
                (float) Math.toRadians(10),
                (float) Math.toRadians(20));

        LightRig3D rig = LightRig3D.builder()
                .addLight(spot)
                .toneMapping(ToneMapping3D.NONE)
                .build();
        Camera3D cam = new OrthographicCamera(new Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UNIT_Y, 2f, 0.1f, 15f);
        Mesh3D wall = tangentQuad(3.0f);
        Material3D mat = PBRMaterial3D.dielectric(Color.WHITE, 0.85f).toMaterial3D();

        int size = 128;
        int[] pixels = new Software3DRasterizer(1).render(
                new Scene3D(cam, rig, Color.BLACK, List.of(Node3D.of("wall", wall, mat, Mat4.IDENTITY))),
                size, size);

        int centerPx = pixels[(size / 2) * size + (size / 2)];
        int outsidePx = pixels[(size / 2) * size + 16]; // well outside 20 deg cone at distance 2.5
        assertTrue(luma(centerPx) > 0.5f, "Center inside spot cone should be bright");
        assertEquals(0f, luma(outsidePx), 1e-5f, "Pixels outside outer cone must be dark");
    }

    /// Verifies CPU shadow depth map darkens pixels occluded by a blocker under a shadow-casting directional light.
    @Test
    void directionalShadowDarkensOccludedPixels() {
        Camera3D cam = new PerspectiveCamera(new Vec3(0f, 4.5f, 6.0f), new Vec3(0f, 0f, 0f), Vec3.UNIT_Y,
                (float) Math.toRadians(45), 0.1f, 30f);

        // Ground plane facing +Y.
        var floorBuilder = Mesh3D.builder(GPUTopology.TRIANGLES);
        floorBuilder.vertex(new Vec3(-4f, 0f, 4f), Vec3.UNIT_Y, 0f, 0f, Color.WHITE);
        floorBuilder.vertex(new Vec3(4f, 0f, 4f), Vec3.UNIT_Y, 1f, 0f, Color.WHITE);
        floorBuilder.vertex(new Vec3(4f, 0f, -4f), Vec3.UNIT_Y, 1f, 1f, Color.WHITE);
        floorBuilder.vertex(new Vec3(-4f, 0f, -4f), Vec3.UNIT_Y, 0f, 1f, Color.WHITE);
        floorBuilder.quad(0, 1, 2, 3);
        Mesh3D floorMesh = floorBuilder.build();

        Material3D floorMat = PBRMaterial3D.dielectric(Color.srgb(0.85f, 0.85f, 0.85f), 0.8f).toMaterial3D();
        Material3D blockerMat = PBRMaterial3D.dielectric(Color.srgb(0.4f, 0.4f, 0.4f), 0.8f).toMaterial3D();

        Node3D floor = Node3D.of("floor", floorMesh, floorMat, Mat4.IDENTITY);
        // Blocker cube positioned directly overhead so its shadow falls on the ground center (0, 0, 0).
        Node3D blocker = Node3D.of("blocker", Primitives3D.cube(1.2f), blockerMat, Mat4.translation(0f, 1.8f, 0f));

        LightRig3D litNoShadow = LightRig3D.builder()
                .addLight(new DirectionalLight3D(Vec3.UNIT_Y, Color.WHITE, 2.5f, false))
                .hemisphere(Color.WHITE, Color.WHITE, 0.15f)
                .toneMapping(ToneMapping3D.NONE)
                .build();
        LightRig3D litWithShadow = LightRig3D.builder()
                .addLight(new DirectionalLight3D(Vec3.UNIT_Y, Color.WHITE, 2.5f, true))
                .hemisphere(Color.WHITE, Color.WHITE, 0.15f)
                .toneMapping(ToneMapping3D.NONE)
                .build();

        // Check that ShadowFrustum3D produces a finite non-identity matrix for the scene bounds.
        Scene3D shadowScene = new Scene3D(cam, litWithShadow, Color.BLACK, List.of(floor, blocker));
        Mat4 svp = ShadowFrustum3D.computeLightViewProjection(shadowScene.worldBounds(), Vec3.UNIT_Y);
        assertNotEquals(Mat4.IDENTITY, svp);

        Software3DRasterizer rast = new Software3DRasterizer(1);
        int size = 128;
        int[] unshadowed = rast.render(new Scene3D(cam, litNoShadow, Color.BLACK, List.of(floor, blocker)), size, size);
        int[] shadowed = rast.render(shadowScene, size, size);

        // Ground center pixel (0, 0, 0) lies directly under the floating blocker.
        int centerIdx = (size / 2) * size + (size / 2);
        // Off-side floor pixel remains fully lit.
        int litSideIdx = (size / 2) * size + 20;

        assertTrue(luma(shadowed[centerIdx]) < luma(unshadowed[centerIdx]) * 0.4f,
                "Shadowed ground center (" + luma(shadowed[centerIdx]) + ") must be much darker than unshadowed (" + luma(unshadowed[centerIdx]) + ")");
        assertEquals(luma(unshadowed[litSideIdx]), luma(shadowed[litSideIdx]), 0.02f,
                "Unoccluded side of floor should keep matching brightness");
    }

    /// Verifies {@link ToneMapping3D#NEUTRAL_KHR} preserves UI/brand color accuracy better than {@link ToneMapping3D#ACES_FILMIC}.
    @Test
    void toneMappingNeutralPreservesChromaBetterThanACES() {
        // Below compression onset (0.76), NEUTRAL_KHR preserves brand/UI colors closely while ACES darkens midtones.
        Vec3 brandOrange = new Vec3(0.70f, 0.25f, 0.05f);
        Vec3 noneMid = ToneMapping3D.NONE.apply(brandOrange);
        Vec3 neutralMid = ToneMapping3D.NEUTRAL_KHR.apply(brandOrange);
        Vec3 acesMid = ToneMapping3D.ACES_FILMIC.apply(brandOrange);

        assertEquals(0.70f, noneMid.x(), 1e-6f);
        float neutralErr = neutralMid.sub(brandOrange).length();
        float acesErr = acesMid.sub(brandOrange).length();
        assertTrue(neutralErr < acesErr,
                "NEUTRAL_KHR error (" + neutralErr + ") should be much smaller than ACES_FILMIC error (" + acesErr + ")");

        // Above compression onset, both stay strictly bounded in [0, 1] and monotonic with NEUTRAL_KHR preserving brightness.
        Vec3 brightBrand = new Vec3(1.8f, 0.5f, 0.1f);
        Vec3 neutralHigh = ToneMapping3D.NEUTRAL_KHR.apply(brightBrand);
        Vec3 acesHigh = ToneMapping3D.ACES_FILMIC.apply(brightBrand);

        assertTrue(neutralHigh.x() > 0.85f && neutralHigh.x() <= 1.0f);
        assertTrue(acesHigh.x() > 0.7f && acesHigh.x() <= 1.0f);
        assertTrue(neutralHigh.y() > 0f && neutralHigh.y() < neutralHigh.x());
        assertTrue(neutralHigh.z() >= 0f && neutralHigh.z() < neutralHigh.y());
        assertTrue(acesHigh.y() > 0f && acesHigh.y() < acesHigh.x());
        // Check exact Khronos Neutral compression formula: at peak < 0.76, max channel equals peak - offset.
        float expectedOffset = 0.05f - 6.25f * 0.05f * 0.05f;
        assertEquals(0.70f - expectedOffset, neutralMid.x(), 1e-5f);
    }

    /// Verifies studio, neutral, and custom equirectangular environments stay compact and produce valid finite samples.
    @Test
    void environmentFactoriesAndOctahedralRoundTrip() {
        // Octahedral encode/decode round trip across cardinal and diagonal directions.
        Vec3[] dirs = {
                Vec3.UNIT_X, Vec3.UNIT_Y, Vec3.UNIT_Z,
                Vec3.UNIT_X.negate(), Vec3.UNIT_Y.negate(), Vec3.UNIT_Z.negate(),
                new Vec3(1f, 1f, 1f).normalized(),
                new Vec3(-1f, -0.5f, 0.3f).normalized()
        };
        for (Vec3 d : dirs) {
            float[] uv = Environment3D.octahedralEncode(d);
            assertTrue(uv[0] >= 0f && uv[0] <= 1f && uv[1] >= 0f && uv[1] <= 1f);
            Vec3 decoded = Environment3D.octahedralDecode(uv[0], uv[1]);
            assertTrue(d.dot(decoded) > 0.9999f, "Octahedral round-trip failed for " + d + " -> " + decoded);
        }

        // Verify atlas sub-rectangles fit strictly within 256 x 128.
        for (int level = 0; level <= 4; level++) {
            Environment3D.AtlasRect r = Environment3D.atlasMipRect(level);
            assertTrue(r.x() >= 0 && r.y() >= 0);
            assertTrue(r.x() + r.width() <= Environment3D.ATLAS_WIDTH);
            assertTrue(r.y() + r.height() <= Environment3D.ATLAS_HEIGHT);
        }

        Environment3D studio = Environment3D.studio();
        Environment3D neutral = Environment3D.neutral();
        assertEquals(Environment3D.Kind.STUDIO, studio.kind());
        assertEquals(Environment3D.Kind.NEUTRAL, neutral.kind());
        assertEquals(131_072, studio.octahedralAtlas().byteSize());
        assertEquals(131_072, neutral.octahedralAtlas().byteSize());

        // Build a synthetic equirectangular panorama (bright blue sky, green ground).
        int ew = 32, eh = 16;
        try (PixelBuffer pano = PixelBuffer.allocateHeap(ew, eh, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            MemorySegment seg = pano.segment();
            for (int y = 0; y < eh; y++) {
                boolean top = y < eh / 2;
                for (int x = 0; x < ew; x++) {
                    long o = pano.rowOffset(y) + x * 4L;
                    seg.set(ValueLayout.JAVA_BYTE, o, (byte) 0);
                    seg.set(ValueLayout.JAVA_BYTE, o + 1, (byte) (top ? 80 : 220));
                    seg.set(ValueLayout.JAVA_BYTE, o + 2, (byte) (top ? 255 : 40));
                    seg.set(ValueLayout.JAVA_BYTE, o + 3, (byte) 255);
                }
            }
            Environment3D custom = Environment3D.fromEquirectangular(pano);
            assertEquals(Environment3D.Kind.CUSTOM, custom.kind());
            assertEquals(131_072, custom.octahedralAtlas().byteSize());
            Vec3 sky = custom.sampleDiffuseIrradiance(Vec3.UNIT_Y);
            Vec3 gnd = custom.sampleDiffuseIrradiance(Vec3.UNIT_Y.negate());
            assertTrue(Float.isFinite(sky.x()) && Float.isFinite(sky.y()) && Float.isFinite(sky.z()));
            assertTrue(sky.z() > sky.y(), "Blue sky irradiance should have B > G");
            assertTrue(gnd.y() > gnd.z(), "Green ground irradiance should have G > B");

            // Check backdrop rendering modes produce opaque valid pixels.
            Camera3D cam = new PerspectiveCamera(new Vec3(0f, 0f, 3f), Vec3.ZERO, Vec3.UNIT_Y,
                    (float) Math.toRadians(60), 0.1f, 20f);
            LightRig3D envRig = LightRig3D.builder()
                    .environment(custom.withBackdrop(EnvironmentBackdrop.ENVIRONMENT_MAP))
                    .build();
            int[] envBg = new Software3DRasterizer(1).render(new Scene3D(cam, envRig, Color.BLACK, List.of()), 32, 32);
            assertEquals(255, envBg[0] & 0xff);
            assertTrue(blueLin(envBg[0]) > greenLin(envBg[0]), "Upper backdrop should sample blue sky");

            LightRig3D gradRig = LightRig3D.builder()
                    .environment(custom.withBackdrop(EnvironmentBackdrop.GRADIENT_SKY))
                    .build();
            int[] gradBg = new Software3DRasterizer(1).render(new Scene3D(cam, gradRig, Color.BLACK, List.of()), 32, 32);
            assertTrue(blueLin(gradBg[0]) > greenLin(gradBg[0]), "Upper gradient sky should be blue-tinted");
            assertTrue(greenLin(gradBg[31 * 32]) > blueLin(gradBg[31 * 32]), "Lower gradient ground should be green-tinted");
        }
    }

    /// Verifies {@link Fog3D#LINEAR} and {@link Fog3D#EXPONENTIAL} blend distant geometry toward fog color.
    @Test
    void fogBlendsDistantGeometry() {
        Color fogColor = Color.srgb(0.2f, 0.4f, 0.8f);
        Fog3D linear = Fog3D.linear(fogColor, 2f, 10f);
        assertEquals(0f, linear.factor(1f), 1e-6f);
        assertEquals(0.5f, linear.factor(6f), 1e-6f);
        assertEquals(1f, linear.factor(12f), 1e-6f);

        Fog3D exp = Fog3D.exponential(fogColor, 0.25f);
        assertEquals(0f, exp.factor(0f), 1e-6f);
        assertTrue(exp.factor(4f) > 0.6f && exp.factor(4f) < 0.7f);

        Camera3D cam = new OrthographicCamera(new Vec3(0f, 0f, 12f), Vec3.ZERO, Vec3.UNIT_Y, 1.5f, 0.1f, 30f);
        Material3D white = PBRMaterial3D.dielectric(Color.WHITE, 0.9f).toMaterial3D();
        Node3D nearQuad = Node3D.of("near", tangentQuad(0.4f), white, Mat4.translation(-0.6f, 0f, 10f)); // dist 2
        Node3D farQuad = Node3D.of("far", tangentQuad(0.4f), white, Mat4.translation(0.6f, 0f, 0f));    // dist 12

        LightRig3D rig = LightRig3D.builder()
                .hemisphere(HemisphereLight3D.NONE)
                .addLight(new DirectionalLight3D(Vec3.UNIT_Z, Color.WHITE, 3.0f, false))
                .fog(linear)
                .toneMapping(ToneMapping3D.NONE)
                .build();

        int w = 64, h = 64;
        int[] pixels = new Software3DRasterizer(1).render(
                new Scene3D(cam, rig, Color.BLACK, List.of(nearQuad, farQuad)), w, h);

        int nearPx = pixels[32 * w + 19];
        int farPx = pixels[32 * w + 45];
        assertTrue(redLin(nearPx) > redLin(farPx) + 0.5f,
                "Near geometry should remain bright white while distant geometry blends strongly toward blue fog");
        assertTrue(blueLin(farPx) > redLin(farPx) * 2.0f,
                "Far geometry at fog factor 1.0 should match blue fog tint");
    }

    /// Verifies {@link LightRig3D#withSceneLights(Group3D)} resolves transformed {@link LightNode3D} descendants.
    @Test
    void lightRigCollectsSceneGraphLightNodes() {
        Transform3D rot180Y = new Transform3D(new Vec3(0f, 2f, -3f), Quat.fromAxisAngle(Vec3.UNIT_Y, (float) Math.PI), Vec3.ONE);
        LightNode3D dirNode = LightNode3D.directional("sun", Color.WHITE, 2.5f, rot180Y);
        LightNode3D ptNode = LightNode3D.point("lamp", Color.srgb(1f, 0.5f, 0f), 4.0f, 8.0f, Transform3D.ofTranslation(new Vec3(1f, 2f, 3f)));
        Group3D root = Group3D.of("root", List.of(
                Group3D.of("pivot", Transform3D.ofTranslation(new Vec3(10f, 0f, 0f)), List.of(ptNode)),
                dirNode));

        LightRig3D resolved = LightRig3D.builder().build().withSceneLights(root);
        assertEquals(2, resolved.punctualLights().size());
        assertInstanceOf(PointLight3D.class, resolved.punctualLights().get(0));
        assertInstanceOf(DirectionalLight3D.class, resolved.punctualLights().get(1));

        PointLight3D pt = (PointLight3D) resolved.punctualLights().get(0);
        assertEquals(11f, pt.position().x(), 1e-4f);
        assertEquals(2f, pt.position().y(), 1e-4f);
        assertEquals(3f, pt.position().z(), 1e-4f);

        DirectionalLight3D dir = (DirectionalLight3D) resolved.punctualLights().get(1);
        // Local +Z rotated 180° around Y yields world -Z (vector toward light).
        assertEquals(-1f, dir.direction().z(), 1e-4f);
    }

    /// Round-trips an HDR equirectangular panorama through the Radiance HDR codec directly into
    /// {@link Environment3D#fromEquirectangular(PixelBuffer)} and verifies directional HDR contrast.
    @Test
    void environmentLoadsRadianceHDRPanorama() {
        int ew = 32, eh = 16;
        byte[] hdrBytes;
        ImageCodecRegistry codecs = ImageCodecRegistry.createDefault();
        try (PixelBuffer src = PixelBuffer.allocateHeap(
                ew, eh, PixelFormat.RGBA16_FLOAT, AlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB)) {
            MemorySegment seg = src.segment();
            for (int y = 0; y < eh; y++) {
                long row = src.rowOffset(y);
                boolean upper = y < eh / 2;
                for (int x = 0; x < ew; x++) {
                    // Bright HDR sun/softbox patch (20.0f) in the upper hemisphere vs dim lower ground.
                    boolean sunPatch = y >= 2 && y <= 4 && x >= 14 && x <= 17;
                    float r = sunPatch ? 20.0f : (upper ? 0.4f : 0.05f);
                    float g = sunPatch ? 18.0f : (upper ? 0.6f : 0.10f);
                    float b = sunPatch ? 14.0f : (upper ? 1.0f : 0.05f);
                    long off = row + x * 8L;
                    seg.set(ValueLayout.JAVA_SHORT_UNALIGNED, off, Float.floatToFloat16(r));
                    seg.set(ValueLayout.JAVA_SHORT_UNALIGNED, off + 2, Float.floatToFloat16(g));
                    seg.set(ValueLayout.JAVA_SHORT_UNALIGNED, off + 4, Float.floatToFloat16(b));
                    seg.set(ValueLayout.JAVA_SHORT_UNALIGNED, off + 6, Float.floatToFloat16(1.0f));
                }
            }
            hdrBytes = codecs.encodeToBytes(ImageFormat.HDR, src, EncodeOptions.defaults());
        }

        assertEquals(ImageFormat.HDR, codecs.probe(hdrBytes));
        try (PixelBuffer decoded = codecs.decode(hdrBytes)) {
            assertEquals(PixelFormat.RGBA16_FLOAT, decoded.pixelFormat());
            assertEquals(ColorSpace.EXTENDED_LINEAR_SRGB, decoded.colorSpace());

            Environment3D env = Environment3D.fromEquirectangular(decoded);
            assertEquals(Environment3D.Kind.CUSTOM, env.kind());
            Vec3 sky = env.sampleDiffuseIrradiance(Vec3.UNIT_Y);
            Vec3 ground = env.sampleDiffuseIrradiance(Vec3.UNIT_Y.negate());
            assertTrue(Float.isFinite(sky.x()) && Float.isFinite(sky.y()) && Float.isFinite(sky.z()));
            assertTrue(Float.isFinite(ground.x()) && Float.isFinite(ground.y()) && Float.isFinite(ground.z()));
            float skyLuma = 0.2126f * sky.x() + 0.7152f * sky.y() + 0.0722f * sky.z();
            float groundLuma = 0.2126f * ground.x() + 0.7152f * ground.y() + 0.0722f * ground.z();
            assertTrue(skyLuma > groundLuma * 2.0f,
                    "HDR sky irradiance (" + skyLuma + ") should greatly exceed dim ground irradiance (" + groundLuma + ")");
        }
    }
}
