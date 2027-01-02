package org.glavo.oruto.example.gallery;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.DirectionalLight3D;
import org.glavo.oruto.scene3d.Environment3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.HemisphereLight3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.Object3D;
import org.glavo.oruto.scene3d.PBRMaterial3D;
import org.glavo.oruto.scene3d.PointLight3D;
import org.glavo.oruto.scene3d.ToneMapping3D;
import org.glavo.oruto.scene3d.gltf.GLTF2Asset;
import org.glavo.oruto.scene3d.gltf.GLTF2Exception;
import org.glavo.oruto.scene3d.gltf.GLTF2LoadOptions;
import org.glavo.oruto.scene3d.gltf.GLTF2Loader;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java programmatic GLB v2 builder and PBR studio showcase fixture loaded through {@link GLTF2Loader}.
///
/// Requires zero external disk assets, zero reflection, and zero {@code java.desktop} dependencies.
@NotNullByDefault
final class GalleryGLTFShowcase {
    /// GLB v2 container magic ({@code "glTF"} in little-endian).
    private static final int GLB_MAGIC = 0x46546C67;
    /// GLB container format version.
    private static final int GLB_VERSION = 2;
    /// GLB JSON chunk identifier ({@code "JSON"} in little-endian).
    private static final int GLB_CHUNK_JSON = 0x4E4F534A;
    /// GLB binary buffer chunk identifier ({@code "BIN\0"} in little-endian).
    private static final int GLB_CHUNK_BIN = 0x004E4942;

    /// Node name of the articulated centerpiece root group inside the loaded GLB scene.
    static final String ROOT_NODE_ID = "Centerpiece";
    /// Node name of the matte ceramic pedestal base.
    static final String PEDESTAL_NODE_ID = "Pedestal";
    /// Node name of the brushed metallic sculptural ring.
    static final String HERO_RING_NODE_ID = "HeroRing";
    /// Node name of the faceted metallic core sculpture.
    static final String CORE_SCULPTURE_NODE_ID = "CoreSculpture";
    /// Node name of the glossy satellite accent orb.
    static final String ACCENT_ORB_NODE_ID = "AccentOrb";

    /// Curated studio PBR material finishes selectable from the PiP thumbnail atlas and callout controls.
    enum MaterialPreset {
        /// Brushed studio gold finish.
        GOLD("Gold", Color.srgb(0.96f, 0.78f, 0.36f), 0.95f, 0.22f, Color.srgb(0.22f, 0.85f, 0.92f)),
        /// Anodized warm copper finish.
        COPPER("Copper", Color.srgb(0.91f, 0.50f, 0.33f), 0.92f, 0.28f, Color.srgb(0.98f, 0.76f, 0.28f)),
        /// Matte architectural ceramic finish.
        CERAMIC("Ceramic", Color.srgb(0.89f, 0.88f, 0.85f), 0.04f, 0.78f, Color.srgb(0.95f, 0.42f, 0.38f)),
        /// Satin anodized cobalt finish.
        COBALT("Cobalt", Color.srgb(0.28f, 0.56f, 0.94f), 0.84f, 0.20f, Color.srgb(0.98f, 0.84f, 0.30f));

        /// Short display label shown in badges and thumbnail captions.
        private final String label;
        /// Linear-ready sRGB base albedo color applied to the hero sculpture.
        private final Color baseColor;
        /// Metallic factor in {@code [0, 1]}.
        private final float metallic;
        /// Perceptual roughness factor in {@code [0.04, 1]}.
        private final float roughness;
        /// Accent orb emissive-tinted sRGB color complementing the main finish.
        private final Color accentColor;

        /// Creates a material preset entry.
        MaterialPreset(String label, Color baseColor, float metallic, float roughness, Color accentColor) {
            this.label = label;
            this.baseColor = baseColor;
            this.metallic = metallic;
            this.roughness = roughness;
            this.accentColor = accentColor;
        }

        /// Short display label for this preset.
        String label() {
            return label;
        }

        /// Base color for this preset.
        Color baseColor() {
            return baseColor;
        }

        /// Metallic factor for this preset.
        float metallic() {
            return metallic;
        }

        /// Roughness factor for this preset.
        float roughness() {
            return roughness;
        }

        /// Accent orb color complementing this finish.
        Color accentColor() {
            return accentColor;
        }

        /// Returns the next preset in cyclic order.
        MaterialPreset next() {
            MaterialPreset[] all = values();
            return all[(ordinal() + 1) % all.length];
        }

