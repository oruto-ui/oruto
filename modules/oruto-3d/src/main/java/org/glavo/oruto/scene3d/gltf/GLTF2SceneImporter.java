package org.glavo.oruto.scene3d.gltf;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene3d.CameraNode3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.LightNode3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.Object3D;
import org.glavo.oruto.scene3d.Texture3D;
import org.glavo.oruto.scene3d.animation.AnimationChannel3D;
import org.glavo.oruto.scene3d.animation.AnimationClip3D;
import org.glavo.oruto.scene3d.animation.AnimationInterpolation;
import org.glavo.oruto.scene3d.animation.AnimationProperty;
import org.glavo.oruto.scene3d.animation.Skeleton3D;
import org.glavo.oruto.scene3d.animation.SkinnedMesh3D;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.spi.gpu.GPUAddressMode;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Converts parsed glTF 2.0 JSON and validated {@link GLTF2BinaryData} into an immutable {@link GLTF2Asset}.
@NotNullByDefault
final class GLTF2SceneImporter {
    /// glTF primitive mode {@code LINES}.
    private static final int MODE_LINES = 1;
    /// glTF primitive mode {@code LINE_STRIP}.
    private static final int MODE_LINE_STRIP = 3;
    /// glTF primitive mode {@code TRIANGLES}.
    private static final int MODE_TRIANGLES = 4;
    /// glTF primitive mode {@code TRIANGLE_STRIP}.
    private static final int MODE_TRIANGLE_STRIP = 5;

    /// glTF filter {@code NEAREST}.
    private static final int FILTER_NEAREST = 9728;
    /// glTF filter {@code LINEAR}.
    private static final int FILTER_LINEAR = 9729;
    /// glTF filter {@code NEAREST_MIPMAP_NEAREST}.
    private static final int FILTER_NEAREST_MIPMAP_NEAREST = 9984;
    /// glTF filter {@code LINEAR_MIPMAP_NEAREST}.
    private static final int FILTER_LINEAR_MIPMAP_NEAREST = 9985;
    /// glTF filter {@code NEAREST_MIPMAP_LINEAR}.
    private static final int FILTER_NEAREST_MIPMAP_LINEAR = 9986;
    /// glTF filter {@code LINEAR_MIPMAP_LINEAR}.
    private static final int FILTER_LINEAR_MIPMAP_LINEAR = 9987;

    /// glTF wrap {@code CLAMP_TO_EDGE}.
    private static final int WRAP_CLAMP_TO_EDGE = 33071;
    /// glTF wrap {@code MIRRORED_REPEAT}.
    private static final int WRAP_MIRRORED_REPEAT = 33648;
    /// glTF wrap {@code REPEAT}.
    private static final int WRAP_REPEAT = 10497;

    /// Parsed glTF root object.
    private final Map<String, @Nullable Object> root;
    /// Binary buffers, views, and accessors.
    private final GLTF2BinaryData binary;
    /// Optional external URI resolver.
    private final @Nullable Function<String, byte @Nullable []> resourceResolver;
    /// Resource limits and post-processing options.
    private final GLTF2LoadOptions options;
    /// Lazily instantiated image codec registry.
    private @Nullable ImageCodecRegistry imageCodecRegistry;

    /// Raw image definitions from root {@code images}.
    private final @Nullable List<@Nullable Object> imageDefs;
    /// Raw sampler definitions from root {@code samplers}.
    private final @Nullable List<@Nullable Object> samplerDefs;
    /// Raw texture definitions from root {@code textures}.
    private final @Nullable List<@Nullable Object> textureDefs;
    /// Cached decoded RGBA8 images keyed by glTF image index.
    private final Map<Integer, DecodedImage> decodedImages = new HashMap<>();
    /// Cached {@link Texture3D} instances keyed by {@code (textureIndex, srgb)}.
    private final Map<Long, Texture3D> textureCache = new HashMap<>();

    /// Parsed materials aligned with root {@code materials}.
    private Material3D[] materials = new Material3D[0];
    /// Parsed mesh primitive sets aligned with root {@code meshes}.
    private ImportedPrimitive[][] meshes = new ImportedPrimitive[0][];
    /// Parsed camera templates aligned with root {@code cameras}.
    private CameraTemplate[] cameraTemplates = new CameraTemplate[0];
    /// Parsed punctual light templates from {@code KHR_lights_punctual}.
    private LightTemplate[] lightTemplates = new LightTemplate[0];
    /// Raw node definitions from root {@code nodes}.
    private List<Map<String, @Nullable Object>> nodeDefs = List.of();
    /// Unique stable node IDs indexed by glTF node index.
    private String[] nodeIds = new String[0];
    /// Optional raw glTF node names indexed by glTF node index.
    private @Nullable String[] nodeRawNames = new String[0];
    /// Parsed skeletons indexed by glTF skin index.
    private Skeleton3D[] skeletons = new Skeleton3D[0];

    /// Cumulative triangle count across all imported primitives.
    private int totalTriangles;

    /// Collected nodes indexed by unique ID (and first occurrence of raw glTF name).
    private final Map<String, Object3D> nodesByName = new LinkedHashMap<>();
    /// Collected camera nodes built during scene import.
    private final List<CameraNode3D> builtCameras = new ArrayList<>();
    /// Collected light nodes built during scene import.
    private final List<LightNode3D> builtLights = new ArrayList<>();

    /// Decoded straight-alpha RGBA8 pixel buffer cached for reuse across textures.
    @NotNullByDefault
    private record DecodedImage(int width, int height, byte[] rgba8) {}

    /// Imported mesh primitive with optional vertex skinning data matching the final {@link Mesh3D} vertex order.
    @NotNullByDefault
    private record ImportedPrimitive(
            Mesh3D mesh,
            Material3D material,
            int @Nullable [] jointIndices4,
            float @Nullable [] jointWeights4
    ) {}

    /// Parsed camera projection descriptor before binding to a scene node.
    @NotNullByDefault
    private record CameraTemplate(boolean orthographic, float fovYRadians, float orthoHalfHeight,
                                  float near, float far) {}

    /// Parsed {@code KHR_lights_punctual} descriptor before binding to a scene node.
    @NotNullByDefault
    private record LightTemplate(LightNode3D.LightKind kind, Color color, float intensity, float range,
                                 float innerConeRadians, float outerConeRadians) {}

    /// Initializes the importer state.
    private GLTF2SceneImporter(Map<String, @Nullable Object> root,
                               GLTF2BinaryData binary,
                               @Nullable Function<String, byte @Nullable []> resourceResolver,
                               GLTF2LoadOptions options) throws GLTF2Exception {
        this.root = root;
        this.binary = binary;
        this.resourceResolver = resourceResolver;
        this.options = options;
        this.imageDefs = GLTF2JSON.optArray(root, "images", "root");
        this.samplerDefs = GLTF2JSON.optArray(root, "samplers", "root");
        this.textureDefs = GLTF2JSON.optArray(root, "textures", "root");
    }

    /// Runs the full glTF 2.0 import pipeline and returns an immutable {@link GLTF2Asset}.
    static GLTF2Asset importAsset(Map<String, @Nullable Object> root,
                                  GLTF2BinaryData binary,
                                  @Nullable Function<String, byte @Nullable []> resourceResolver,
                                  GLTF2LoadOptions options) throws GLTF2Exception {
        var importer = new GLTF2SceneImporter(root, binary, resourceResolver, options);
        return importer.run();
    }

    /// Executes each import stage in dependency order.
    private GLTF2Asset run() throws GLTF2Exception {
        parseMaterials();
        parseMeshes();
        parseCameras();
        parseLights();
        parseNodesAndValidateGraph();
        parseSkins();

        List<Group3D> scenes = buildScenes();
        Group3D defaultScene;
        @Nullable Integer defaultSceneIdx = GLTF2JSON.optBoxedInt(root, "scene", "root");
        if (defaultSceneIdx != null) {
            if (scenes.isEmpty() || defaultSceneIdx < 0 || defaultSceneIdx >= scenes.size()) {
                throw new GLTF2Exception("root.scene index out of bounds: " + defaultSceneIdx);
            }
            defaultScene = scenes.get(defaultSceneIdx);
        } else if (!scenes.isEmpty()) {
            defaultScene = scenes.getFirst();
        } else {
            defaultScene = Group3D.empty("scene");
        }

        List<AnimationClip3D> animations = parseAnimations();
        return new GLTF2Asset(defaultScene, scenes, animations, builtCameras, builtLights, nodesByName);
    }

