package org.glavo.oruto.scene3d.tests;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.DirectionalLight3D;
import org.glavo.oruto.scene3d.Environment3D;
import org.glavo.oruto.scene3d.GPU3DSceneRenderer;
import org.glavo.oruto.scene3d.HemisphereLight3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.ToneMapping3D;
import org.glavo.oruto.scene3d.gltf.GLTF2Asset;
import org.glavo.oruto.scene3d.gltf.GLTF2LoadOptions;
import org.glavo.oruto.scene3d.gltf.GLTF2Loader;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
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

/// Gated live GPU parity test comparing {@link Software3DRasterizer} against {@link GPU3DSceneRenderer}
/// on a metallic-roughness glTF 2.0 {@code .glb} fixture under {@link Environment3D#studio()},
/// directional key lighting, and {@link ToneMapping3D#NEUTRAL_KHR}.
@NotNullByDefault
class SoftwareVsGPUPBRParityTest {
    /// Image dimension used for parity comparison.
    private static final int IMAGE_SIZE = 128;

    /// Builds a valid GLB v2 binary containing a dielectric sphere and a metallic sphere.
    private static byte[] buildTwoSphereGLB() {
        Mesh3D sphere = Primitives3D.uvSphere(0.75f, 24, 16);
        int vCount = sphere.vertexCount();
        int iCount = sphere.indexCount();

        ByteArrayOutputStream bin = new ByteArrayOutputStream();
        int posOff = align4(bin);
        ByteBuffer posBuf = ByteBuffer.allocate(vCount * 12).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < vCount; i++) {
            int o = i * Mesh3D.FLOATS_PER_VERTEX;
            posBuf.putFloat(sphere.vertexFloat(o))
                    .putFloat(sphere.vertexFloat(o + 1))
                    .putFloat(sphere.vertexFloat(o + 2));
        }
        bin.writeBytes(posBuf.array());