        /// Builds the {@link PBRMaterial3D} corresponding to this hero finish.
        PBRMaterial3D toHeroMaterial() {
            return PBRMaterial3D.builder()
                    .baseColor(baseColor)
                    .metallic(metallic)
                    .roughness(roughness)
                    .build();
        }
    }

    /// Cached GLB v2 payload constructed once per process.
    private static volatile byte @Nullable [] cachedGLB;
    /// Cached studio lighting rig with {@link Environment3D#studio()} and {@link ToneMapping3D#NEUTRAL_KHR}.
    private static volatile @Nullable LightRig3D cachedLights;

    /// Utility class only.
    private GalleryGLTFShowcase() {}

    /// Builds or retrieves the studio lighting rig with softbox IBL, shadow-casting key light, and rim fill.
    static LightRig3D studioLights() {
        @Nullable LightRig3D lights = cachedLights;
        if (lights == null) {
            lights = LightRig3D.builder()
                    .environment(Environment3D.studio())
                    .addLight(new DirectionalLight3D(
                            new Vec3(0.55f, 0.82f, 0.45f),
                            Color.srgb(1.0f, 0.97f, 0.92f),
                            1.65f,
                            true))
                    .addLight(new PointLight3D(
                            new Vec3(-2.6f, 2.2f, -2.4f),
                            Color.srgb(0.62f, 0.80f, 1.0f),
                            4.5f,
                            14f))
                    .hemisphere(new HemisphereLight3D(
                            Color.srgb(0.65f, 0.74f, 0.92f),
                            Color.srgb(0.24f, 0.22f, 0.20f),
                            0.35f))
                    .toneMapping(ToneMapping3D.NEUTRAL_KHR)
                    .build();
            cachedLights = lights;
        }
        return lights;
    }

    /// Loads the embedded multi-node metallic-roughness centerpiece through {@link GLTF2Loader#loadGLB}.
    static GLTF2Asset loadShowcaseAsset() {
        byte[] bytes = showcaseGLBBytes();
        try {
            return GLTF2Loader.loadGLB(bytes, GLTF2LoadOptions.DEFAULT);
        } catch (GLTF2Exception e) {
            throw new IllegalStateException("Failed to load embedded showcase GLB asset", e);
        }
    }

    /// Extracts the {@link #ROOT_NODE_ID} group from a loaded asset, falling back to its default scene.
    static Group3D extractCenterpiece(GLTF2Asset asset) {
        @Nullable Object3D found = asset.nodesByName().get(ROOT_NODE_ID);
        if (found instanceof Group3D group) {
            return group;
        }
        return asset.defaultScene();
    }

    /// Builds a fresh immutable {@link Group3D} scene graph applying {@code rootTransform} and {@code preset} finish.
    static Group3D buildConfiguredCenterpiece(Group3D template, Transform3D rootTransform,
                                              MaterialPreset preset, float spinRadians) {
        Group3D.Builder out = Group3D.builder(ROOT_NODE_ID).transform(rootTransform);
        Material3D heroMat = preset.toHeroMaterial().toMaterial3D();
        Material3D orbMat = PBRMaterial3D.builder()
                .baseColor(preset.accentColor())
                .metallic(0.12f)
                .roughness(0.10f)
                .emissiveColor(preset.accentColor())
                .emissiveIntensity(0.45f)
                .build()
                .toMaterial3D();

        Group3D.Builder spinGroup = Group3D.builder("SpinAssembly")
                .transform(Transform3D.ofRotation(Quat.fromAxisAngle(Vec3.UNIT_Y, spinRadians)));

        List<Object3D> children = template.children();
        for (int i = 0; i < children.size(); i++) {
            Object3D child = children.get(i);
            if (!(child instanceof MeshNode3D meshNode)) {
                continue;
            }
            String id = meshNode.id();
            Material3D mat = switch (id) {
                case HERO_RING_NODE_ID, CORE_SCULPTURE_NODE_ID -> heroMat;
                case ACCENT_ORB_NODE_ID -> orbMat;
                default -> meshNode.material();
            };
            MeshNode3D copy = MeshNode3D.of(id, meshNode.mesh(), mat, meshNode.localTransform());
            if (PEDESTAL_NODE_ID.equals(id)) {
                out.child(copy);
            } else {
                spinGroup.child(copy);
            }
        }
        return out.child(spinGroup.build()).build();
    }