    /// Lazily resolves the {@link ImageCodecRegistry} so texture-free models skip provider discovery.
    private ImageCodecRegistry registry() {
        @Nullable ImageCodecRegistry reg = imageCodecRegistry;
        if (reg == null) {
            @Nullable ImageCodecRegistry configured = options.imageCodecRegistry();
            reg = configured != null ? configured : ImageCodecRegistry.createDefault();
            imageCodecRegistry = reg;
        }
        return reg;
    }

    /// Parses all root {@code materials} including PBR factors, textures, alpha mode, and extensions.
    private void parseMaterials() throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(root, "materials", "root");
        if (list == null) {
            materials = new Material3D[0];
            return;
        }
        materials = new Material3D[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String ctx = "materials[" + i + "]";
            Map<String, @Nullable Object> matObj = GLTF2JSON.asObject(list.get(i), ctx);
            Material3D.Builder builder = Material3D.builder().pbr(true);

            @Nullable Map<String, @Nullable Object> uvTransform = null;

            @Nullable Map<String, @Nullable Object> pbr = GLTF2JSON.optObject(matObj, "pbrMetallicRoughness", ctx);
            if (pbr != null) {
                float @Nullable [] baseColor = GLTF2JSON.optFloatArray(pbr, "baseColorFactor", 4,
                        ctx + ".pbrMetallicRoughness");
                if (baseColor != null) {
                    float a = Math.clamp(baseColor[3], 0f, 1f);
                    builder.baseColor(Color.linearSRGB(baseColor[0], baseColor[1], baseColor[2], a));
                }
                // glTF 2.0 defaults both metallicFactor and roughnessFactor to 1.0 when omitted.
                float metallic = GLTF2JSON.optFloat(pbr, "metallicFactor", 1.0f, ctx + ".pbrMetallicRoughness");
                float roughness = GLTF2JSON.optFloat(pbr, "roughnessFactor", 1.0f, ctx + ".pbrMetallicRoughness");
                builder.metallic(metallic).roughness(roughness);

                @Nullable Map<String, @Nullable Object> baseTexInfo =
                        GLTF2JSON.optObject(pbr, "baseColorTexture", ctx + ".pbrMetallicRoughness");
                if (baseTexInfo != null) {
                    builder.albedoTexture(loadTexture(baseTexInfo, true,
                            ctx + ".pbrMetallicRoughness.baseColorTexture"));
                    uvTransform = extractTextureTransform(baseTexInfo,
                            ctx + ".pbrMetallicRoughness.baseColorTexture");
                }

                @Nullable Map<String, @Nullable Object> mrTexInfo =
                        GLTF2JSON.optObject(pbr, "metallicRoughnessTexture", ctx + ".pbrMetallicRoughness");
                if (mrTexInfo != null) {
                    builder.metallicRoughnessTexture(loadTexture(mrTexInfo, false,
                            ctx + ".pbrMetallicRoughness.metallicRoughnessTexture"));
                    if (uvTransform == null) {
                        uvTransform = extractTextureTransform(mrTexInfo,
                                ctx + ".pbrMetallicRoughness.metallicRoughnessTexture");
                    }
                }
            } else {
                builder.metallic(1.0f).roughness(1.0f);
            }

            @Nullable Map<String, @Nullable Object> normalInfo = GLTF2JSON.optObject(matObj, "normalTexture", ctx);
            if (normalInfo != null) {
                builder.normalTexture(loadTexture(normalInfo, false, ctx + ".normalTexture"));
                builder.normalScale(GLTF2JSON.optFloat(normalInfo, "scale", 1.0f, ctx + ".normalTexture"));
                if (uvTransform == null) {
                    uvTransform = extractTextureTransform(normalInfo, ctx + ".normalTexture");
                }
            }

            @Nullable Map<String, @Nullable Object> occInfo = GLTF2JSON.optObject(matObj, "occlusionTexture", ctx);
            if (occInfo != null) {
                builder.occlusionTexture(loadTexture(occInfo, false, ctx + ".occlusionTexture"));
                builder.occlusionStrength(GLTF2JSON.optFloat(occInfo, "strength", 1.0f, ctx + ".occlusionTexture"));
                if (uvTransform == null) {
                    uvTransform = extractTextureTransform(occInfo, ctx + ".occlusionTexture");
                }
            }

            float @Nullable [] emissive = GLTF2JSON.optFloatArray(matObj, "emissiveFactor", 3, ctx);
            if (emissive != null) {
                builder.emissiveColor(Color.linearSRGB(emissive[0], emissive[1], emissive[2], 1.0f));
            }
            @Nullable Map<String, @Nullable Object> emissiveInfo =
                    GLTF2JSON.optObject(matObj, "emissiveTexture", ctx);
            if (emissiveInfo != null) {
                builder.emissiveTexture(loadTexture(emissiveInfo, true, ctx + ".emissiveTexture"));
                if (uvTransform == null) {
                    uvTransform = extractTextureTransform(emissiveInfo, ctx + ".emissiveTexture");
                }
            }

            if (uvTransform != null) {
                float @Nullable [] offset = GLTF2JSON.optFloatArray(uvTransform, "offset", 2,
                        ctx + ".KHR_texture_transform");
                if (offset != null) {
                    builder.uvOffset(offset[0], offset[1]);
                }
                float @Nullable [] scale = GLTF2JSON.optFloatArray(uvTransform, "scale", 2,
                        ctx + ".KHR_texture_transform");
                if (scale != null) {
                    builder.uvScale(scale[0], scale[1]);
                }
                if (uvTransform.containsKey("rotation")) {
                    builder.uvRotation(GLTF2JSON.requireFloat(uvTransform, "rotation",
                            ctx + ".KHR_texture_transform"));
                }
            }

            @Nullable String alphaModeStr = GLTF2JSON.optString(matObj, "alphaMode", ctx);
            if (alphaModeStr == null || alphaModeStr.equals("OPAQUE")) {
                builder.alphaMode(Material3D.AlphaMode.OPAQUE);
            } else if (alphaModeStr.equals("MASK")) {
                float cutoff = GLTF2JSON.optFloat(matObj, "alphaCutoff", 0.5f, ctx);
                builder.alphaCutoff(cutoff).alphaMode(Material3D.AlphaMode.MASK);
            } else if (alphaModeStr.equals("BLEND")) {
                builder.alphaMode(Material3D.AlphaMode.BLEND);
            } else {
                throw new GLTF2Exception(ctx + ".alphaMode unsupported: " + alphaModeStr);
            }

            boolean doubleSided = GLTF2JSON.optBoolean(matObj, "doubleSided", false, ctx);
            builder.doubleSided(doubleSided);

            @Nullable Map<String, @Nullable Object> extensions = GLTF2JSON.optObject(matObj, "extensions", ctx);
            if (extensions != null && extensions.containsKey("KHR_materials_unlit")) {
                builder.lit(false).pbr(false);
            }

            materials[i] = builder.build();
        }
    }

    /// Extracts the optional {@code KHR_texture_transform} extension object from a glTF {@code textureInfo}.
    private static @Nullable Map<String, @Nullable Object> extractTextureTransform(
            Map<String, @Nullable Object> textureInfo, String ctx) throws GLTF2Exception {
        @Nullable Map<String, @Nullable Object> extensions = GLTF2JSON.optObject(textureInfo, "extensions", ctx);
        if (extensions == null || !extensions.containsKey("KHR_texture_transform")) {
            return null;
        }
        return GLTF2JSON.requireObject(extensions, "KHR_texture_transform", ctx + ".extensions");
    }

    /// Resolves, decodes, and caches a {@link Texture3D} tagged explicitly as sRGB or linear.
    private Texture3D loadTexture(Map<String, @Nullable Object> textureInfo, boolean srgb, String ctx)
            throws GLTF2Exception {
        int texIndex = GLTF2JSON.requireInt(textureInfo, "index", ctx);
        if (textureDefs == null || texIndex < 0 || texIndex >= textureDefs.size()) {
            throw new GLTF2Exception(ctx + ".index out of bounds: " + texIndex);
        }
        long cacheKey = ((long) texIndex << 1) | (srgb ? 1L : 0L);
        @Nullable Texture3D cached = textureCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        String texCtx = "textures[" + texIndex + "]";
        Map<String, @Nullable Object> texObj = GLTF2JSON.asObject(textureDefs.get(texIndex), texCtx);
        int imageIndex = GLTF2JSON.requireInt(texObj, "source", texCtx);
        DecodedImage img = decodeImage(imageIndex, texCtx);

        @Nullable Integer samplerIndex = GLTF2JSON.optBoxedInt(texObj, "sampler", texCtx);
        GPUSamplerDescriptor sampler = samplerIndex != null
                ? parseSampler(samplerIndex, texCtx)
                : GPUSamplerDescriptor.LINEAR_REPEAT;

        Texture3D texture = Texture3D.ofRGBA8(img.width, img.height, img.rgba8, sampler, srgb);
        textureCache.put(cacheKey, texture);
        return texture;
    }

    /// Maps a glTF sampler entry into a {@link GPUSamplerDescriptor}.
    private GPUSamplerDescriptor parseSampler(int samplerIndex, String ctx) throws GLTF2Exception {
        if (samplerDefs == null || samplerIndex < 0 || samplerIndex >= samplerDefs.size()) {
            throw new GLTF2Exception(ctx + ".sampler index out of bounds: " + samplerIndex);
        }
        String sCtx = "samplers[" + samplerIndex + "]";
        Map<String, @Nullable Object> sObj = GLTF2JSON.asObject(samplerDefs.get(samplerIndex), sCtx);

        int magCode = GLTF2JSON.optInt(sObj, "magFilter", FILTER_LINEAR, sCtx);
        GPUFilterMode magFilter = switch (magCode) {
            case FILTER_NEAREST -> GPUFilterMode.NEAREST;
            case FILTER_LINEAR -> GPUFilterMode.LINEAR;
            default -> throw new GLTF2Exception(sCtx + ".magFilter unsupported: " + magCode);
        };

        GPUFilterMode minFilter;
        GPUFilterMode mipFilter;
        if (!sObj.containsKey("minFilter")) {
            minFilter = GPUFilterMode.LINEAR;
            mipFilter = GPUFilterMode.LINEAR;
        } else {
            int minCode = GLTF2JSON.requireInt(sObj, "minFilter", sCtx);
            switch (minCode) {
                case FILTER_NEAREST -> {
                    minFilter = GPUFilterMode.NEAREST;
                    mipFilter = GPUFilterMode.NEAREST;
                }
                case FILTER_LINEAR -> {
                    minFilter = GPUFilterMode.LINEAR;
                    mipFilter = GPUFilterMode.NEAREST;
                }
                case FILTER_NEAREST_MIPMAP_NEAREST -> {
                    minFilter = GPUFilterMode.NEAREST;
                    mipFilter = GPUFilterMode.NEAREST;
                }
                case FILTER_LINEAR_MIPMAP_NEAREST -> {
                    minFilter = GPUFilterMode.LINEAR;
                    mipFilter = GPUFilterMode.NEAREST;
                }
                case FILTER_NEAREST_MIPMAP_LINEAR -> {
                    minFilter = GPUFilterMode.NEAREST;
                    mipFilter = GPUFilterMode.LINEAR;
                }
                case FILTER_LINEAR_MIPMAP_LINEAR -> {
                    minFilter = GPUFilterMode.LINEAR;
                    mipFilter = GPUFilterMode.LINEAR;
                }
                default -> throw new GLTF2Exception(sCtx + ".minFilter unsupported: " + minCode);
            }
        }

        GPUAddressMode wrapS = mapAddressMode(GLTF2JSON.optInt(sObj, "wrapS", WRAP_REPEAT, sCtx), sCtx + ".wrapS");
        GPUAddressMode wrapT = mapAddressMode(GLTF2JSON.optInt(sObj, "wrapT", WRAP_REPEAT, sCtx), sCtx + ".wrapT");
        return new GPUSamplerDescriptor(minFilter, magFilter, mipFilter, wrapS, wrapT, GPUAddressMode.REPEAT, null, 1f);
    }

    /// Maps a glTF texture wrap enum constant to {@link GPUAddressMode}.
    private static GPUAddressMode mapAddressMode(int code, String ctx) throws GLTF2Exception {
        return switch (code) {
            case WRAP_CLAMP_TO_EDGE -> GPUAddressMode.CLAMP_TO_EDGE;
            case WRAP_MIRRORED_REPEAT -> GPUAddressMode.MIRRORED_REPEAT;
            case WRAP_REPEAT -> GPUAddressMode.REPEAT;
            default -> throw new GLTF2Exception(ctx + " unsupported wrap mode: " + code);
        };
    }

    /// Decodes and caches a glTF image into straight-alpha RGBA8 bytes, enforcing {@code maxTextureDimension}.
    private DecodedImage decodeImage(int imageIndex, String ctx) throws GLTF2Exception {
        if (imageDefs == null || imageIndex < 0 || imageIndex >= imageDefs.size()) {
            throw new GLTF2Exception(ctx + ".source image index out of bounds: " + imageIndex);
        }
        @Nullable DecodedImage cached = decodedImages.get(imageIndex);
        if (cached != null) {
            return cached;
        }
        String imgCtx = "images[" + imageIndex + "]";
        Map<String, @Nullable Object> imgObj = GLTF2JSON.asObject(imageDefs.get(imageIndex), imgCtx);
        @Nullable Integer bufferViewIdx = GLTF2JSON.optBoxedInt(imgObj, "bufferView", imgCtx);
        @Nullable String uri = GLTF2JSON.optString(imgObj, "uri", imgCtx);

        byte[] encoded;
        if (bufferViewIdx != null) {
            encoded = binary.readBufferViewBytes(bufferViewIdx, imgCtx + ".bufferView");
        } else if (uri != null) {
            if (GLTF2BinaryData.isDataUri(uri)) {
                encoded = binary.decodeImageDataUri(uri, imgCtx);
            } else {
                String safeUri = GLTF2Loader.validateExternalUri(uri, imgCtx);
                if (resourceResolver == null) {
                    throw new GLTF2Exception(imgCtx + " references external image URI '" + safeUri
                            + "' without a resource resolver");
                }
                @Nullable byte[] resolved = resourceResolver.apply(safeUri);
                if (resolved == null) {
                    throw new GLTF2Exception(imgCtx + " external image URI could not be resolved: " + safeUri);
                }
                binary.trackExternalBytes(resolved.length, imgCtx);
                encoded = resolved;
            }
        } else {
            throw new GLTF2Exception(imgCtx + " must specify either bufferView or uri");
        }

        int maxDim = options.maxTextureDimension();
        long maxPixelBytes = Math.min(256L * 1024 * 1024, (long) maxDim * maxDim * 4L);
        DecodeOptions decodeOptions = DecodeOptions.builder()
                .preferredPixelFormat(PixelFormat.RGBA8_UNORM)
                .preferredAlphaMode(AlphaMode.STRAIGHT)
                .maxDimension(maxDim)
                .maxPixelBytes(Math.max(maxPixelBytes, 16L))
                .build();

        PixelBuffer pixels;
        try {
            pixels = registry().decode(MemorySegment.ofArray(encoded), decodeOptions);
        } catch (ImageException | IllegalArgumentException e) {
            throw new GLTF2Exception(imgCtx + " failed to decode image: " + e.getMessage(), e);
        }
        try (pixels) {
            int width = pixels.width();
            int height = pixels.height();
            if (width <= 0 || height <= 0 || width > maxDim || height > maxDim) {
                throw new GLTF2Exception(imgCtx + " dimensions " + width + "x" + height
                        + " exceed maxTextureDimension (" + maxDim + ")");
            }
            byte[] rgba8 = convertToStraightRGBA8(pixels);
            DecodedImage result = new DecodedImage(width, height, rgba8);
            decodedImages.put(imageIndex, result);
            return result;
        }
    }

    /// Converts any decoded {@link PixelBuffer} layout into tightly packed straight-alpha RGBA8 bytes
    /// without altering the RGB transfer encoding (sRGB vs linear).
    private static byte[] convertToStraightRGBA8(PixelBuffer buffer) throws GLTF2Exception {
        int width = buffer.width();
        int height = buffer.height();
        long totalLong = (long) width * height * 4L;
        if (totalLong > Integer.MAX_VALUE) {
            throw new GLTF2Exception("Decoded RGBA8 texture exceeds integer byte array limit");
        }
        byte[] out = new byte[(int) totalLong];
        MemorySegment seg = buffer.segment();
        PixelFormat format = buffer.pixelFormat();
        boolean unpremultiply = buffer.alphaMode() == AlphaMode.PREMULTIPLIED;
        boolean forceOpaque = buffer.alphaMode() == AlphaMode.OPAQUE;

        if (format == PixelFormat.RGBA8_UNORM && !unpremultiply && !forceOpaque) {
            int rowBytes = width * 4;
            for (int y = 0; y < height; y++) {
                MemorySegment.copy(seg, buffer.rowOffset(y), MemorySegment.ofArray(out), (long) y * rowBytes, rowBytes);
            }
            return out;
        }

        int dst = 0;
        for (int y = 0; y < height; y++) {
            long rowOff = buffer.rowOffset(y);
            for (int x = 0; x < width; x++) {
                int r;
                int g;
                int b;
                int a;
                switch (format) {
                    case RGBA8_UNORM -> {
                        long p = rowOff + x * 4L;
                        r = seg.get(ValueLayout.JAVA_BYTE, p) & 0xFF;
                        g = seg.get(ValueLayout.JAVA_BYTE, p + 1) & 0xFF;
                        b = seg.get(ValueLayout.JAVA_BYTE, p + 2) & 0xFF;
                        a = forceOpaque ? 255 : (seg.get(ValueLayout.JAVA_BYTE, p + 3) & 0xFF);
                    }
                    case BGRA8_UNORM -> {
                        long p = rowOff + x * 4L;
                        b = seg.get(ValueLayout.JAVA_BYTE, p) & 0xFF;
                        g = seg.get(ValueLayout.JAVA_BYTE, p + 1) & 0xFF;
                        r = seg.get(ValueLayout.JAVA_BYTE, p + 2) & 0xFF;
                        a = forceOpaque ? 255 : (seg.get(ValueLayout.JAVA_BYTE, p + 3) & 0xFF);
                    }
                    case RGBA16_UNORM -> {
                        long p = rowOff + x * 8L;
                        r = ((seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p) & 0xFFFF) + 128) / 257;
                        g = ((seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 2) & 0xFFFF) + 128) / 257;
                        b = ((seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 4) & 0xFFFF) + 128) / 257;
                        a = forceOpaque ? 255
                                : ((seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 6) & 0xFFFF) + 128) / 257;
                    }
                    case RGBA16_FLOAT -> {
                        long p = rowOff + x * 8L;
                        r = halfToByte(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p));
                        g = halfToByte(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 2));
                        b = halfToByte(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 4));
                        a = forceOpaque ? 255 : halfToByte(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, p + 6));
                    }
                    case R8_UNORM -> {
                        int lum = seg.get(ValueLayout.JAVA_BYTE, rowOff + x) & 0xFF;
                        r = lum;
                        g = lum;
                        b = lum;
                        a = 255;
                    }
                    default -> throw new GLTF2Exception("Unsupported decoded PixelFormat: " + format);
                }
                if (unpremultiply && a > 0 && a < 255) {
                    r = Math.min(255, (r * 255 + (a / 2)) / a);
                    g = Math.min(255, (g * 255 + (a / 2)) / a);
                    b = Math.min(255, (b * 255 + (a / 2)) / a);
                }
                out[dst++] = (byte) r;
                out[dst++] = (byte) g;
                out[dst++] = (byte) b;
                out[dst++] = (byte) a;
            }
        }
        return out;
    }

    /// Converts an IEEE 754 binary16 sample into a clamped unsigned byte in {@code [0, 255]}.
    private static int halfToByte(short half) {
        float f = Float.float16ToFloat(half);
        if (!Float.isFinite(f) || f <= 0f) {
            return 0;
        }
        return Math.round(Math.min(1f, f) * 255f);
    }

    /// Parses all root {@code meshes} and their primitives.
    private void parseMeshes() throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(root, "meshes", "root");
        if (list == null) {
            meshes = new ImportedPrimitive[0][];
            return;
        }
        meshes = new ImportedPrimitive[list.size()][];
        for (int i = 0; i < list.size(); i++) {
            String ctx = "meshes[" + i + "]";
            Map<String, @Nullable Object> meshObj = GLTF2JSON.asObject(list.get(i), ctx);
            @Nullable List<@Nullable Object> primList = GLTF2JSON.optArray(meshObj, "primitives", ctx);
            if (primList == null || primList.isEmpty()) {
                throw new GLTF2Exception(ctx + " must contain at least one primitive");
            }
            ImportedPrimitive[] prims = new ImportedPrimitive[primList.size()];
            for (int p = 0; p < primList.size(); p++) {
                prims[p] = parsePrimitive(GLTF2JSON.asObject(primList.get(p), ctx + ".primitives[" + p + "]"),
                        ctx + ".primitives[" + p + "]");
            }
            meshes[i] = prims;
        }
    }

    /// Parses one glTF mesh primitive into canonical {@link Mesh3D}, {@link Material3D}, and optional skin arrays.
    private ImportedPrimitive parsePrimitive(Map<String, @Nullable Object> primObj, String ctx) throws GLTF2Exception {
        int mode = GLTF2JSON.optInt(primObj, "mode", MODE_TRIANGLES, ctx);
        GPUTopology topology = switch (mode) {
            case MODE_TRIANGLES, MODE_TRIANGLE_STRIP -> GPUTopology.TRIANGLES;
            case MODE_LINES, MODE_LINE_STRIP -> GPUTopology.LINES;
            default -> throw new GLTF2Exception(ctx + ".mode unsupported: " + mode);
        };

        @Nullable Integer materialIndex = GLTF2JSON.optBoxedInt(primObj, "material", ctx);
        Material3D material;
        if (materialIndex != null) {
            if (materialIndex < 0 || materialIndex >= materials.length) {
                throw new GLTF2Exception(ctx + ".material index out of bounds: " + materialIndex);
            }
            material = materials[materialIndex];
        } else {
            material = Material3D.DEFAULT_LIT;
        }

        Map<String, @Nullable Object> attrs = GLTF2JSON.requireObject(primObj, "attributes", ctx);
        int posIdx = GLTF2JSON.requireInt(attrs, "POSITION", ctx + ".attributes");
        GLTF2BinaryData.Accessor posAcc = binary.accessor(posIdx, ctx + ".attributes.POSITION");
        if (posAcc.componentType() != GLTF2BinaryData.COMPONENT_FLOAT) {
            throw new GLTF2Exception(ctx + ".attributes.POSITION must use FLOAT componentType");
        }
        float[] positions = binary.readFloats(posIdx, "VEC3", ctx + ".attributes.POSITION");
        int vertexCount = posAcc.count();

        float @Nullable [] normals = null;
        @Nullable Integer normalIdx = GLTF2JSON.optBoxedInt(attrs, "NORMAL", ctx + ".attributes");
        if (normalIdx != null) {
            GLTF2BinaryData.Accessor nAcc = binary.accessor(normalIdx, ctx + ".attributes.NORMAL");
            if (nAcc.componentType() != GLTF2BinaryData.COMPONENT_FLOAT) {
                throw new GLTF2Exception(ctx + ".attributes.NORMAL must use FLOAT componentType");
            }
            if (nAcc.count() != vertexCount) {
                throw new GLTF2Exception(ctx + ".attributes.NORMAL count mismatch");
            }
            normals = binary.readFloats(normalIdx, "VEC3", ctx + ".attributes.NORMAL");
        }

        float @Nullable [] tangents = null;
        @Nullable Integer tangentIdx = GLTF2JSON.optBoxedInt(attrs, "TANGENT", ctx + ".attributes");
        if (tangentIdx != null) {
            GLTF2BinaryData.Accessor tAcc = binary.accessor(tangentIdx, ctx + ".attributes.TANGENT");
            if (tAcc.componentType() != GLTF2BinaryData.COMPONENT_FLOAT) {
                throw new GLTF2Exception(ctx + ".attributes.TANGENT must use FLOAT componentType");
            }
            if (tAcc.count() != vertexCount) {
                throw new GLTF2Exception(ctx + ".attributes.TANGENT count mismatch");
            }
            tangents = binary.readFloats(tangentIdx, "VEC4", ctx + ".attributes.TANGENT");
        }

        float @Nullable [] uvs = null;
        @Nullable Integer uvIdx = GLTF2JSON.optBoxedInt(attrs, "TEXCOORD_0", ctx + ".attributes");
        if (uvIdx != null) {
            GLTF2BinaryData.Accessor uAcc = binary.accessor(uvIdx, ctx + ".attributes.TEXCOORD_0");
            if (uAcc.count() != vertexCount) {
                throw new GLTF2Exception(ctx + ".attributes.TEXCOORD_0 count mismatch");
            }
            uvs = binary.readFloats(uvIdx, "VEC2", ctx + ".attributes.TEXCOORD_0");
        }

        float @Nullable [] colors = null;
        int colorComponents = 0;
        @Nullable Integer colorIdx = GLTF2JSON.optBoxedInt(attrs, "COLOR_0", ctx + ".attributes");
        if (colorIdx != null) {
            GLTF2BinaryData.Accessor cAcc = binary.accessor(colorIdx, ctx + ".attributes.COLOR_0");
            if (cAcc.count() != vertexCount) {
                throw new GLTF2Exception(ctx + ".attributes.COLOR_0 count mismatch");
            }
            if (!cAcc.type().equals("VEC3") && !cAcc.type().equals("VEC4")) {
                throw new GLTF2Exception(ctx + ".attributes.COLOR_0 must be VEC3 or VEC4, got " + cAcc.type());
            }
            colorComponents = cAcc.componentCount();
            colors = binary.readFloats(colorIdx, null, ctx + ".attributes.COLOR_0");
        }

        int @Nullable [] joints = null;
        float @Nullable [] weights = null;
        @Nullable Integer jointsIdx = GLTF2JSON.optBoxedInt(attrs, "JOINTS_0", ctx + ".attributes");
        @Nullable Integer weightsIdx = GLTF2JSON.optBoxedInt(attrs, "WEIGHTS_0", ctx + ".attributes");
        if (jointsIdx != null || weightsIdx != null) {
            if (jointsIdx == null || weightsIdx == null) {
                throw new GLTF2Exception(ctx + " must supply both JOINTS_0 and WEIGHTS_0 together");
            }
            GLTF2BinaryData.Accessor jAcc = binary.accessor(jointsIdx, ctx + ".attributes.JOINTS_0");
            GLTF2BinaryData.Accessor wAcc = binary.accessor(weightsIdx, ctx + ".attributes.WEIGHTS_0");
            if (jAcc.count() != vertexCount || wAcc.count() != vertexCount) {
                throw new GLTF2Exception(ctx + " JOINTS_0/WEIGHTS_0 count mismatch");
            }
            joints = binary.readUnsignedInts(jointsIdx, "VEC4", false, ctx + ".attributes.JOINTS_0");
            weights = binary.readFloats(weightsIdx, "VEC4", ctx + ".attributes.WEIGHTS_0");
        }

        int[] rawIndices;
        @Nullable Integer indicesIdx = GLTF2JSON.optBoxedInt(primObj, "indices", ctx);
        if (indicesIdx != null) {
            rawIndices = binary.readUnsignedInts(indicesIdx, "SCALAR", true, ctx + ".indices");
            for (int i = 0; i < rawIndices.length; i++) {
                if (rawIndices[i] < 0 || rawIndices[i] >= vertexCount) {
                    throw new GLTF2Exception(ctx + ".indices[" + i + "] out of bounds: " + rawIndices[i]
                            + " (vertexCount=" + vertexCount + ")");
                }
            }
        } else {
            rawIndices = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                rawIndices[i] = i;
            }
        }

        int[] expandedIndices = expandIndices(mode, rawIndices, ctx);
        if (topology == GPUTopology.TRIANGLES) {
            int triCount = expandedIndices.length / 3;
            if (triCount > options.maxTrianglesPerPrimitive()) {
                throw new GLTF2Exception(ctx + " triangle count (" + triCount
                        + ") exceeds maxTrianglesPerPrimitive (" + options.maxTrianglesPerPrimitive() + ")");
            }
            if ((long) totalTriangles + triCount > options.maxTotalTriangles()) {
                throw new GLTF2Exception("Total triangle count exceeds maxTotalTriangles ("
                        + options.maxTotalTriangles() + ")");
            }
            totalTriangles += triCount;
        }

        float[] vertices = new float[vertexCount * Mesh3D.FLOATS_PER_VERTEX];
        for (int v = 0; v < vertexCount; v++) {
            int vo = v * Mesh3D.FLOATS_PER_VERTEX;
            int p3 = v * 3;
            vertices[vo] = positions[p3];
            vertices[vo + 1] = positions[p3 + 1];
            vertices[vo + 2] = positions[p3 + 2];
            vertices[vo + 3] = 1f;
            if (normals != null) {
                vertices[vo + 4] = normals[p3];
                vertices[vo + 5] = normals[p3 + 1];
                vertices[vo + 6] = normals[p3 + 2];
            } else {
                vertices[vo + 4] = 0f;
                vertices[vo + 5] = 1f;
                vertices[vo + 6] = 0f;
            }
            vertices[vo + 7] = 0f;
            if (uvs != null) {
                int u2 = v * 2;
                vertices[vo + 8] = uvs[u2];
                vertices[vo + 9] = uvs[u2 + 1];
            }
            vertices[vo + 10] = 0f;
            vertices[vo + 11] = 0f;
            if (colors != null) {
                int co = v * colorComponents;
                vertices[vo + 12] = colors[co];
                vertices[vo + 13] = colors[co + 1];
                vertices[vo + 14] = colors[co + 2];
                vertices[vo + 15] = colorComponents == 4 ? Math.clamp(colors[co + 3], 0f, 1f) : 1f;
            } else {
                vertices[vo + 12] = 1f;
                vertices[vo + 13] = 1f;
                vertices[vo + 14] = 1f;
                vertices[vo + 15] = 1f;
            }
        }

        Mesh3D mesh = Mesh3D.ofRaw(vertices, expandedIndices, topology);
        boolean splitForFlatNormals = normals == null && topology == GPUTopology.TRIANGLES
                && options.generateMissingNormals() && expandedIndices.length > 0;
        if (splitForFlatNormals) {
            mesh = mesh.withComputedNormals(false);
            if (joints != null && weights != null) {
                // Match duplicated flat-normal vertex ordering so skinning influences stay aligned.
                int[] expandedJoints = new int[expandedIndices.length * 4];
                float[] expandedWeights = new float[expandedIndices.length * 4];
                for (int i = 0; i < expandedIndices.length; i++) {
                    int src = expandedIndices[i] * 4;
                    int dst = i * 4;
                    System.arraycopy(joints, src, expandedJoints, dst, 4);
                    System.arraycopy(weights, src, expandedWeights, dst, 4);
                }
                joints = expandedJoints;
                weights = expandedWeights;
            }
        }

        if (tangents != null && !splitForFlatNormals) {
            mesh = mesh.withTangents(tangents);
        } else if (material.normalTexture() != null && topology == GPUTopology.TRIANGLES
                && options.generateMissingTangents()) {
            mesh = mesh.computeTangents();
        }

        return new ImportedPrimitive(mesh, material, joints, weights);
    }

    /// Expands glTF strip modes into flat triangle/line lists and validates index counts.
    private static int[] expandIndices(int mode, int[] raw, String ctx) throws GLTF2Exception {
        return switch (mode) {
            case MODE_TRIANGLES -> {
                if (raw.length % 3 != 0) {
                    throw new GLTF2Exception(ctx + " TRIANGLES index count must be divisible by 3: " + raw.length);
                }
                yield raw;
            }
            case MODE_LINES -> {
                if (raw.length % 2 != 0) {
                    throw new GLTF2Exception(ctx + " LINES index count must be divisible by 2: " + raw.length);
                }
                yield raw;
            }
            case MODE_TRIANGLE_STRIP -> {
                if (raw.length < 3) {
                    yield new int[0];
                }
                int triCount = raw.length - 2;
                int[] out = new int[triCount * 3];
                for (int i = 0; i < triCount; i++) {
                    int o = i * 3;
                    if ((i & 1) == 0) {
                        out[o] = raw[i];
                        out[o + 1] = raw[i + 1];
                        out[o + 2] = raw[i + 2];
                    } else {
                        out[o] = raw[i + 1];
                        out[o + 1] = raw[i];
                        out[o + 2] = raw[i + 2];
                    }
                }
                yield out;
            }
            case MODE_LINE_STRIP -> {
                if (raw.length < 2) {
                    yield new int[0];
                }
                int segCount = raw.length - 1;
                int[] out = new int[segCount * 2];
                for (int i = 0; i < segCount; i++) {
                    out[i * 2] = raw[i];
                    out[i * 2 + 1] = raw[i + 1];
                }
                yield out;
            }
            default -> throw new GLTF2Exception(ctx + ".mode unsupported: " + mode);
        };
    }

    /// Parses all root {@code cameras} descriptors.
    private void parseCameras() throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(root, "cameras", "root");
        if (list == null) {
            cameraTemplates = new CameraTemplate[0];
            return;
        }
        cameraTemplates = new CameraTemplate[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String ctx = "cameras[" + i + "]";
            Map<String, @Nullable Object> camObj = GLTF2JSON.asObject(list.get(i), ctx);
            String type = GLTF2JSON.requireString(camObj, "type", ctx);
            if (type.equals("perspective")) {
                Map<String, @Nullable Object> p = GLTF2JSON.requireObject(camObj, "perspective", ctx);
                float yfov = GLTF2JSON.requireFloat(p, "yfov", ctx + ".perspective");
                float znear = GLTF2JSON.requireFloat(p, "znear", ctx + ".perspective");
                float zfar = GLTF2JSON.optFloat(p, "zfar", Math.max(znear * 1000f, 1000f), ctx + ".perspective");
                if (!(znear > 0f && zfar > znear && yfov > 0f && yfov < (float) Math.PI)) {
                    throw new GLTF2Exception(ctx + ".perspective parameters out of valid range");
                }
                cameraTemplates[i] = new CameraTemplate(false, yfov, 1f, znear, zfar);
            } else if (type.equals("orthographic")) {
                Map<String, @Nullable Object> o = GLTF2JSON.requireObject(camObj, "orthographic", ctx);
                float ymag = GLTF2JSON.requireFloat(o, "ymag", ctx + ".orthographic");
                float znear = GLTF2JSON.requireFloat(o, "znear", ctx + ".orthographic");
                float zfar = GLTF2JSON.requireFloat(o, "zfar", ctx + ".orthographic");
                if (!(znear > 0f && zfar > znear && ymag > 0f)) {
                    throw new GLTF2Exception(ctx + ".orthographic parameters out of valid range");
                }
                cameraTemplates[i] = new CameraTemplate(true, (float) Math.toRadians(45.0), ymag, znear, zfar);
            } else {
                throw new GLTF2Exception(ctx + ".type unsupported: " + type);
            }
        }
    }

    /// Parses {@code extensions.KHR_lights_punctual.lights} if present.
    private void parseLights() throws GLTF2Exception {
        @Nullable Map<String, @Nullable Object> extensions = GLTF2JSON.optObject(root, "extensions", "root");
        if (extensions == null || !extensions.containsKey("KHR_lights_punctual")) {
            lightTemplates = new LightTemplate[0];
            return;
        }
        Map<String, @Nullable Object> ext = GLTF2JSON.requireObject(extensions, "KHR_lights_punctual",
                "root.extensions");
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(ext, "lights",
                "root.extensions.KHR_lights_punctual");
        if (list == null) {
            lightTemplates = new LightTemplate[0];
            return;
        }
        lightTemplates = new LightTemplate[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String ctx = "extensions.KHR_lights_punctual.lights[" + i + "]";
            Map<String, @Nullable Object> lObj = GLTF2JSON.asObject(list.get(i), ctx);
            String type = GLTF2JSON.requireString(lObj, "type", ctx);
            LightNode3D.LightKind kind = switch (type) {
                case "directional" -> LightNode3D.LightKind.DIRECTIONAL;
                case "point" -> LightNode3D.LightKind.POINT;
                case "spot" -> LightNode3D.LightKind.SPOT;
                default -> throw new GLTF2Exception(ctx + ".type unsupported: " + type);
            };
            float @Nullable [] colArr = GLTF2JSON.optFloatArray(lObj, "color", 3, ctx);
            Color color = colArr != null
                    ? Color.linearSRGB(colArr[0], colArr[1], colArr[2], 1f)
                    : Color.WHITE;
            float intensity = GLTF2JSON.optFloat(lObj, "intensity", 1.0f, ctx);
            float range = GLTF2JSON.optFloat(lObj, "range", 0.0f, ctx);
            float innerCone = 0f;
            float outerCone = (float) (Math.PI * 0.25);
            if (kind == LightNode3D.LightKind.SPOT) {
                @Nullable Map<String, @Nullable Object> spot = GLTF2JSON.optObject(lObj, "spot", ctx);
                if (spot != null) {
                    innerCone = GLTF2JSON.optFloat(spot, "innerConeAngle", 0f, ctx + ".spot");
                    outerCone = GLTF2JSON.optFloat(spot, "outerConeAngle", (float) (Math.PI * 0.25), ctx + ".spot");
                }
            }
            lightTemplates[i] = new LightTemplate(kind, color, intensity, range, innerCone, outerCone);
        }
    }

    /// Parses all nodes, assigns unique IDs, and validates iteratively that the node graph is a cycle-free forest
    /// honoring {@link GLTF2LoadOptions#maxNodeCount()} and {@link GLTF2LoadOptions#maxNodeDepth()}.
    private void parseNodesAndValidateGraph() throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(root, "nodes", "root");
        if (list == null) {
            nodeDefs = List.of();
            nodeIds = new String[0];
            nodeRawNames = new String[0];
            return;
        }
        int count = list.size();
        if (count > options.maxNodeCount()) {
            throw new GLTF2Exception("Node count (" + count + ") exceeds maxNodeCount ("
                    + options.maxNodeCount() + ")");
        }
        List<Map<String, @Nullable Object>> defs = new ArrayList<>(count);
        nodeIds = new String[count];
        nodeRawNames = new String[count];
        Set<String> usedIds = new HashSet<>(count * 2);

        for (int i = 0; i < count; i++) {
            String ctx = "nodes[" + i + "]";
            Map<String, @Nullable Object> nodeObj = GLTF2JSON.asObject(list.get(i), ctx);
            defs.add(nodeObj);
            @Nullable String name = GLTF2JSON.optString(nodeObj, "name", ctx);
            nodeRawNames[i] = name;
            String baseId = (name != null && !name.isBlank()) ? name : ("node-" + i);
            String unique = baseId;
            if (!usedIds.add(unique)) {
                unique = baseId + "#" + i;
                int suffix = 1;
                while (!usedIds.add(unique)) {
                    unique = baseId + "#" + i + "_" + suffix++;
                }
            }
            nodeIds[i] = unique;
        }
        nodeDefs = defs;

        // Validate single-parent invariant across the entire node table.
        int[] parentOf = new int[count];
        Arrays.fill(parentOf, -1);
        for (int i = 0; i < count; i++) {
            int @Nullable [] children = GLTF2JSON.optIntArray(nodeDefs.get(i), "children", "nodes[" + i + "]");
            if (children == null) {
                continue;
            }
            for (int c = 0; c < children.length; c++) {
                int childIdx = children[c];
                if (childIdx < 0 || childIdx >= count) {
                    throw new GLTF2Exception("nodes[" + i + "].children[" + c + "] out of bounds: " + childIdx);
                }
                if (childIdx == i) {
                    throw new GLTF2Exception("Cyclic node reference detected: nodes[" + i + "] references itself");
                }
                if (parentOf[childIdx] != -1) {
                    throw new GLTF2Exception("Node " + childIdx + " has multiple parents ("
                            + parentOf[childIdx] + " and " + i + ")");
                }
                parentOf[childIdx] = i;
            }
        }

        // Iterative three-color DFS detects cycles and enforces maxNodeDepth without risking StackOverflowError.
        byte[] state = new byte[count]; // 0 = unvisited, 1 = active, 2 = done
        int[] stackNode = new int[Math.max(16, Math.min(count, options.maxNodeDepth() + 2))];
        int[] stackChild = new int[stackNode.length];
        int[] stackDepth = new int[stackNode.length];

        for (int start = 0; start < count; start++) {
            if (state[start] != 0) {
                continue;
            }
            int top = 0;
            stackNode[0] = start;
            stackChild[0] = 0;
            stackDepth[0] = 1;
            state[start] = 1;

            while (top >= 0) {
                int curr = stackNode[top];
                int depth = stackDepth[top];
                if (depth > options.maxNodeDepth()) {
                    throw new GLTF2Exception("Node hierarchy depth exceeds maxNodeDepth ("
                            + options.maxNodeDepth() + ")");
                }
                int @Nullable [] children = GLTF2JSON.optIntArray(nodeDefs.get(curr), "children",
                        "nodes[" + curr + "]");
                int ci = stackChild[top];
                if (children == null || ci >= children.length) {
                    state[curr] = 2;
                    top--;
                    continue;
                }
                stackChild[top] = ci + 1;
                int next = children[ci];
                if (state[next] == 1) {
                    throw new GLTF2Exception("Cycle detected in glTF node hierarchy involving node " + next);
                }
                if (state[next] == 0) {
                    top++;
                    if (top >= stackNode.length) {
                        int grown = stackNode.length * 2;
                        stackNode = Arrays.copyOf(stackNode, grown);
                        stackChild = Arrays.copyOf(stackChild, grown);
                        stackDepth = Arrays.copyOf(stackDepth, grown);
                    }
                    stackNode[top] = next;
                    stackChild[top] = 0;
                    stackDepth[top] = depth + 1;
                    state[next] = 1;
                }
            }
        }
    }

    /// Parses all root {@code skins} into {@link Skeleton3D} records using assigned unique node IDs.
    private void parseSkins() throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(root, "skins", "root");
        if (list == null) {
            skeletons = new Skeleton3D[0];
            return;
        }
        skeletons = new Skeleton3D[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String ctx = "skins[" + i + "]";
            Map<String, @Nullable Object> skinObj = GLTF2JSON.asObject(list.get(i), ctx);
            int @Nullable [] joints = GLTF2JSON.optIntArray(skinObj, "joints", ctx);
            if (joints == null || joints.length == 0) {
                throw new GLTF2Exception(ctx + " must specify at least one joint");
            }
            if (joints.length > Skeleton3D.MAX_JOINTS) {
                throw new GLTF2Exception(ctx + " joint count (" + joints.length
                        + ") exceeds Skeleton3D.MAX_JOINTS (" + Skeleton3D.MAX_JOINTS + ")");
            }
            List<String> jointNodeIds = new ArrayList<>(joints.length);
            for (int j = 0; j < joints.length; j++) {
                int jIdx = joints[j];
                if (jIdx < 0 || jIdx >= nodeIds.length) {
                    throw new GLTF2Exception(ctx + ".joints[" + j + "] out of bounds: " + jIdx);
                }
                jointNodeIds.add(nodeIds[jIdx]);
            }

            List<Mat4> inverseBinds = new ArrayList<>(joints.length);
            @Nullable Integer ibmIdx = GLTF2JSON.optBoxedInt(skinObj, "inverseBindMatrices", ctx);
            if (ibmIdx != null) {
                Mat4[] matrices = binary.readMat4ColumnMajor(ibmIdx, ctx + ".inverseBindMatrices");
                if (matrices.length < joints.length) {
                    throw new GLTF2Exception(ctx + ".inverseBindMatrices count (" + matrices.length
                            + ") is smaller than joints count (" + joints.length + ")");
                }
                for (int j = 0; j < joints.length; j++) {
                    inverseBinds.add(matrices[j]);
                }
            } else {
                for (int j = 0; j < joints.length; j++) {
                    inverseBinds.add(Mat4.IDENTITY);
                }
            }
            @Nullable String rawName = GLTF2JSON.optString(skinObj, "name", ctx);
            String name = (rawName != null && !rawName.isBlank()) ? rawName : ("skin-" + i);
            skeletons[i] = new Skeleton3D(name, jointNodeIds, inverseBinds);
        }
    }

    /// Builds immutable {@link Group3D} scene graphs for every entry in root {@code scenes}.
    private List<Group3D> buildScenes() throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(root, "scenes", "root");
        if (list == null) {
            return List.of();
        }
        List<Group3D> scenes = new ArrayList<>(list.size());
        for (int s = 0; s < list.size(); s++) {
            String ctx = "scenes[" + s + "]";
            Map<String, @Nullable Object> sceneObj = GLTF2JSON.asObject(list.get(s), ctx);
            @Nullable String rawName = GLTF2JSON.optString(sceneObj, "name", ctx);
            String sceneId = (rawName != null && !rawName.isBlank()) ? rawName : ("scene-" + s);
            int @Nullable [] rootNodes = GLTF2JSON.optIntArray(sceneObj, "nodes", ctx);
            List<Object3D> children = new ArrayList<>();
            if (rootNodes != null) {
                Set<Integer> seenRoots = new HashSet<>(rootNodes.length * 2);
                for (int r = 0; r < rootNodes.length; r++) {
                    int nodeIdx = rootNodes[r];
                    if (nodeIdx < 0 || nodeIdx >= nodeDefs.size()) {
                        throw new GLTF2Exception(ctx + ".nodes[" + r + "] out of bounds: " + nodeIdx);
                    }
                    if (!seenRoots.add(nodeIdx)) {
                        throw new GLTF2Exception(ctx + " lists duplicate root node index: " + nodeIdx);
                    }
                    children.add(buildNode(nodeIdx));
                }
            }
            scenes.add(Group3D.of(sceneId, children));
        }
        return scenes;
    }

    /// Recursively materializes a validated glTF node (depth is already bounded by {@link #parseNodesAndValidateGraph()}).
    private Object3D buildNode(int nodeIdx) throws GLTF2Exception {
        String ctx = "nodes[" + nodeIdx + "]";
        Map<String, @Nullable Object> nodeObj = nodeDefs.get(nodeIdx);
        String id = nodeIds[nodeIdx];
        Transform3D localTransform = parseTransform(nodeObj, ctx);

        List<Object3D> childObjects = new ArrayList<>();
        int @Nullable [] childIndices = GLTF2JSON.optIntArray(nodeObj, "children", ctx);
        if (childIndices != null) {
            for (int c = 0; c < childIndices.length; c++) {
                childObjects.add(buildNode(childIndices[c]));
            }
        }

        @Nullable Integer meshIdx = GLTF2JSON.optBoxedInt(nodeObj, "mesh", ctx);
        @Nullable Integer skinIdx = GLTF2JSON.optBoxedInt(nodeObj, "skin", ctx);
        @Nullable Integer camIdx = GLTF2JSON.optBoxedInt(nodeObj, "camera", ctx);
        @Nullable Integer lightIdx = null;
        @Nullable Map<String, @Nullable Object> ext = GLTF2JSON.optObject(nodeObj, "extensions", ctx);
        if (ext != null && ext.containsKey("KHR_lights_punctual")) {
            Map<String, @Nullable Object> lExt = GLTF2JSON.requireObject(ext, "KHR_lights_punctual",
                    ctx + ".extensions");
            lightIdx = GLTF2JSON.requireInt(lExt, "light", ctx + ".extensions.KHR_lights_punctual");
        }

        @Nullable Skeleton3D skeleton = null;
        if (skinIdx != null) {
            if (skinIdx < 0 || skinIdx >= skeletons.length) {
                throw new GLTF2Exception(ctx + ".skin index out of bounds: " + skinIdx);
            }
            if (meshIdx == null) {
                throw new GLTF2Exception(ctx + " specifies skin without mesh");
            }
            skeleton = skeletons[skinIdx];
        }

        ImportedPrimitive @Nullable [] prims = null;
        if (meshIdx != null) {
            if (meshIdx < 0 || meshIdx >= meshes.length) {
                throw new GLTF2Exception(ctx + ".mesh index out of bounds: " + meshIdx);
            }
            prims = meshes[meshIdx];
        }

        @Nullable CameraTemplate cam = null;
        if (camIdx != null) {
            if (camIdx < 0 || camIdx >= cameraTemplates.length) {
                throw new GLTF2Exception(ctx + ".camera index out of bounds: " + camIdx);
            }
            cam = cameraTemplates[camIdx];
        }

        @Nullable LightTemplate light = null;
        if (lightIdx != null) {
            if (lightIdx < 0 || lightIdx >= lightTemplates.length) {
                throw new GLTF2Exception(ctx + ".extensions.KHR_lights_punctual.light out of bounds: " + lightIdx);
            }
            light = lightTemplates[lightIdx];
        }

        Object3D result;
        int attachmentCount = (prims != null ? 1 : 0) + (cam != null ? 1 : 0) + (light != null ? 1 : 0);
        if (attachmentCount == 0) {
            result = new Group3D(id, localTransform, true, true, null, childObjects);
        } else if (attachmentCount == 1 && prims != null && prims.length == 1) {
            result = createMeshNode(id, prims[0], skeleton, localTransform, childObjects, ctx);
        } else if (attachmentCount == 1 && cam != null) {
            CameraNode3D camNode = createCameraNode(id, cam, localTransform, childObjects);
            builtCameras.add(camNode);
            result = camNode;
        } else if (attachmentCount == 1 && light != null) {
            LightNode3D lightNode = createLightNode(id, light, localTransform, childObjects);
            builtLights.add(lightNode);
            result = lightNode;
        } else {
            List<Object3D> combined = new ArrayList<>();
            if (prims != null) {
                if (prims.length == 1) {
                    combined.add(createMeshNode(id + "#mesh", prims[0], skeleton,
                            Transform3D.IDENTITY, List.of(), ctx));
                } else {
                    for (int p = 0; p < prims.length; p++) {
                        combined.add(createMeshNode(id + "#prim" + p, prims[p], skeleton,
                                Transform3D.IDENTITY, List.of(), ctx));
                    }
                }
            }
            if (cam != null) {
                CameraNode3D camNode = createCameraNode(id + "#camera", cam, Transform3D.IDENTITY, List.of());
                builtCameras.add(camNode);
                combined.add(camNode);
            }
            if (light != null) {
                LightNode3D lightNode = createLightNode(id + "#light", light, Transform3D.IDENTITY, List.of());
                builtLights.add(lightNode);
                combined.add(lightNode);
            }
            combined.addAll(childObjects);
            result = new Group3D(id, localTransform, true, true, null, combined);
        }

        nodesByName.put(id, result);
        @Nullable String rawName = nodeRawNames[nodeIdx];
        if (rawName != null && !rawName.isBlank()) {
            nodesByName.putIfAbsent(rawName, result);
        }
        return result;
    }

    /// Creates a {@link MeshNode3D}, attaching a validated {@link SkinnedMesh3D} when both skin and weights exist.
    private static MeshNode3D createMeshNode(String id, ImportedPrimitive prim, @Nullable Skeleton3D skeleton,
                                             Transform3D transform, List<Object3D> children, String ctx)
            throws GLTF2Exception {
        @Nullable SkinnedMesh3D skin = null;
        if (skeleton != null && prim.jointIndices4 != null && prim.jointWeights4 != null) {
            int jointCount = skeleton.jointCount();
            for (int i = 0; i < prim.jointIndices4.length; i++) {
                int j = prim.jointIndices4[i];
                if (j < 0 || j >= jointCount) {
                    throw new GLTF2Exception(ctx + " JOINTS_0 index out of bounds for skin: " + j
                            + " (jointCount=" + jointCount + ")");
                }
            }
            skin = new SkinnedMesh3D(prim.mesh, skeleton, prim.jointIndices4, prim.jointWeights4);
        }
        return new MeshNode3D(id, prim.mesh, prim.material, transform, true, true, null, children, skin);
    }

    /// Creates a {@link CameraNode3D} from a parsed template.
    private static CameraNode3D createCameraNode(String id, CameraTemplate t, Transform3D transform,
                                                 List<Object3D> children) {
        return new CameraNode3D(id, t.orthographic, t.fovYRadians, t.orthoHalfHeight, t.near, t.far,
                transform, true, false, null, children);
    }

    /// Creates a {@link LightNode3D} from a parsed template.
    private static LightNode3D createLightNode(String id, LightTemplate t, Transform3D transform,
                                               List<Object3D> children) {
        return new LightNode3D(id, t.kind, t.color, t.intensity, t.range,
                t.innerConeRadians, t.outerConeRadians, false, transform, true, false, null, children);
    }

    /// Parses either a column-major {@code matrix} or {@code translation}/{@code rotation}/{@code scale},
    /// rejecting nodes that specify both per the glTF 2.0 specification.
    private static Transform3D parseTransform(Map<String, @Nullable Object> nodeObj, String ctx) throws GLTF2Exception {
        boolean hasMatrix = nodeObj.containsKey("matrix");
        boolean hasT = nodeObj.containsKey("translation");
        boolean hasR = nodeObj.containsKey("rotation");
        boolean hasS = nodeObj.containsKey("scale");
        if (hasMatrix && (hasT || hasR || hasS)) {
            throw new GLTF2Exception(ctx + " must not specify both 'matrix' and TRS properties");
        }
        if (hasMatrix) {
            float[] m = GLTF2JSON.optFloatArray(nodeObj, "matrix", 16, ctx);
            if (m == null) {
                throw new GLTF2Exception(ctx + ".matrix must be a 16-element array");
            }
            return Transform3D.fromMatrix(GLTF2BinaryData.columnMajorToMat4(m, 0));
        }
        Vec3 pos = Vec3.ZERO;
        if (hasT) {
            float[] t = GLTF2JSON.optFloatArray(nodeObj, "translation", 3, ctx);
            if (t != null) {
                pos = new Vec3(t[0], t[1], t[2]);
            }
        }
        Quat rot = Quat.IDENTITY;
        if (hasR) {
            float[] r = GLTF2JSON.optFloatArray(nodeObj, "rotation", 4, ctx);
            if (r != null) {
                rot = new Quat(r[0], r[1], r[2], r[3]).normalized();
            }
        }
        Vec3 scl = Vec3.ONE;
        if (hasS) {
            float[] s = GLTF2JSON.optFloatArray(nodeObj, "scale", 3, ctx);
            if (s != null) {
                scl = new Vec3(s[0], s[1], s[2]);
            }
        }
        return new Transform3D(pos, rot, scl);
    }

    /// Parses root {@code animations} into immutable {@link AnimationClip3D} records.
    private List<AnimationClip3D> parseAnimations() throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = GLTF2JSON.optArray(root, "animations", "root");
        if (list == null) {
            return List.of();
        }
        List<AnimationClip3D> clips = new ArrayList<>(list.size());
        for (int a = 0; a < list.size(); a++) {
            String ctx = "animations[" + a + "]";
            Map<String, @Nullable Object> animObj = GLTF2JSON.asObject(list.get(a), ctx);
            @Nullable String rawName = GLTF2JSON.optString(animObj, "name", ctx);
            String clipName = (rawName != null && !rawName.isBlank()) ? rawName : ("animation-" + a);

            @Nullable List<@Nullable Object> samplerList = GLTF2JSON.optArray(animObj, "samplers", ctx);
            @Nullable List<@Nullable Object> channelList = GLTF2JSON.optArray(animObj, "channels", ctx);
            if (samplerList == null || channelList == null || channelList.isEmpty()) {
                clips.add(new AnimationClip3D(clipName, 0f, List.of()));
                continue;
            }

            List<AnimationChannel3D> channels = new ArrayList<>(channelList.size());
            for (int c = 0; c < channelList.size(); c++) {
                String chCtx = ctx + ".channels[" + c + "]";
                Map<String, @Nullable Object> chObj = GLTF2JSON.asObject(channelList.get(c), chCtx);
                int samplerIdx = GLTF2JSON.requireInt(chObj, "sampler", chCtx);
                if (samplerIdx < 0 || samplerIdx >= samplerList.size()) {
                    throw new GLTF2Exception(chCtx + ".sampler index out of bounds: " + samplerIdx);
                }
                Map<String, @Nullable Object> targetObj = GLTF2JSON.requireObject(chObj, "target", chCtx);
                String path = GLTF2JSON.requireString(targetObj, "path", chCtx + ".target");
                if (path.equals("weights")) {
                    // Morph-target weight animation is not represented in oruto-3d; skip gracefully.
                    continue;
                }
                AnimationProperty property = switch (path.toLowerCase(Locale.ROOT)) {
                    case "translation" -> AnimationProperty.TRANSLATION;
                    case "rotation" -> AnimationProperty.ROTATION;
                    case "scale" -> AnimationProperty.SCALE;
                    default -> throw new GLTF2Exception(chCtx + ".target.path unsupported: " + path);
                };
                @Nullable Integer targetNodeIdx = GLTF2JSON.optBoxedInt(targetObj, "node", chCtx + ".target");
                if (targetNodeIdx == null) {
                    continue;
                }
                if (targetNodeIdx < 0 || targetNodeIdx >= nodeIds.length) {
                    throw new GLTF2Exception(chCtx + ".target.node index out of bounds: " + targetNodeIdx);
                }

                String sCtx = ctx + ".samplers[" + samplerIdx + "]";
                Map<String, @Nullable Object> sObj = GLTF2JSON.asObject(samplerList.get(samplerIdx), sCtx);
                int inputIdx = GLTF2JSON.requireInt(sObj, "input", sCtx);
                int outputIdx = GLTF2JSON.requireInt(sObj, "output", sCtx);
                @Nullable String interpStr = GLTF2JSON.optString(sObj, "interpolation", sCtx);
                AnimationInterpolation interpolation = interpStr == null
                        ? AnimationInterpolation.LINEAR
                        : switch (interpStr) {
                            case "STEP" -> AnimationInterpolation.STEP;
                            case "LINEAR" -> AnimationInterpolation.LINEAR;
                            case "CUBICSPLINE" -> AnimationInterpolation.CUBICSPLINE;
                            default -> throw new GLTF2Exception(sCtx + ".interpolation unsupported: " + interpStr);
                        };

                GLTF2BinaryData.Accessor inAcc = binary.accessor(inputIdx, sCtx + ".input");
                if (inAcc.componentType() != GLTF2BinaryData.COMPONENT_FLOAT) {
                    throw new GLTF2Exception(sCtx + ".input must use FLOAT componentType");
                }
                float[] timestamps = binary.readFloats(inputIdx, "SCALAR", sCtx + ".input");
                if (timestamps.length == 0) {
                    throw new GLTF2Exception(sCtx + ".input must contain at least one keyframe");
                }

                String expectedOutType = property == AnimationProperty.ROTATION ? "VEC4" : "VEC3";
                float[] values = binary.readFloats(outputIdx, expectedOutType, sCtx + ".output");
                int multiplier = interpolation == AnimationInterpolation.CUBICSPLINE ? 3 : 1;
                long expectedOutCount = (long) timestamps.length * multiplier;
                int actualOutCount = values.length / property.componentCount();
                if (actualOutCount != expectedOutCount) {
                    throw new GLTF2Exception(sCtx + ".output element count (" + actualOutCount
                            + ") does not match expected (" + expectedOutCount + ")");
                }

                try {
                    channels.add(new AnimationChannel3D(nodeIds[targetNodeIdx], property, interpolation,
                            timestamps, values));
                } catch (IllegalArgumentException e) {
                    throw new GLTF2Exception(chCtx + " invalid animation channel: " + e.getMessage(), e);
                }
            }
            clips.add(AnimationClip3D.of(clipName, channels));
        }
        return clips;
    }
}