        int normOff = align4(bin);
        ByteBuffer normBuf = ByteBuffer.allocate(vCount * 12).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < vCount; i++) {
            int o = i * Mesh3D.FLOATS_PER_VERTEX;
            normBuf.putFloat(sphere.vertexFloat(o + 4))
                    .putFloat(sphere.vertexFloat(o + 5))
                    .putFloat(sphere.vertexFloat(o + 6));
        }
        bin.writeBytes(normBuf.array());

        int uvOff = align4(bin);
        ByteBuffer uvBuf = ByteBuffer.allocate(vCount * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < vCount; i++) {
            int o = i * Mesh3D.FLOATS_PER_VERTEX;
            uvBuf.putFloat(sphere.vertexFloat(o + 8))
                    .putFloat(sphere.vertexFloat(o + 9));
        }
        bin.writeBytes(uvBuf.array());

        int idxOff = align4(bin);
        ByteBuffer idxBuf = ByteBuffer.allocate(iCount * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < iCount; i++) {
            idxBuf.putInt(sphere.indexAt(i));
        }
        bin.writeBytes(idxBuf.array());

        byte[] binBytes = bin.toByteArray();
        String json = """
                {
                  "asset": { "version": "2.0" },
                  "scene": 0,
                  "buffers": [{ "byteLength": %d }],
                  "bufferViews": [
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d }
                  ],
                  "accessors": [
                    { "bufferView": 0, "componentType": 5126, "count": %d, "type": "VEC3" },
                    { "bufferView": 1, "componentType": 5126, "count": %d, "type": "VEC3" },
                    { "bufferView": 2, "componentType": 5126, "count": %d, "type": "VEC2" },
                    { "bufferView": 3, "componentType": 5125, "count": %d, "type": "SCALAR" }
                  ],
                  "materials": [
                    {
                      "name": "DielectricRed",
                      "pbrMetallicRoughness": {
                        "baseColorFactor": [0.85, 0.25, 0.20, 1.0],
                        "metallicFactor": 0.0,
                        "roughnessFactor": 0.45
                      }
                    },
                    {
                      "name": "MetallicGold",
                      "pbrMetallicRoughness": {
                        "baseColorFactor": [0.95, 0.78, 0.35, 1.0],
                        "metallicFactor": 1.0,
                        "roughnessFactor": 0.25
                      }
                    }
                  ],
                  "meshes": [
                    { "primitives": [{ "attributes": { "POSITION": 0, "NORMAL": 1, "TEXCOORD_0": 2 }, "indices": 3, "material": 0 }] },
                    { "primitives": [{ "attributes": { "POSITION": 0, "NORMAL": 1, "TEXCOORD_0": 2 }, "indices": 3, "material": 1 }] }
                  ],
                  "nodes": [
                    { "name": "DielectricSphere", "mesh": 0, "translation": [-1.05, 0.0, 0.0] },
                    { "name": "MetallicSphere", "mesh": 1, "translation": [1.05, 0.0, 0.0] }
                  ],
                  "scenes": [{ "name": "ParityScene", "nodes": [0, 1] }]
                }
                """.formatted(
                binBytes.length,
                posOff, vCount * 12,
                normOff, vCount * 12,
                uvOff, vCount * 8,
                idxOff, iCount * 4,
                vCount, vCount, vCount, iCount
        );

        byte[] rawJson = json.getBytes(StandardCharsets.UTF_8);
        int paddedJsonLen = (rawJson.length + 3) & ~3;
        int paddedBinLen = (binBytes.length + 3) & ~3;
        int totalLen = 12 + 8 + paddedJsonLen + 8 + paddedBinLen;

        ByteBuffer bb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0x46546C67);
        bb.putInt(2);
        bb.putInt(totalLen);
        bb.putInt(paddedJsonLen);
        bb.putInt(0x4E4F534A);
        bb.put(rawJson);
        for (int i = rawJson.length; i < paddedJsonLen; i++) {
            bb.put((byte) ' ');
        }
        bb.putInt(paddedBinLen);
        bb.putInt(0x004E4942);
        bb.put(binBytes);
        for (int i = binBytes.length; i < paddedBinLen; i++) {
            bb.put((byte) 0);
        }
        return bb.array();
    }

    /// Pads output stream to a 4-byte boundary.
    private static int align4(ByteArrayOutputStream out) {
        while ((out.size() & 3) != 0) {
            out.write(0);
        }
        return out.size();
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
                System.err.println("SoftwareVsGPUPBRParityTest: skipping backend '" + provider.id() + "': " + ex);
            }
        }
        return null;
    }

    /// Compares software and programmable-GPU PBR renders of a metallic-roughness glTF fixture.
    @Test
    void softwareAndGPUPBRMatchWithinTolerance() throws Exception {
        @Nullable GPUDevice device = openProgrammableReadbackDevice();
        Assumptions.assumeTrue(device != null, "No headless programmable GPU backend with readback available");
        try (device) {
            GPUReadbackCapability readback = device.queryCapability(GPUReadbackCapability.class);
            Assumptions.assumeTrue(readback != null, "GPU readback unavailable");

            byte[] glb = buildTwoSphereGLB();
            GLTF2Asset asset = GLTF2Loader.loadGLB(new ByteArrayInputStream(glb), GLTF2LoadOptions.DEFAULT);

            LightRig3D lights = LightRig3D.builder()
                    .addLight(new DirectionalLight3D(new Vec3(0.55f, 0.72f, 0.42f), Color.WHITE, 2.2f, true))
                    .hemisphere(LightRig3D.STUDIO_DEFAULT.hemisphere())
                    .environment(Environment3D.studio())
                    .toneMapping(ToneMapping3D.NEUTRAL_KHR)
                    .build();
            PerspectiveCamera cam = new PerspectiveCamera(
                    new Vec3(0f, 0.35f, 4.6f), Vec3.ZERO, Vec3.UNIT_Y,
                    (float) Math.toRadians(38.0), 0.1f, 50f);
            Scene3D scene = Scene3D.ofGraph(cam, lights, Color.BLACK, asset.defaultScene());

            int[] swPixels = new Software3DRasterizer(1).render(scene, IMAGE_SIZE, IMAGE_SIZE);

            GPUTexture color = device.createTexture(new GPUTextureDescriptor(
                    IMAGE_SIZE, IMAGE_SIZE, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "PBRParityColor"));
            GPUTexture depth = device.createTexture(new GPUTextureDescriptor(
                    IMAGE_SIZE, IMAGE_SIZE, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask(),
                    "PBRParityDepth"));

            int stride = IMAGE_SIZE * 4;
            try (color; depth; var renderer = new GPU3DSceneRenderer(device); var arena = Arena.ofConfined()) {
                try (var encoder = device.beginFrame()) {
                    renderer.render(scene, encoder, color, depth);
                    device.submit(encoder);
                }
                MemorySegment readbackBuf = arena.allocate((long) stride * IMAGE_SIZE, 4);
                readback.readback(color, readbackBuf, stride);

                double absErrSum = 0.0;
                int swCoverage = 0;
                int gpuCoverage = 0;
                int intersection = 0;
                int totalPixels = IMAGE_SIZE * IMAGE_SIZE;

                for (int i = 0; i < totalPixels; i++) {
                    int sw = swPixels[i];
                    int swR = (sw >>> 24) & 0xFF;
                    int swG = (sw >>> 16) & 0xFF;
                    int swB = (sw >>> 8) & 0xFF;

                    long off = (long) i * 4L;
                    int rawR = Byte.toUnsignedInt(readbackBuf.get(ValueLayout.JAVA_BYTE, off));
                    int rawG = Byte.toUnsignedInt(readbackBuf.get(ValueLayout.JAVA_BYTE, off + 1));
                    int rawB = Byte.toUnsignedInt(readbackBuf.get(ValueLayout.JAVA_BYTE, off + 2));

                    // Oruto3DShaders.FS_PBR outputs linear RGBA; convert to sRGB8 to match Software3DRasterizer.
                    int gpuR = Color.linearToSRGB8(rawR / 255f);
                    int gpuG = Color.linearToSRGB8(rawG / 255f);
                    int gpuB = Color.linearToSRGB8(rawB / 255f);

                    absErrSum += Math.abs(swR - gpuR) + Math.abs(swG - gpuG) + Math.abs(swB - gpuB);

                    boolean swLit = swR > 5 || swG > 5 || swB > 5;
                    boolean gpuLit = gpuR > 5 || gpuG > 5 || gpuB > 5;
                    if (swLit) swCoverage++;
                    if (gpuLit) gpuCoverage++;
                    if (swLit && gpuLit) intersection++;
                }

                double meanChannelErr = absErrSum / (totalPixels * 3.0);
                double union = swCoverage + gpuCoverage - intersection;
                double iou = union > 0 ? intersection / union : 1.0;

                System.out.printf(
                        "SoftwareVsGPUPBRParityTest: backend=%s adapter=%s compute=%s passes=%s "
                                + "meanChannelErr=%.2f/255 silhouetteIoU=%.4f swCov=%d gpuCov=%d%n",
                        device.capabilities().backendKind(),
                        device.capabilities().adapterName(),
                        device.capabilities().supportsCompute(),
                        renderer.lastRenderGraphStats().passNames(),
                        meanChannelErr, iou, swCoverage, gpuCoverage);

                assertTrue(swCoverage > 500, "Software render must cover the two spheres");
                assertTrue(gpuCoverage > 500, "GPU render must cover the two spheres");
                assertTrue(iou > 0.90, "Silhouette IoU too low: " + iou);
                assertTrue(meanChannelErr < 18.0,
                        "Mean per-channel error exceeded 18/255: " + meanChannelErr);
            }
        }
    }
}