    /// Approximate local-space bounding box of the centerpiece assembly centered above the ground plane.
    static AABB defaultFocusBounds() {
        return new AABB(new Vec3(-1.35f, 0f, -1.35f), new Vec3(1.35f, 2.35f, 1.35f));
    }

    /// Builds a compact single-primitive preview scene graph for a {@link Thumbnail3DAtlas} material swatch tile.
    static Group3D buildSwatchRoot(Mesh3D swatchMesh, MaterialPreset preset) {
        MeshNode3D hero = MeshNode3D.of(
                "SwatchMesh",
                swatchMesh,
                preset.toHeroMaterial().toMaterial3D(),
                Transform3D.ofTranslation(new Vec3(0f, 0.05f, 0f)));
        return Group3D.of("Swatch_" + preset.name(), List.of(hero));
    }

    /// Returns the lazily encoded GLB v2 bytes for the multi-node studio centerpiece.
    static byte[] showcaseGLBBytes() {
        byte @Nullable [] bytes = cachedGLB;
        if (bytes == null) {
            bytes = encodeShowcaseGLB();
            cachedGLB = bytes;
        }
        return bytes;
    }

    /// Encodes the multi-node articulated centerpiece meshes and metallic-roughness materials into GLB v2.
    private static byte[] encodeShowcaseGLB() {
        Mesh3D pedestal = Primitives3D.cylinder(1.08f, 1.24f, 0.34f, 32, true);
        Mesh3D heroRing = Primitives3D.torus(0.76f, 0.16f, 36, 18);
        Mesh3D core = Primitives3D.icosphere(0.42f, 2);
        Mesh3D orb = Primitives3D.uvSphere(0.18f, 20, 14);

        BinWriter bin = new BinWriter();
        MeshChunk pedestalChunk = bin.appendMesh(pedestal);
        MeshChunk ringChunk = bin.appendMesh(heroRing);
        MeshChunk coreChunk = bin.appendMesh(core);
        MeshChunk orbChunk = bin.appendMesh(orb);
        byte[] binBytes = bin.toAlignedBytes();

        StringBuilder json = new StringBuilder(2048);
        json.append('{');
        json.append("\"asset\":{\"version\":\"2.0\",\"generator\":\"Oruto GalleryGLTFShowcase\"},");
        json.append("\"scene\":0,");
        json.append("\"scenes\":[{\"name\":\"StudioScene\",\"nodes\":[0]}],");
        json.append("\"nodes\":[");
        // Node 0: root group Centerpiece
        json.append("{\"name\":\"").append(ROOT_NODE_ID).append("\",\"children\":[1,2,3,4]},");
        // Node 1: Pedestal resting directly on y = 0
        json.append("{\"name\":\"").append(PEDESTAL_NODE_ID)
                .append("\",\"mesh\":0,\"translation\":[0.0,0.17,0.0]},");
        // Node 2: HeroRing tilted above the pedestal
        json.append("{\"name\":\"").append(HERO_RING_NODE_ID)
                .append("\",\"mesh\":1,\"translation\":[0.0,1.22,0.0],\"rotation\":[0.32,0.18,0.22,0.903]},");
        // Node 3: CoreSculpture centered inside the ring
        json.append("{\"name\":\"").append(CORE_SCULPTURE_NODE_ID)
                .append("\",\"mesh\":2,\"translation\":[0.0,1.22,0.0]},");
        // Node 4: AccentOrb hovering along upper right front
        json.append("{\"name\":\"").append(ACCENT_ORB_NODE_ID)
                .append("\",\"mesh\":3,\"translation\":[0.92,1.88,0.52]}");
        json.append("],");

        json.append("\"materials\":[");
        // Material 0: Matte ceramic base
        json.append("{\"name\":\"CeramicBase\",\"pbrMetallicRoughness\":{")
                .append("\"baseColorFactor\":[0.74,0.77,0.82,1.0],")
                .append("\"metallicFactor\":0.02,\"roughnessFactor\":0.84}},");
        // Material 1: Brushed studio gold
        json.append("{\"name\":\"BrushedGold\",\"pbrMetallicRoughness\":{")
                .append("\"baseColorFactor\":[0.96,0.78,0.36,1.0],")
                .append("\"metallicFactor\":0.95,\"roughnessFactor\":0.22}},");
        // Material 2: Glossy cyan accent
        json.append("{\"name\":\"AccentTeal\",\"pbrMetallicRoughness\":{")
                .append("\"baseColorFactor\":[0.22,0.85,0.92,1.0],")
                .append("\"metallicFactor\":0.12,\"roughnessFactor\":0.10}}");
        json.append("],");

        json.append("\"meshes\":[");
        appendMeshJson(json, "PedestalMesh", 0, 0);
        json.append(',');
        appendMeshJson(json, "HeroRingMesh", 1, 1);
        json.append(',');
        appendMeshJson(json, "CoreMesh", 2, 1);
        json.append(',');
        appendMeshJson(json, "OrbMesh", 3, 2);
        json.append("],");

        json.append("\"buffers\":[{\"byteLength\":").append(binBytes.length).append("}],");

        json.append("\"bufferViews\":[");
        appendBufferViews(json, pedestalChunk, false);
        appendBufferViews(json, ringChunk, true);
        appendBufferViews(json, coreChunk, true);
        appendBufferViews(json, orbChunk, true);
        json.append("],");

        json.append("\"accessors\":[");
        appendAccessors(json, pedestalChunk, 0, false);
        appendAccessors(json, ringChunk, 4, true);
        appendAccessors(json, coreChunk, 8, true);
        appendAccessors(json, orbChunk, 12, true);
        json.append("]}");

        return packGLB(json.toString(), binBytes);
    }

