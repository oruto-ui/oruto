package org.glavo.oruto.scene3d.tests;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene3d.gltf.GLTF2Exception;
import org.glavo.oruto.scene3d.gltf.GLTF2LoadOptions;
import org.glavo.oruto.scene3d.gltf.GLTF2Loader;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Security, malformed-container, bounds-checking, and path-traversal rejection tests for {@link GLTF2Loader}.
@NotNullByDefault
class GLTF2SecurityAndErrorTest {
    /// Builds a minimal GLB container with explicit header fields for negative testing.
    private static byte[] rawGLB(int magic, int version, int declaredLen, int chunkType, byte[] chunkBody) {
        ByteBuffer bb = ByteBuffer.allocate(20 + chunkBody.length).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(magic);
        bb.putInt(version);
        bb.putInt(declaredLen);
        bb.putInt(chunkBody.length);
        bb.putInt(chunkType);
        bb.put(chunkBody);
        return bb.array();
    }

    /// Rejects truncated headers, bad magic, unsupported GLB versions, bad chunk lengths, and wrong chunk 0 type.
    @Test
    void rejectsMalformedGLBContainers() {
        byte[] okJson = "{\"asset\":{\"version\":\"2.0\"}}  ".getBytes(StandardCharsets.UTF_8); // 29 bytes (unaligned)
        byte[] alignedJson = "{\"asset\":{\"version\":\"2.0\"}} ".getBytes(StandardCharsets.UTF_8); // 28 bytes (aligned)
        assertEquals(0, alignedJson.length % 4);

        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLB(new byte[8]));
        assertThrows(GLTF2Exception.class,
                () -> GLTF2Loader.loadGLB(rawGLB(0x12345678, 2, 20 + alignedJson.length, 0x4E4F534A, alignedJson)));
        assertThrows(GLTF2Exception.class,
                () -> GLTF2Loader.loadGLB(rawGLB(0x46546C67, 1, 20 + alignedJson.length, 0x4E4F534A, alignedJson)));
        assertThrows(GLTF2Exception.class,
                () -> GLTF2Loader.loadGLB(rawGLB(0x46546C67, 3, 20 + alignedJson.length, 0x4E4F534A, alignedJson)));
        // Declared length exceeds buffer bytes.
        assertThrows(GLTF2Exception.class,
                () -> GLTF2Loader.loadGLB(rawGLB(0x46546C67, 2, 20 + alignedJson.length + 16, 0x4E4F534A, alignedJson)));
        // Chunk 0 is BIN instead of JSON.
        assertThrows(GLTF2Exception.class,
                () -> GLTF2Loader.loadGLB(rawGLB(0x46546C67, 2, 20 + alignedJson.length, 0x004E4942, alignedJson)));
        // Unaligned chunk length.
        assertThrows(GLTF2Exception.class,
                () -> GLTF2Loader.loadGLB(rawGLB(0x46546C67, 2, 20 + okJson.length, 0x4E4F534A, okJson)));
        // Stream exceeds maxTotalBufferBytes cap.
        byte[] valid = rawGLB(0x46546C67, 2, 20 + alignedJson.length, 0x4E4F534A, alignedJson);
        GLTF2LoadOptions tinyCap = GLTF2LoadOptions.builder().maxTotalBufferBytes(16L).build();
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLB(new ByteArrayInputStream(valid), tinyCap));
    }

    /// Rejects self-cycles, 2-node cycles, shared-parent diamonds, and excessive nesting depth without StackOverflowError.
    @Test
    void rejectsCyclicSharedAndTooDeepNodeGraphs() {
        String selfCycle = """
                {"asset":{"version":"2.0"},"nodes":[{"children":[0]}],"scenes":[{"nodes":[0]}]}
                """;
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(selfCycle, null, GLTF2LoadOptions.DEFAULT));

        String twoNodeCycle = """
                {"asset":{"version":"2.0"},"nodes":[{"children":[1]},{"children":[0]}],"scenes":[{"nodes":[0]}]}
                """;
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(twoNodeCycle, null, GLTF2LoadOptions.DEFAULT));

        String sharedParent = """
                {"asset":{"version":"2.0"},"nodes":[{"children":[2]},{"children":[2]},{}],"scenes":[{"nodes":[0,1]}]}
                """;
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(sharedParent, null, GLTF2LoadOptions.DEFAULT));

        String deepChain = """
                {"asset":{"version":"2.0"},"nodes":[{"children":[1]},{"children":[2]},{"children":[3]},{}],"scenes":[{"nodes":[0]}]}
                """;
        GLTF2LoadOptions shallow = GLTF2LoadOptions.builder().maxNodeDepth(3).build();
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(deepChain, null, shallow));
    }

    /// Rejects out-of-range bufferViews, accessor spans, vertex indices, and sparse indices.
    @Test
    void rejectsOutOfBoundsAccessorsAndIndices() {
        // bufferView exceeds buffer length.
        String badView = """
                {
                  "asset":{"version":"2.0"},
                  "buffers":[{"uri":"data:application/octet-stream;base64,AAAA","byteLength":3}],
                  "bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":16}]
                }
                """;
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(badView, null, GLTF2LoadOptions.DEFAULT));

        // Accessor index >= vertexCount.
        ByteBuffer bb = ByteBuffer.allocate(36 + 6).order(ByteOrder.LITTLE_ENDIAN);
        bb.putFloat(0f).putFloat(0f).putFloat(0f);
        bb.putFloat(1f).putFloat(0f).putFloat(0f);
        bb.putFloat(0f).putFloat(1f).putFloat(0f);
        bb.putShort((short) 0).putShort((short) 1).putShort((short) 99);
        String b64 = Base64.getEncoder().encodeToString(bb.array());
        String badIdx = """
                {
                  "asset":{"version":"2.0"},
                  "buffers":[{"uri":"data:application/octet-stream;base64,%s","byteLength":42}],
                  "bufferViews":[
                    {"buffer":0,"byteOffset":0,"byteLength":36},
                    {"buffer":0,"byteOffset":36,"byteLength":6}
                  ],
                  "accessors":[
                    {"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},
                    {"bufferView":1,"componentType":5123,"count":3,"type":"SCALAR"}
                  ],
                  "meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1}]}],
                  "nodes":[{"mesh":0}],
                  "scenes":[{"nodes":[0]}]
                }
                """.formatted(b64);
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(badIdx, null, GLTF2LoadOptions.DEFAULT));

        // Both matrix and TRS on the same node.
        String matrixAndTRS = """
                {
                  "asset":{"version":"2.0"},
                  "nodes":[{"matrix":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],"translation":[1,2,3]}],
                  "scenes":[{"nodes":[0]}]
                }
                """;
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(matrixAndTRS, null, GLTF2LoadOptions.DEFAULT));

        // Unsupported glTF version 1.0.
        assertThrows(GLTF2Exception.class,
                () -> GLTF2Loader.loadGLTF("{\"asset\":{\"version\":\"1.0\"}}", null, GLTF2LoadOptions.DEFAULT));
    }

    /// Rejects assets exceeding triangle, accessor, buffer, and decoded texture dimension limits.
    @Test
    void enforcesResourceLimits() {
        ByteBuffer bb = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
        bb.putFloat(0f).putFloat(0f).putFloat(0f);
        bb.putFloat(1f).putFloat(0f).putFloat(0f);
        bb.putFloat(0f).putFloat(1f).putFloat(0f);
        String b64 = Base64.getEncoder().encodeToString(bb.array());
        String triJson = """
                {
                  "asset":{"version":"2.0"},
                  "buffers":[{"uri":"data:application/octet-stream;base64,%s","byteLength":36}],
                  "bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":36}],
                  "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}],
                  "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],
                  "nodes":[{"mesh":0}],
                  "scenes":[{"nodes":[0]}]
                }
                """.formatted(b64);

        GLTF2LoadOptions tinyBuf = GLTF2LoadOptions.builder().maxTotalBufferBytes(16L).build();
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(triJson, null, tinyBuf));

        // Texture dimension limit: 4x4 PNG rejected when maxTextureDimension == 2.
        byte[] png4x4;
        try (PixelBuffer pb = PixelBuffer.allocateHeap(4, 4, PixelFormat.RGBA8_UNORM,
                AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            png4x4 = ImageCodecRegistry.createDefault().encodeToBytes(ImageFormat.PNG, pb, EncodeOptions.defaults());
        }
        String imgJson = """
                {
                  "asset":{"version":"2.0"},
                  "images":[{"uri":"data:image/png;base64,%s"}],
                  "textures":[{"source":0}],
                  "materials":[{"pbrMetallicRoughness":{"baseColorTexture":{"index":0}}}]
                }
                """.formatted(Base64.getEncoder().encodeToString(png4x4));
        GLTF2LoadOptions tinyTex = GLTF2LoadOptions.builder().maxTextureDimension(2).build();
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(imgJson, null, tinyTex));

        // Triangle limit: 2-triangle quad rejected when maxTrianglesPerPrimitive == 1.
        ByteBuffer qb = ByteBuffer.allocate(72).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 6; i++) {
            qb.putFloat(i).putFloat(0f).putFloat(0f);
        }
        String quadJson = """
                {
                  "asset":{"version":"2.0"},
                  "buffers":[{"uri":"data:application/octet-stream;base64,%s","byteLength":72}],
                  "bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":72}],
                  "accessors":[{"bufferView":0,"componentType":5126,"count":6,"type":"VEC3"}],
                  "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],
                  "nodes":[{"mesh":0}],
                  "scenes":[{"nodes":[0]}]
                }
                """.formatted(Base64.getEncoder().encodeToString(qb.array()));
        GLTF2LoadOptions oneTri = GLTF2LoadOptions.builder().maxTrianglesPerPrimitive(1).build();
        assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(quadJson, null, oneTri));
    }

    /// Rejects path traversal, percent-encoded traversal, absolute paths, backslashes, and URI schemes in both
    /// {@link GLTF2Loader#loadGLTF(Path)} and {@link GLTF2Loader#loadGLTF(String, java.util.function.Function, GLTF2LoadOptions)}.
    @Test
    void rejectsPathTraversalAndUnsafeExternalURIs(@TempDir Path tempDir) throws Exception {
        String[] badUris = {
                "../secret.bin",
                "sub/../../secret.bin",
                "%2e%2e/secret.bin",
                "%2E%2E%2Fsecret.bin",
                "%252e%252e/secret.bin",
                "/etc/passwd",
                "sub\\secret.bin",
                "file:///etc/passwd",
                "http://example.com/model.bin"
        };

        for (String badUri : badUris) {
            String json = """
                    {"asset":{"version":"2.0"},"buffers":[{"uri":"%s","byteLength":4}]}
                    """.formatted(badUri.replace("\\", "\\\\"));

            AtomicBoolean called = new AtomicBoolean();
            assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(json, uri -> {
                called.set(true);
                return new byte[4];
            }, GLTF2LoadOptions.DEFAULT), "Expected rejection for URI: " + badUri);
            assertFalse(called.get(), "Resolver must not be invoked for unsafe URI: " + badUri);

            Path gltfFile = tempDir.resolve("bad.gltf");
            Files.writeString(gltfFile, json, StandardCharsets.UTF_8);
            assertThrows(GLTF2Exception.class, () -> GLTF2Loader.loadGLTF(gltfFile),
                    "Expected Path loader rejection for URI: " + badUri);
        }
    }
}
