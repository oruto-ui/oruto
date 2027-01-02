package org.glavo.oruto.scene3d.tests;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene3d.CameraNode3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.LightNode3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.Object3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Scene3DFlattener;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.Texture3D;
import org.glavo.oruto.scene3d.animation.AnimationChannel3D;
import org.glavo.oruto.scene3d.animation.AnimationClip3D;
import org.glavo.oruto.scene3d.animation.AnimationInterpolation;
import org.glavo.oruto.scene3d.animation.AnimationLoopMode;
import org.glavo.oruto.scene3d.animation.AnimationMixer3D;
import org.glavo.oruto.scene3d.animation.AnimationProperty;
import org.glavo.oruto.scene3d.gltf.GLTF2Asset;
import org.glavo.oruto.scene3d.gltf.GLTF2Exception;
import org.glavo.oruto.scene3d.gltf.GLTF2LoadOptions;
import org.glavo.oruto.scene3d.gltf.GLTF2Loader;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.spi.gpu.GPUAddressMode;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Functional fixture tests for {@link GLTF2Loader} covering GLB v2, glTF 2.0 JSON, interleaved and sparse accessors,
/// embedded PNG textures, PBR materials, extensions, cameras, lights, hierarchies, animations, skinning, and rendering.
@NotNullByDefault
class GLTF2LoaderTest {
    /// Encodes a solid 2x2 RGBA8 PNG image using the registered {@code oruto-image-png} codec.
    private static byte[] encodeTestPNG(int r, int g, int b, int a) {
        try (PixelBuffer buf = PixelBuffer.allocateHeap(2, 2, PixelFormat.RGBA8_UNORM,
                AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            MemorySegment seg = buf.segment();
            for (int i = 0; i < 4; i++) {
                long off = i * 4L;
                seg.set(ValueLayout.JAVA_BYTE, off, (byte) r);
                seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) g);
                seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) b);
                seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) a);
            }
            return ImageCodecRegistry.createDefault().encodeToBytes(ImageFormat.PNG, buf, EncodeOptions.defaults());
        }
    }

    /// Packs a valid GLB v2 binary container from UTF-8 JSON and optional binary payload bytes.
    private static byte[] buildGLB(String json, byte[] binData) {
        byte[] rawJson = json.getBytes(StandardCharsets.UTF_8);
        int paddedJsonLen = (rawJson.length + 3) & ~3;
        int paddedBinLen = (binData.length + 3) & ~3;
        int totalLen = 12 + 8 + paddedJsonLen + (binData.length > 0 ? 8 + paddedBinLen : 0);

        ByteBuffer bb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0x46546C67); // magic "glTF"
        bb.putInt(2);          // version 2
        bb.putInt(totalLen);

        bb.putInt(paddedJsonLen);
        bb.putInt(0x4E4F534A); // chunk "JSON"
        bb.put(rawJson);
        for (int i = rawJson.length; i < paddedJsonLen; i++) {
            bb.put((byte) ' ');
        }

        if (binData.length > 0) {
            bb.putInt(paddedBinLen);
            bb.putInt(0x004E4942); // chunk "BIN\0"
            bb.put(binData);
            for (int i = binData.length; i < paddedBinLen; i++) {
                bb.put((byte) 0);
            }
        }
        return bb.array();
    }

    /// Pads a {@link ByteArrayOutputStream} to a 4-byte boundary and returns the padded start offset of new content.
    private static int align4(ByteArrayOutputStream out) {
        while ((out.size() & 3) != 0) {
            out.write(0);
        }
        return out.size();
    }

    /// Writes little-endian floats into {@code out}.
    private static void writeFloatsLE(ByteArrayOutputStream out, float... values) {
        ByteBuffer bb = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float v : values) {
            bb.putFloat(v);
        }
        out.writeBytes(bb.array());
    }

    /// Writes little-endian unsigned shorts into {@code out}.
    private static void writeUShortsLE(ByteArrayOutputStream out, int... values) {
        ByteBuffer bb = ByteBuffer.allocate(values.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int v : values) {
            bb.putShort((short) v);
        }
        out.writeBytes(bb.array());
    }

    /// Tests loading a rich GLB v2 fixture with interleaved attributes, sparse override, embedded PNG textures,
    /// tangent generation, hierarchy transforms, lights, cameras, materials, and software rasterization.
    @Test
    void loadsFullGLBWithInterleavedSparseTexturesMaterialsLightsAndCameras() throws Exception {
        byte[] albedoPNG = encodeTestPNG(220, 40, 20, 255);
        byte[] normalPNG = encodeTestPNG(128, 128, 255, 255);

        // Interleaved vertex buffer: 4 vertices, stride 36 bytes:
        // offset 0:  POSITION (VEC3 float, 12 bytes)
        // offset 12: NORMAL   (VEC3 float, 12 bytes)
        // offset 24: TEXCOORD_0 (VEC2 float, 8 bytes)
        // offset 32: COLOR_0 (VEC4 ubyte normalized, 4 bytes)
        ByteArrayOutputStream bin = new ByteArrayOutputStream();
        int vboOffset = align4(bin);
        ByteBuffer vbo = ByteBuffer.allocate(4 * 36).order(ByteOrder.LITTLE_ENDIAN);
        float[][] pos = {
                {-1f, -1f, 0f}, {1f, -1f, 0f}, {1f, 1f, 0f}, {-1f, 1f, 0f}
        };
        float[][] uv = {
                {0f, 0f}, {1f, 0f}, {1f, 1f}, {0f, 1f}
        };
        for (int i = 0; i < 4; i++) {
            vbo.putFloat(pos[i][0]).putFloat(pos[i][1]).putFloat(pos[i][2]);
            vbo.putFloat(0f).putFloat(0f).putFloat(1f);
            vbo.putFloat(uv[i][0]).putFloat(uv[i][1]);
            vbo.put((byte) 255).put((byte) 128).put((byte) 0).put((byte) 255);
        }
        bin.writeBytes(vbo.array());
        int vboLen = vbo.capacity();

        // Indices (6 uint16 = 12 bytes)
        int iboOffset = align4(bin);
        writeUShortsLE(bin, 0, 1, 2, 0, 2, 3);
        int iboLen = 12;

        // Sparse override: move vertex 2 position from (1, 1, 0) to (1, 2.5, 0)
        int sparseIdxOffset = align4(bin);
        writeUShortsLE(bin, 2);
        int sparseIdxLen = 2;

        int sparseValOffset = align4(bin);
        writeFloatsLE(bin, 1f, 2.5f, 0f);
        int sparseValLen = 12;

        // Embedded PNGs
        int albedoImgOffset = align4(bin);
        bin.writeBytes(albedoPNG);
        int albedoImgLen = albedoPNG.length;

        int normalImgOffset = align4(bin);
        bin.writeBytes(normalPNG);
        int normalImgLen = normalPNG.length;

        byte[] binBytes = bin.toByteArray();

        String json = """
                {
                  "asset": { "version": "2.0" },
                  "scene": 0,
                  "extensions": {
                    "KHR_lights_punctual": {
                      "lights": [
                        { "type": "directional", "color": [1.0, 0.9, 0.8], "intensity": 3.5 },
                        { "type": "point", "color": [0.2, 0.5, 1.0], "intensity": 10.0, "range": 15.0 },
                        { "type": "spot", "color": [1.0, 1.0, 1.0], "intensity": 8.0, "range": 20.0,
                          "spot": { "innerConeAngle": 0.2, "outerConeAngle": 0.6 } }
                      ]
                    }
                  },
                  "cameras": [
                    { "type": "perspective", "perspective": { "yfov": 0.8, "znear": 0.1, "zfar": 100.0 } },
                    { "type": "orthographic", "orthographic": { "ymag": 4.0, "znear": 0.2, "zfar": 50.0 } }
                  ],
                  "buffers": [{ "byteLength": %d }],
                  "bufferViews": [
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d, "byteStride": 36 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d },
                    { "buffer": 0, "byteOffset": %d, "byteLength": %d }
                  ],
                  "accessors": [
                    {
                      "bufferView": 0, "byteOffset": 0, "componentType": 5126, "count": 4, "type": "VEC3",
                      "sparse": {
                        "count": 1,
                        "indices": { "bufferView": 2, "byteOffset": 0, "componentType": 5123 },
                        "values": { "bufferView": 3, "byteOffset": 0 }
                      }
                    },
                    { "bufferView": 0, "byteOffset": 12, "componentType": 5126, "count": 4, "type": "VEC3" },
                    { "bufferView": 0, "byteOffset": 24, "componentType": 5126, "count": 4, "type": "VEC2" },
                    { "bufferView": 0, "byteOffset": 32, "componentType": 5121, "normalized": true, "count": 4, "type": "VEC4" },
                    { "bufferView": 1, "byteOffset": 0, "componentType": 5123, "count": 6, "type": "SCALAR" }
                  ],
                  "images": [
                    { "bufferView": 4, "mimeType": "image/png" },
                    { "bufferView": 5, "mimeType": "image/png" }
                  ],
                  "samplers": [
                    { "magFilter": 9728, "minFilter": 9728, "wrapS": 33071, "wrapT": 33648 },
                    { "magFilter": 9729, "minFilter": 9987, "wrapS": 10497, "wrapT": 10497 }
                  ],
                  "textures": [
                    { "source": 0, "sampler": 0 },
                    { "source": 1, "sampler": 1 }
                  ],
                  "materials": [
                    {
                      "pbrMetallicRoughness": {
                        "baseColorFactor": [0.8, 0.4, 0.2, 0.9],
                        "metallicFactor": 0.25,
                        "roughnessFactor": 0.65,
                        "baseColorTexture": {
                          "index": 0,
                          "extensions": {
                            "KHR_texture_transform": { "offset": [0.1, 0.2], "scale": [2.0, 3.0], "rotation": 0.5 }
                          }
                        }
                      },
                      "normalTexture": { "index": 1, "scale": 1.5 },
                      "alphaMode": "MASK",
                      "alphaCutoff": 0.42,
                      "doubleSided": true
                    },
                    {
                      "pbrMetallicRoughness": { "baseColorFactor": [0.1, 0.9, 0.2, 0.5] },
                      "alphaMode": "BLEND",
                      "extensions": { "KHR_materials_unlit": {} }
                    }
                  ],
                  "meshes": [
                    {
                      "primitives": [
                        {
                          "attributes": { "POSITION": 0, "NORMAL": 1, "TEXCOORD_0": 2, "COLOR_0": 3 },
                          "indices": 4,
                          "material": 0
                        },
                        {
                          "attributes": { "POSITION": 0 },
                          "indices": 4,
                          "material": 1
                        }
                      ]
                    }
                  ],
                  "nodes": [
                    {
                      "name": "RootArm",
                      "matrix": [1,0,0,0, 0,1,0,0, 0,0,1,0, 5,2,-3,1],
                      "children": [1, 2, 3, 4, 5, 6]
                    },
                    { "name": "HeroMesh", "mesh": 0, "translation": [0, 1, 0] },
                    { "name": "SunLight", "extensions": { "KHR_lights_punctual": { "light": 0 } } },
                    { "name": "FillPoint", "extensions": { "KHR_lights_punctual": { "light": 1 } } },
                    { "name": "KeySpot", "extensions": { "KHR_lights_punctual": { "light": 2 } } },
                    { "name": "PerspCam", "camera": 0, "translation": [0, 0, 10] },
                    { "name": "OrthoCam", "camera": 1 }
                  ],
                  "scenes": [{ "name": "MainScene", "nodes": [0] }]
                }
                """.formatted(
                binBytes.length,
                vboOffset, vboLen,
                iboOffset, iboLen,
                sparseIdxOffset, sparseIdxLen,
                sparseValOffset, sparseValLen,
                albedoImgOffset, albedoImgLen,
                normalImgOffset, normalImgLen
        );

        byte[] glb = buildGLB(json, binBytes);
        GLTF2Asset asset = GLTF2Loader.loadGLB(new ByteArrayInputStream(glb), GLTF2LoadOptions.DEFAULT);

        assertEquals("MainScene", asset.defaultScene().id());
        assertEquals(1, asset.scenes().size());
        assertEquals(3, asset.lights().size());
        assertEquals(2, asset.cameras().size());

        // Check multi-primitive mesh wrapped in Group3D under RootArm.
        Object3D heroObj = asset.nodesByName().get("HeroMesh");
        assertInstanceOf(Group3D.class, heroObj);
        Group3D heroGroup = (Group3D) heroObj;
        assertEquals(2, heroGroup.children().size());

        MeshNode3D prim0 = (MeshNode3D) heroGroup.children().get(0);
        assertEquals("HeroMesh#prim0", prim0.id());
        assertEquals(4, prim0.mesh().vertexCount());
        assertEquals(6, prim0.mesh().indexCount());
        // Sparse override moved vertex 2 Y to 2.5
        assertEquals(2.5f, prim0.mesh().bounds().max().y(), 1e-5f);
        // Normalized UNSIGNED_BYTE COLOR_0 (255, 128, 0, 255)
        int v0Off = 0;
        assertEquals(1f, prim0.mesh().vertexFloat(v0Off + 12), 1e-4f);
        assertEquals(128f / 255f, prim0.mesh().vertexFloat(v0Off + 13), 1e-4f);
        assertEquals(0f, prim0.mesh().vertexFloat(v0Off + 14), 1e-4f);
        assertEquals(1f, prim0.mesh().vertexFloat(v0Off + 15), 1e-4f);
        // Normal texture without TANGENT must synthesize tangents automatically.
        assertTrue(prim0.mesh().hasTangents());

        Material3D mat0 = prim0.material();
        assertTrue(mat0.lit());
        assertEquals(Material3D.AlphaMode.MASK, mat0.alphaMode());
        assertEquals(0.42f, mat0.alphaCutoff(), 1e-5f);
        assertEquals(GPUCullMode.NONE, mat0.cullMode());
        assertEquals(0.25f, mat0.metallic(), 1e-5f);
        assertEquals(0.65f, mat0.roughness(), 1e-5f);
        assertEquals(1.5f, mat0.normalScale(), 1e-5f);
        assertEquals(ColorSpace.LINEAR_SRGB, mat0.baseColor().space());
        assertEquals(0.1f, mat0.uvOffsetX(), 1e-5f);
        assertEquals(0.2f, mat0.uvOffsetY(), 1e-5f);
        assertEquals(2.0f, mat0.uvScaleX(), 1e-5f);
        assertEquals(3.0f, mat0.uvScaleY(), 1e-5f);
        assertEquals(0.5f, mat0.uvRotation(), 1e-5f);

        Texture3D albedoTex = assertDoesNotThrow(() -> {
            assertNotNull(mat0.albedoTexture());
            return mat0.albedoTexture();
        });
        assertTrue(albedoTex.srgb());
        assertEquals(2, albedoTex.width());
        assertEquals(2, albedoTex.height());
        assertEquals(GPUFilterMode.NEAREST, albedoTex.samplerDescriptor().magFilter());
        assertEquals(GPUAddressMode.CLAMP_TO_EDGE, albedoTex.samplerDescriptor().addressU());
        assertEquals(GPUAddressMode.MIRRORED_REPEAT, albedoTex.samplerDescriptor().addressV());
        byte[] albedoBytes = albedoTex.copyRGBA8Pixels();
        assertEquals(220, albedoBytes[0] & 0xFF);
        assertEquals(40, albedoBytes[1] & 0xFF);
        assertEquals(20, albedoBytes[2] & 0xFF);
        assertEquals(255, albedoBytes[3] & 0xFF);

        Texture3D normalTex = mat0.normalTexture();
        assertNotNull(normalTex);
        assertFalse(normalTex.srgb());
        assertEquals(GPUFilterMode.LINEAR, normalTex.samplerDescriptor().magFilter());
        assertEquals(GPUAddressMode.REPEAT, normalTex.samplerDescriptor().addressU());

        // Primitive 1 omits NORMAL -> flat normals split vertices (6 vertices for 2 triangles) + unlit BLEND.
        MeshNode3D prim1 = (MeshNode3D) heroGroup.children().get(1);
        assertEquals(6, prim1.mesh().vertexCount());
        assertFalse(prim1.material().lit());
        assertEquals(Material3D.AlphaMode.BLEND, prim1.material().alphaMode());
        assertTrue(prim1.material().transparent());

        // Verify inherited world transform from column-major matrix (5, 2, -3) + child translation (0, 1, 0) = (5, 3, -3).
        Scene3D renderScene = Scene3D.ofGraph(
                new PerspectiveCamera(new Vec3(5f, 3f, 5f), new Vec3(5f, 3f, -3f), Vec3.UNIT_Y, 0.8f, 0.1f, 50f),
                LightRig3D.STUDIO_DEFAULT, Color.BLACK, asset.defaultScene());
        Scene3DFlattener flattener = new Scene3DFlattener();
        int draws = flattener.flatten(renderScene, null);
        assertEquals(2, draws);
        Vec3 worldOrigin = flattener.drawAt(0).worldTransform().transformPoint(Vec3.ZERO);
        assertEquals(5f, worldOrigin.x(), 1e-4f);
        assertEquals(3f, worldOrigin.y(), 1e-4f);
        assertEquals(-3f, worldOrigin.z(), 1e-4f);

        // Lights and cameras.
        LightNode3D dir = asset.lights().get(0);
        assertEquals(LightNode3D.LightKind.DIRECTIONAL, dir.kind());
        assertEquals(3.5f, dir.intensity(), 1e-5f);
        LightNode3D pt = asset.lights().get(1);
        assertEquals(LightNode3D.LightKind.POINT, pt.kind());
        assertEquals(15f, pt.range(), 1e-5f);
        LightNode3D spot = asset.lights().get(2);
        assertEquals(LightNode3D.LightKind.SPOT, spot.kind());
        assertEquals(0.2f, spot.innerConeRadians(), 1e-5f);
        assertEquals(0.6f, spot.outerConeRadians(), 1e-5f);

        CameraNode3D persp = asset.cameras().get(0);
        assertFalse(persp.orthographic());
        assertEquals(0.8f, persp.fovYRadians(), 1e-5f);
        CameraNode3D ortho = asset.cameras().get(1);
        assertTrue(ortho.orthographic());
        assertEquals(4.0f, ortho.orthoHalfHeight(), 1e-5f);

        // Render via software rasterizer to ensure full compatibility.
        int[] pixels = new Software3DRasterizer().render(renderScene, 32, 32);
        assertEquals(32 * 32, pixels.length);
    }

    /// Tests embedded animations (LINEAR, CUBICSPLINE, skipping weights) and linear-blend skinning evaluated through
    /// {@link AnimationMixer3D}.
    @Test
    void loadsAnimationsAndSkinsAndEvaluatesViaMixer() throws Exception {
        ByteArrayOutputStream bin = new ByteArrayOutputStream();
        // Positions (3 verts forming a triangle)
        int posOff = align4(bin);
        writeFloatsLE(bin,
                0f, 0f, 0f,
                1f, 0f, 0f,
                0f, 1f, 0f);
        // JOINTS_0 (3 * 4 ubytes = 12 bytes)
        int jOff = align4(bin);
        bin.writeBytes(new byte[] {
                0, 0, 0, 0,
                1, 0, 0, 0,
                1, 0, 0, 0
        });
        // WEIGHTS_0 (3 * 4 floats)
        int wOff = align4(bin);
        writeFloatsLE(bin,
                1f, 0f, 0f, 0f,
                1f, 0f, 0f, 0f,
                0.5f, 0.5f, 0f, 0f);
        // inverseBindMatrices (2 identity MAT4s)
        int ibmOff = align4(bin);
        for (int j = 0; j < 2; j++) {
            writeFloatsLE(bin,
                    1, 0, 0, 0,
                    0, 1, 0, 0,
                    0, 0, 1, 0,
                    0, 0, 0, 1);
        }
        // Animation timestamps (0.0, 1.0)
        int tOff = align4(bin);
        writeFloatsLE(bin, 0f, 1f);
        // LINEAR translation for Joint1: (0,0,0) -> (4,0,0)
        int trOff = align4(bin);
        writeFloatsLE(bin, 0f, 0f, 0f, 4f, 0f, 0f);
        // LINEAR rotation for Joint0: identity -> 90 deg around Z
        Quat rotEnd = Quat.fromAxisAngle(Vec3.UNIT_Z, (float) (Math.PI * 0.5));
        int rotOff = align4(bin);
        writeFloatsLE(bin, 0f, 0f, 0f, 1f, rotEnd.x(), rotEnd.y(), rotEnd.z(), rotEnd.w());
        // CUBICSPLINE scale for Joint0: (in, val, out) * 2 keyframes
        int sclOff = align4(bin);
        writeFloatsLE(bin,
                0f, 0f, 0f,  1f, 1f, 1f,  0f, 0f, 0f,
                0f, 0f, 0f,  2f, 2f, 2f,  0f, 0f, 0f);

        byte[] binBytes = bin.toByteArray();
        String b64 = Base64.getEncoder().encodeToString(binBytes);

        String json = """
                {
                  "asset": { "version": "2.0" },
                  "buffers": [{ "uri": "data:application/octet-stream;base64,%s", "byteLength": %d }],
                  "bufferViews": [
                    { "buffer": 0, "byteOffset": %d, "byteLength": 36 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 12 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 48 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 128 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 8 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 24 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 32 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 72 }
                  ],
                  "accessors": [
                    { "bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3" },
                    { "bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4" },
                    { "bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4" },
                    { "bufferView": 3, "componentType": 5126, "count": 2, "type": "MAT4" },
                    { "bufferView": 4, "componentType": 5126, "count": 2, "type": "SCALAR" },
                    { "bufferView": 5, "componentType": 5126, "count": 2, "type": "VEC3" },
                    { "bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC4" },
                    { "bufferView": 7, "componentType": 5126, "count": 6, "type": "VEC3" }
                  ],
                  "meshes": [{
                    "primitives": [{
                      "attributes": { "POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2 }
                    }]
                  }],
                  "skins": [{ "name": "ArmSkin", "joints": [0, 1], "inverseBindMatrices": 3 }],
                  "nodes": [
                    { "name": "Joint0", "children": [1] },
                    { "name": "Joint1" },
                    { "name": "SkinnedTri", "mesh": 0, "skin": 0 }
                  ],
                  "scenes": [{ "nodes": [0, 2] }],
                  "animations": [{
                    "name": "Reach",
                    "samplers": [
                      { "input": 4, "output": 5, "interpolation": "LINEAR" },
                      { "input": 4, "output": 6, "interpolation": "LINEAR" },
                      { "input": 4, "output": 7, "interpolation": "CUBICSPLINE" }
                    ],
                    "channels": [
                      { "sampler": 0, "target": { "node": 1, "path": "translation" } },
                      { "sampler": 1, "target": { "node": 0, "path": "rotation" } },
                      { "sampler": 2, "target": { "node": 0, "path": "scale" } },
                      { "sampler": 0, "target": { "node": 2, "path": "weights" } }
                    ]
                  }]
                }
                """.formatted(b64, binBytes.length, posOff, jOff, wOff, ibmOff, tOff, trOff, rotOff, sclOff);

        GLTF2Asset asset = GLTF2Loader.loadGLTF(json, null, GLTF2LoadOptions.DEFAULT);
        assertEquals(1, asset.animations().size());
        AnimationClip3D clip = asset.animations().getFirst();
        assertEquals("Reach", clip.name());
        assertEquals(1.0f, clip.durationSeconds(), 1e-5f);
        // Morph-target "weights" channel is skipped gracefully.
        assertEquals(3, clip.channels().size());
        assertEquals(AnimationProperty.TRANSLATION, clip.channels().get(0).property());
        assertEquals(AnimationInterpolation.LINEAR, clip.channels().get(0).interpolation());
        assertEquals(AnimationInterpolation.CUBICSPLINE, clip.channels().get(2).interpolation());

        MeshNode3D baseSkinned = (MeshNode3D) asset.nodesByName().get("SkinnedTri");
        assertNotNull(baseSkinned);
        assertNotNull(baseSkinned.skin());

        AnimationMixer3D mixer = new AnimationMixer3D();
        mixer.play(clip).loopMode(AnimationLoopMode.ONCE_CLAMP);
        mixer.update(1.0f);
        Group3D posed = mixer.evaluate(asset.defaultScene());
        Group3D joint0 = (Group3D) posed.children().get(0);
        Group3D joint1 = (Group3D) joint0.children().get(0);
        assertEquals(new Vec3(4f, 0f, 0f), joint1.localTransform().position());
        assertEquals(new Vec3(2f, 2f, 2f), joint0.localTransform().scale());
        MeshNode3D deformedNode = (MeshNode3D) posed.children().get(1);
        // Vertex 1 (bound 100% to Joint1): Joint0 rotates Z by +90 deg & scales by 2, Joint1 translates (4,0,0) ->
        // local (1,0,0) transformed by Joint1 world = Rz(90)*S(2)*(5,0,0) = (0, 10, 0).
        Mesh3D dm = deformedNode.mesh();
        assertEquals(0f, dm.vertexFloat(Mesh3D.FLOATS_PER_VERTEX), 1e-3f);
        assertEquals(10f, dm.vertexFloat(Mesh3D.FLOATS_PER_VERTEX + 1), 1e-3f);
        assertEquals(0f, dm.vertexFloat(Mesh3D.FLOATS_PER_VERTEX + 2), 1e-3f);
    }

    /// Tests loading a `.gltf` file with external `.bin`, embedded base64 PNG, explicit `TANGENT` preservation,
    /// `TRIANGLE_STRIP` winding expansion, and `LINE_STRIP` expansion.
    @Test
    void loadsFileBasedGLTFWithExternalBinExplicitTangentsAndStrips(@TempDir Path tempDir)
            throws IOException, GLTF2Exception {
        byte[] pngBytes = encodeTestPNG(30, 200, 90, 255);
        String pngDataUri = "data:image/png;base64," + Base64.getEncoder().encodeToString(pngBytes);

        ByteArrayOutputStream bin = new ByteArrayOutputStream();
        int posOff = align4(bin);
        writeFloatsLE(bin,
                0f, 0f, 0f,
                1f, 0f, 0f,
                0f, 1f, 0f,
                1f, 1f, 0f);
        int normOff = align4(bin);
        writeFloatsLE(bin,
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f);
        int tanOff = align4(bin);
        writeFloatsLE(bin,
                1f, 0f, 0f, -1f,
                1f, 0f, 0f, -1f,
                1f, 0f, 0f, -1f,
                1f, 0f, 0f, -1f);
        byte[] binData = bin.toByteArray();
        Files.write(tempDir.resolve("mesh.bin"), binData);

        String json = """
                {
                  "asset": { "version": "2.0" },
                  "buffers": [{ "uri": "mesh.bin", "byteLength": %d }],
                  "bufferViews": [
                    { "buffer": 0, "byteOffset": %d, "byteLength": 48 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 48 },
                    { "buffer": 0, "byteOffset": %d, "byteLength": 64 }
                  ],
                  "accessors": [
                    { "bufferView": 0, "componentType": 5126, "count": 4, "type": "VEC3" },
                    { "bufferView": 1, "componentType": 5126, "count": 4, "type": "VEC3" },
                    { "bufferView": 2, "componentType": 5126, "count": 4, "type": "VEC4" }
                  ],
                  "images": [{ "uri": "%s" }],
                  "textures": [{ "source": 0 }],
                  "materials": [{
                    "pbrMetallicRoughness": {
                      "baseColorTexture": { "index": 0 }
                    }
                  }],
                  "meshes": [
                    {
                      "primitives": [{
                        "mode": 5,
                        "attributes": { "POSITION": 0, "NORMAL": 1, "TANGENT": 2 },
                        "material": 0
                      }]
                    },
                    {
                      "primitives": [{
                        "mode": 3,
                        "attributes": { "POSITION": 0 }
                      }]
                    }
                  ],
                  "nodes": [
                    { "name": "StripQuad", "mesh": 0 },
                    { "name": "Polyline", "mesh": 1 }
                  ],
                  "scenes": [{ "nodes": [0, 1] }]
                }
                """.formatted(binData.length, posOff, normOff, tanOff, pngDataUri);

        Path gltfPath = tempDir.resolve("model.gltf");
        Files.writeString(gltfPath, json, StandardCharsets.UTF_8);

        GLTF2Asset asset = GLTF2Loader.loadGLTF(gltfPath);
        MeshNode3D stripQuad = (MeshNode3D) asset.nodesByName().get("StripQuad");
        assertNotNull(stripQuad);
        assertEquals(GPUTopology.TRIANGLES, stripQuad.mesh().topology());
        // 4 vertices in TRIANGLE_STRIP -> 2 triangles (6 indices) with alternating winding.
        assertEquals(6, stripQuad.mesh().indexCount());
        assertEquals(0, stripQuad.mesh().indexAt(0));
        assertEquals(1, stripQuad.mesh().indexAt(1));
        assertEquals(2, stripQuad.mesh().indexAt(2));
        assertEquals(2, stripQuad.mesh().indexAt(3));
        assertEquals(1, stripQuad.mesh().indexAt(4));
        assertEquals(3, stripQuad.mesh().indexAt(5));
        // Explicit glTF tangent handedness (-1) must be preserved.
        assertTrue(stripQuad.mesh().hasTangents());
        assertEquals(new Vec4(1f, 0f, 0f, -1f), stripQuad.mesh().tangentAt(0));
        // Default glTF metallicFactor/roughnessFactor are 1.0 when omitted.
        assertEquals(1.0f, stripQuad.material().metallic(), 1e-5f);
        assertEquals(1.0f, stripQuad.material().roughness(), 1e-5f);
        assertNotNull(stripQuad.material().albedoTexture());
        assertTrue(stripQuad.material().albedoTexture().srgb());

        MeshNode3D polyline = (MeshNode3D) asset.nodesByName().get("Polyline");
        assertNotNull(polyline);
        assertEquals(GPUTopology.LINES, polyline.mesh().topology());
        // 4 vertices in LINE_STRIP -> 3 line segments (6 indices).
        assertEquals(6, polyline.mesh().indexCount());
    }
}