    /// Appends a single-primitive mesh entry referencing 4 consecutive accessors starting at {@code meshIndex * 4}.
    private static void appendMeshJson(StringBuilder json, String name, int meshIndex, int materialIndex) {
        int base = meshIndex * 4;
        json.append("{\"name\":\"").append(name).append("\",\"primitives\":[{")
                .append("\"attributes\":{\"POSITION\":").append(base)
                .append(",\"NORMAL\":").append(base + 1)
                .append(",\"TEXCOORD_0\":").append(base + 2)
                .append("},\"indices\":").append(base + 3)
                .append(",\"material\":").append(materialIndex)
                .append("}]}");
    }

    /// Appends the 4 {@code bufferViews} entries (POSITION, NORMAL, TEXCOORD_0, INDICES) for a mesh chunk.
    private static void appendBufferViews(StringBuilder json, MeshChunk chunk, boolean comma) {
        if (comma) {
            json.append(',');
        }
        // 34962 = ARRAY_BUFFER, 34963 = ELEMENT_ARRAY_BUFFER
        json.append("{\"buffer\":0,\"byteOffset\":").append(chunk.posOffset)
                .append(",\"byteLength\":").append(chunk.posLength).append(",\"target\":34962},");
        json.append("{\"buffer\":0,\"byteOffset\":").append(chunk.normOffset)
                .append(",\"byteLength\":").append(chunk.normLength).append(",\"target\":34962},");
        json.append("{\"buffer\":0,\"byteOffset\":").append(chunk.uvOffset)
                .append(",\"byteLength\":").append(chunk.uvLength).append(",\"target\":34962},");
        json.append("{\"buffer\":0,\"byteOffset\":").append(chunk.idxOffset)
                .append(",\"byteLength\":").append(chunk.idxLength).append(",\"target\":34963}");
    }

    /// Appends the 4 {@code accessors} entries (POSITION, NORMAL, TEXCOORD_0, INDICES) for a mesh chunk.
    private static void appendAccessors(StringBuilder json, MeshChunk chunk, int baseView, boolean comma) {
        if (comma) {
            json.append(',');
        }
        // 5126 = FLOAT, 5125 = UNSIGNED_INT
        json.append("{\"bufferView\":").append(baseView)
                .append(",\"componentType\":5126,\"count\":").append(chunk.vertexCount)
                .append(",\"type\":\"VEC3\"")
                .append(",\"min\":[").append(chunk.minX).append(',').append(chunk.minY).append(',').append(chunk.minZ).append(']')
                .append(",\"max\":[").append(chunk.maxX).append(',').append(chunk.maxY).append(',').append(chunk.maxZ).append("]},");
        json.append("{\"bufferView\":").append(baseView + 1)
                .append(",\"componentType\":5126,\"count\":").append(chunk.vertexCount)
                .append(",\"type\":\"VEC3\"},");
        json.append("{\"bufferView\":").append(baseView + 2)
                .append(",\"componentType\":5126,\"count\":").append(chunk.vertexCount)
                .append(",\"type\":\"VEC2\"},");
        json.append("{\"bufferView\":").append(baseView + 3)
                .append(",\"componentType\":5125,\"count\":").append(chunk.indexCount)
                .append(",\"type\":\"SCALAR\"}");
    }

    /// Packs UTF-8 JSON and 4-byte-aligned binary payload into a valid GLB v2 byte array.
    private static byte[] packGLB(String json, byte[] binData) {
        byte[] rawJson = json.getBytes(StandardCharsets.UTF_8);
        int paddedJsonLen = (rawJson.length + 3) & ~3;
        int paddedBinLen = (binData.length + 3) & ~3;
        int totalLen = 12 + 8 + paddedJsonLen + 8 + paddedBinLen;

        ByteBuffer bb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(GLB_MAGIC);
        bb.putInt(GLB_VERSION);
        bb.putInt(totalLen);

        bb.putInt(paddedJsonLen);
        bb.putInt(GLB_CHUNK_JSON);
        bb.put(rawJson);
        for (int i = rawJson.length; i < paddedJsonLen; i++) {
            bb.put((byte) ' ');
        }

        bb.putInt(paddedBinLen);
        bb.putInt(GLB_CHUNK_BIN);
        bb.put(binData);
        for (int i = binData.length; i < paddedBinLen; i++) {
            bb.put((byte) 0);
        }
        return bb.array();
    }

    /// Metadata describing one mesh's packed slices inside the GLB binary chunk.
    @NotNullByDefault
    private record MeshChunk(
            int posOffset, int posLength,
            int normOffset, int normLength,
            int uvOffset, int uvLength,
            int idxOffset, int idxLength,
            int vertexCount, int indexCount,
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ
    ) {}

    /// Little-endian binary chunk writer extracting canonical attributes from {@link Mesh3D}.
    @NotNullByDefault
    private static final class BinWriter {
        /// Accumulated raw little-endian GLB BIN payload.
        private final ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);

        /// Appends vertex positions, normals, UVs, and uint32 indices for {@code mesh}.
        MeshChunk appendMesh(Mesh3D mesh) {
            int vc = mesh.vertexCount();
            int ic = mesh.indexCount();
            int stride = Mesh3D.FLOATS_PER_VERTEX;

            int posOffset = align4();
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            ByteBuffer posBuf = ByteBuffer.allocate(vc * 12).order(ByteOrder.LITTLE_ENDIAN);
            for (int v = 0; v < vc; v++) {
                int base = v * stride;
                float x = mesh.vertexFloat(base);
                float y = mesh.vertexFloat(base + 1);
                float z = mesh.vertexFloat(base + 2);
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
                posBuf.putFloat(x).putFloat(y).putFloat(z);
            }
            writeBytes(posBuf.array());

            int normOffset = align4();
            ByteBuffer normBuf = ByteBuffer.allocate(vc * 12).order(ByteOrder.LITTLE_ENDIAN);
            for (int v = 0; v < vc; v++) {
                int base = v * stride;
                normBuf.putFloat(mesh.vertexFloat(base + 4))
                        .putFloat(mesh.vertexFloat(base + 5))
                        .putFloat(mesh.vertexFloat(base + 6));
            }
            writeBytes(normBuf.array());

            int uvOffset = align4();
            ByteBuffer uvBuf = ByteBuffer.allocate(vc * 8).order(ByteOrder.LITTLE_ENDIAN);
            for (int v = 0; v < vc; v++) {
                int base = v * stride;
                uvBuf.putFloat(mesh.vertexFloat(base + 8))
                        .putFloat(mesh.vertexFloat(base + 9));
            }
            writeBytes(uvBuf.array());

            int idxOffset = align4();
            ByteBuffer idxBuf = ByteBuffer.allocate(ic * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < ic; i++) {
                idxBuf.putInt(mesh.indexAt(i));
            }
            writeBytes(idxBuf.array());

            return new MeshChunk(
                    posOffset, vc * 12,
                    normOffset, vc * 12,
                    uvOffset, vc * 8,
                    idxOffset, ic * 4,
                    vc, ic,
                    minX, minY, minZ,
                    maxX, maxY, maxZ);
        }

        /// Pads the stream to a 4-byte boundary and returns the resulting offset.
        private int align4() {
            int rem = out.size() & 3;
            if (rem != 0) {
                for (int i = rem; i < 4; i++) {
                    out.write(0);
                }
            }
            return out.size();
        }

        /// Appends raw bytes to the output stream.
        private void writeBytes(byte[] data) {
            out.write(data, 0, data.length);
        }

        /// Returns the complete 4-byte-aligned binary buffer.
        byte[] toAlignedBytes() {
            align4();
            return out.toByteArray();
        }
    }
}
