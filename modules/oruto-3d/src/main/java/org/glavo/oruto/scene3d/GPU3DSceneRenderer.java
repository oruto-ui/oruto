package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.spi.gpu.GPU3DCapability;
import org.glavo.oruto.spi.gpu.GPU3DPipelineKind;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUBufferUsage;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.glavo.oruto.spi.gpu.GPUViewport;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Hardware Z-buffered 3D scene renderer driving {@link GPU3DCapability} with cached mesh/texture uploads
/// and aligned 256-byte {@code Mesh3dUniforms} slots.
@NotNullByDefault
public final class GPU3DSceneRenderer implements AutoCloseable {
    /// Device bound to this cache's allocated buffers and textures.
    private final GPUDevice device;
    /// Device generation identity used to detect backend switches or device recreation.
    private final long deviceGeneration;
    /// Cached GPU vertex/index buffers keyed by {@code (meshRevisionId, baseColorRgba8)}.
    private final Map<MeshKey, CachedMesh> meshCache = new HashMap<>();
    /// Cached GPU albedo textures keyed by {@link Texture3D#id()}.
    private final Map<Long, CachedTexture> textureCache = new HashMap<>();
    /// Shared dynamic uniform buffer storing {@code N * 256} bytes for all draws in a pass.
    private @Nullable GPUBuffer uniformBuffer;
    /// Current capacity of {@link #uniformBuffer} in draw slots.
    private int uniformCapacitySlots;
    /// Reusable heap staging buffer for uniform packing.
    private byte[] uniformStageBytes = new byte[GPU3DPipelineKind.UNIFORM_SIZE_BYTES * 8];
    /// Reusable segment view wrapping {@link #uniformStageBytes}.
    private MemorySegment uniformStage = MemorySegment.ofArray(uniformStageBytes);
    /// Opaque nodes drawn before translucent nodes.
    private final List<Node3D> opaque = new ArrayList<>();
    /// Packed translucent sort keys: {@code (~floatBits(distSq) << 32) | nodeIndex} for zero-alloc back-to-front sorting.
    private long[] translucentOrder = new long[16];
    /// Active count in {@link #translucentOrder}.
    private int translucentCount;
    /// Keys touched in the latest render call for simple LRU/sweep eviction.
    private final Set<MeshKey> seenMeshes = new HashSet<>();
    /// Texture IDs touched in the latest render call.
    private final Set<Long> seenTextures = new HashSet<>();
    /// Monotonic render call counter used for deferred fence-safe cache eviction.
    private long frameCounter;
    /// Whether {@link #close()} has already released resources.
    private boolean closed;

    /// Creates a renderer bound to {@code device}.
    public GPU3DSceneRenderer(GPUDevice device) {
        this.device = Objects.requireNonNull(device);
        this.deviceGeneration = device.deviceGeneration();
    }

    /// Returns the bound {@link GPUDevice#deviceGeneration()}.
    public long deviceGeneration() {
        return deviceGeneration;
    }

    /// Records a complete hardware Z-buffered 3D render pass for {@code scene} into {@code colorTarget} and {@code depthTarget}.
    public void render(Scene3D scene, GPUCommandEncoder encoder, GPUTexture colorTarget, GPUTexture depthTarget) {
        if (closed) throw new IllegalStateException("GPU3DSceneRenderer is closed");
        Objects.requireNonNull(scene);
        Objects.requireNonNull(encoder);
        Objects.requireNonNull(colorTarget);
        Objects.requireNonNull(depthTarget);
        if (depthTarget.format() != GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Expected DEPTH32_FLOAT depth target");
        }
        int width = colorTarget.width();
        int height = colorTarget.height();
        if (depthTarget.width() != width || depthTarget.height() != height) {
            throw new IllegalArgumentException("Color and depth target dimensions must match");
        }
        @Nullable GPU3DCapability cap3d = encoder.queryCapability(GPU3DCapability.class);
        if (cap3d == null) {
            throw new UnsupportedOperationException("Active GPU backend does not support GPU3DCapability");
        }

        opaque.clear();
        translucentCount = 0;
        seenMeshes.clear();
        seenTextures.clear();
        frameCounter++;
        long completedFence = device.completedFence();

        float aspect = (float) width / (float) height;
        Mat4 vp = scene.camera().viewProjectionMatrix(aspect);
        Vec3 camPos = scene.camera().position();
        List<Node3D> nodes = scene.nodes();
        if (translucentOrder.length < nodes.size()) {
            translucentOrder = new long[nodes.size()];
        }
        for (int i = 0; i < nodes.size(); i++) {
            Node3D node = nodes.get(i);
            if (!node.visible() || node.mesh().indexCount() == 0) continue;
            if (SoftwareDrawList.isOutsideFrustum(vp, node.transform(), node.mesh().bounds())) continue;
            if (node.material().transparent()) {
                float distSq = Math.max(0f, SoftwareDrawList.distanceSquared(node, camPos));
                // Inverted nonnegative float bits sort descending by distance; node index breaks ties stably.
                translucentOrder[translucentCount++] = ((long) ~Float.floatToIntBits(distSq) << 32) | i;
            } else {
                opaque.add(node);
            }
        }
        java.util.Arrays.sort(translucentOrder, 0, translucentCount);

        int totalDraws = opaque.size() + translucentCount;
        if (totalDraws > 0) {
            ensureUniformBuffer(totalDraws);
        }

        // Upload all uniform blocks up front before opening the render pass (safe across D3D11/Vulkan/Metal/GL/WebGPU).
        LightRig3D lights = scene.lights();
        Color keyLin = lights.keyColor().toLinearSRGB();
        Color skyLin = lights.ambientSky().toLinearSRGB();
        Color gndLin = lights.ambientGround().toLinearSRGB();
        int slot = 0;
        for (int i = 0; i < opaque.size(); i++) {
            packUniform(slot++, opaque.get(i), vp, camPos, lights, keyLin, skyLin, gndLin);
        }
        for (int i = 0; i < translucentCount; i++) {
            packUniform(slot++, nodes.get((int) translucentOrder[i]), vp, camPos, lights, keyLin, skyLin, gndLin);
        }
        if (totalDraws > 0) {
            long bytes = (long) totalDraws * GPU3DPipelineKind.UNIFORM_SIZE_BYTES;
            Objects.requireNonNull(uniformBuffer).upload(uniformStage, 0L, 0L, bytes);
        }

        // Upload any missing mesh buffers and albedo textures before beginning the render pass.
        for (int i = 0; i < opaque.size(); i++) {
            prepareNodeResources(opaque.get(i), completedFence);
        }
        for (int i = 0; i < translucentCount; i++) {
            prepareNodeResources(nodes.get((int) translucentOrder[i]), completedFence);
        }
        sweepRetired(completedFence);

        GPUViewport viewport = new GPUViewport(0, 0, width, height);
        cap3d.begin3DPass(colorTarget, depthTarget, GPULoadOp.clear(scene.backgroundColor()), true, 1.0f, viewport);
        cap3d.set3DScissor(0, 0, width, height);

        GPUBuffer ubo = uniformBuffer;
        int drawSlot = 0;
        for (int i = 0; i < opaque.size(); i++) {
            drawNode(cap3d, opaque.get(i), Objects.requireNonNull(ubo), drawSlot++);
        }
        for (int i = 0; i < translucentCount; i++) {
            drawNode(cap3d, nodes.get((int) translucentOrder[i]), Objects.requireNonNull(ubo), drawSlot++);
        }
        cap3d.end3DPass();
    }

    /// Ensures the dynamic uniform buffer and heap staging array can hold at least {@code slots} 256-byte entries.
    private void ensureUniformBuffer(int slots) {
        if (uniformBuffer != null && uniformCapacitySlots >= slots) return;
        if (uniformBuffer != null) {
            uniformBuffer.close();
            uniformBuffer = null;
        }
        int nextCap = Math.max(8, Integer.highestOneBit(slots - 1) << 1);
        long byteSize = (long) nextCap * GPU3DPipelineKind.UNIFORM_SIZE_BYTES;
        uniformBuffer = device.createBuffer(new GPUBufferDescriptor(
                byteSize, GPUBufferUsage.UNIFORM.mask(), true, "Mesh3dUniforms"));
        uniformCapacitySlots = nextCap;
        if (uniformStageBytes.length < byteSize) {
            uniformStageBytes = new byte[(int) byteSize];
            uniformStage = MemorySegment.ofArray(uniformStageBytes);
        }
    }

    /// Packs one 256-byte std140 {@code Mesh3dUniforms} block matching {@code Oruto3DShaders}.
    private void packUniform(int slot, Node3D node, Mat4 vp, Vec3 camPos, LightRig3D lights,
                             Color keyLin, Color skyLin, Color gndLin) {
        long base = (long) slot * GPU3DPipelineKind.UNIFORM_SIZE_BYTES;
        Mat4 model = node.transform();
        Mat4 mvp = vp.multiply(model);
        mvp.writeRows(uniformStage, base);
        model.writeRows(uniformStage, base + 64L);
        model.writeNormalRows(uniformStage, base + 128L);
        // Pack world-space camera position in normalMat0..2.w so orthographic and perspective lighting agree.
        uniformStage.set(ValueLayout.JAVA_FLOAT_UNALIGNED, base + 140L, camPos.x());
        uniformStage.set(ValueLayout.JAVA_FLOAT_UNALIGNED, base + 156L, camPos.y());
        uniformStage.set(ValueLayout.JAVA_FLOAT_UNALIGNED, base + 172L, camPos.z());

        Vec3 lDir = lights.keyDirection();
        writeVec4(uniformStage, base + 176L, lDir.x(), lDir.y(), lDir.z(), 0f);
        writeVec4(uniformStage, base + 192L, keyLin.c0(), keyLin.c1(), keyLin.c2(), lights.keyIntensity());
        writeVec4(uniformStage, base + 208L, skyLin.c0(), skyLin.c1(), skyLin.c2(), lights.ambientIntensity());
        writeVec4(uniformStage, base + 224L, gndLin.c0(), gndLin.c1(), gndLin.c2(), 0f);

        Material3D mat = node.material();
        float useTex = mat.albedoTexture() != null ? 1f : 0f;
        writeVec4(uniformStage, base + 240L, mat.specularStrength(), mat.shininess(), useTex, mat.alphaCutoff());
    }

    /// Writes a packed {@code vec4} into {@code dst}.
    private static void writeVec4(MemorySegment dst, long offset, float x, float y, float z, float w) {
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset, x);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 4L, y);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 8L, z);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 12L, w);
    }

    /// Uploads and caches mesh buffers and albedo textures referenced by {@code node}.
    private void prepareNodeResources(Node3D node, long completedFence) {
        Mesh3D mesh = node.mesh();
        Material3D mat = node.material();
        int tintRgba = mat.baseColor().toRGBA8();
        MeshKey key = new MeshKey(mesh.revisionId(), tintRgba);
        seenMeshes.add(key);
        CachedMesh cachedMesh = meshCache.get(key);
        if (cachedMesh == null) {
            cachedMesh = uploadMesh(mesh, mat.baseColor());
            meshCache.put(key, cachedMesh);
        }
        cachedMesh.touch(frameCounter, completedFence);
        @Nullable Texture3D tex = mat.albedoTexture();
        if (tex != null) {
            seenTextures.add(tex.id());
            CachedTexture cachedTex = textureCache.get(tex.id());
            if (cachedTex == null) {
                cachedTex = uploadTexture(tex);
                textureCache.put(tex.id(), cachedTex);
            }
            cachedTex.touch(frameCounter, completedFence);
        }
    }

    /// Reclaims unused cached meshes and textures once both frame age and completed fence have safely advanced.
    private void sweepRetired(long completedFence) {
        if (meshCache.size() > seenMeshes.size()) {
            var meshIt = meshCache.entrySet().iterator();
            while (meshIt.hasNext()) {
                var entry = meshIt.next();
                CachedMesh cm = entry.getValue();
                if (!seenMeshes.contains(entry.getKey())
                        && frameCounter - cm.lastFrame >= 4L
                        && completedFence >= cm.lastSubmitCompletedFence + 3L) {
                    cm.close();
                    meshIt.remove();
                }
            }
        }
        if (textureCache.size() > seenTextures.size()) {
            var texIt = textureCache.entrySet().iterator();
            while (texIt.hasNext()) {
                var entry = texIt.next();
                CachedTexture ct = entry.getValue();
                if (!seenTextures.contains(entry.getKey())
                        && frameCounter - ct.lastFrame >= 4L
                        && completedFence >= ct.lastSubmitCompletedFence + 3L) {
                    ct.texture().close();
                    texIt.remove();
                }
            }
        }
    }

    /// Records a single indexed 3D draw command for {@code node}.
    private void drawNode(GPU3DCapability cap3d, Node3D node, GPUBuffer ubo, int slot) {
        Mesh3D mesh = node.mesh();
        Material3D mat = node.material();
        MeshKey key = new MeshKey(mesh.revisionId(), mat.baseColor().toRGBA8());
        CachedMesh cached = Objects.requireNonNull(meshCache.get(key));
        @Nullable Texture3D texAsset = mat.albedoTexture();
        @Nullable GPUTexture gpuTex = texAsset == null ? null : Objects.requireNonNull(textureCache.get(texAsset.id())).texture();
        GPUFilterMode filter = texAsset == null ? GPUFilterMode.LINEAR : texAsset.filterMode();
        GPUBlendState blend = mat.transparent() ? GPUBlendState.SRC_OVER_PREMULTIPLIED : GPUBlendState.SRC;

        cap3d.drawMesh3D(
                mat.pipelineKind(),
                blend,
                mat.depthState(),
                mat.cullMode(),
                mesh.topology(),
                cached.vertexBuffer(), 0, cached.vertexCount(),
                cached.indexBuffer(), 0, cached.indexCount(),
                ubo, slot * GPU3DPipelineKind.UNIFORM_SIZE_BYTES,
                gpuTex, filter);
    }

    /// Uploads a mesh (optionally multiplying vertex colors by {@code baseColor} when non-white).
    private CachedMesh uploadMesh(Mesh3D mesh, Color baseColor) {
        long vBytes = mesh.vertexByteSize();
        long iBytes = mesh.indexByteSize();
        GPUBuffer vb = device.createBuffer(new GPUBufferDescriptor(
                vBytes, GPUBufferUsage.VERTEX.mask(), true, "Mesh3dVB"));
        GPUBuffer ib = device.createBuffer(new GPUBufferDescriptor(
                iBytes, GPUBufferUsage.INDEX.mask(), true, "Mesh3dIB"));
        try {
            float[] vertices = mesh.vertexData();
            if (baseColor.toRGBA8() != 0xffff_ffff) {
                Color tint = baseColor.toLinearSRGB();
                // The final four lanes hold linear RGBA in the private vertex copy.
                for (int i = Mesh3D.FLOATS_PER_VERTEX - 4; i < vertices.length; i += Mesh3D.FLOATS_PER_VERTEX) {
                    vertices[i] *= tint.c0();
                    vertices[i + 1] *= tint.c1();
                    vertices[i + 2] *= tint.c2();
                    vertices[i + 3] *= tint.alpha();
                }
            }
            vb.upload(MemorySegment.ofArray(vertices), 0L, 0L, vBytes);
            ib.upload(MemorySegment.ofArray(mesh.indices()), 0L, 0L, iBytes);
            return new CachedMesh(vb, ib, mesh.vertexCount(), mesh.indexCount());
        } catch (RuntimeException | Error ex) {
            vb.close();
            ib.close();
            throw ex;
        }
    }

    /// Uploads an RGBA8 texture asset to the GPU.
    private CachedTexture uploadTexture(Texture3D texture) {
        GPUTexture gpuTex = device.createTexture(new GPUTextureDescriptor(
                texture.width(), texture.height(), GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(), "Mesh3dAlbedo"));
        try {
            byte[] raw = texture.rawPixels();
            gpuTex.uploadRegion(0, 0, texture.width(), texture.height(), MemorySegment.ofArray(raw), texture.width() * 4);
            return new CachedTexture(gpuTex);
        } catch (RuntimeException | Error ex) {
            gpuTex.close();
            throw ex;
        }
    }

    /// Drops cached meshes and textures not used in the latest scene once the caller explicitly trims.
    /// Call only after the GPU queue has drained past prior submissions.
    public void trimUnused() {
        var meshIt = meshCache.entrySet().iterator();
        while (meshIt.hasNext()) {
            var entry = meshIt.next();
            if (!seenMeshes.contains(entry.getKey())) {
                entry.getValue().close();
                meshIt.remove();
            }
        }
        var texIt = textureCache.entrySet().iterator();
        while (texIt.hasNext()) {
            var entry = texIt.next();
            if (!seenTextures.contains(entry.getKey())) {
                entry.getValue().texture().close();
                texIt.remove();
            }
        }
    }

    /// Releases all cached GPU buffers, textures, and the dynamic uniform buffer.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (CachedMesh mesh : meshCache.values()) {
            mesh.close();
        }
        meshCache.clear();
        for (CachedTexture tex : textureCache.values()) {
            tex.texture().close();
        }
        textureCache.clear();
        if (uniformBuffer != null) {
            uniformBuffer.close();
            uniformBuffer = null;
            uniformCapacitySlots = 0;
        }
    }

    /// Cache key pairing immutable mesh revision ID with tint color.
    @NotNullByDefault
    private record MeshKey(long revisionId, int tintRGBA8) {}

    /// Uploaded GPU vertex + index buffers for one mesh variant.
    @NotNullByDefault
    private static final class CachedMesh implements AutoCloseable {
        private final GPUBuffer vertexBuffer;
        private final GPUBuffer indexBuffer;
        private final int vertexCount;
        private final int indexCount;
        private long lastFrame;
        private long lastSubmitCompletedFence;

        /// Creates a tracked mesh cache entry.
        CachedMesh(GPUBuffer vertexBuffer, GPUBuffer indexBuffer, int vertexCount, int indexCount) {
            this.vertexBuffer = vertexBuffer;
            this.indexBuffer = indexBuffer;
            this.vertexCount = vertexCount;
            this.indexCount = indexCount;
        }

        GPUBuffer vertexBuffer() { return vertexBuffer; }
        GPUBuffer indexBuffer() { return indexBuffer; }
        int vertexCount() { return vertexCount; }
        int indexCount() { return indexCount; }

        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }

        /// Releases both GPU buffers.
        @Override
        public void close() {
            try (vertexBuffer; indexBuffer) {
                // Close both handles even if one throws.
            }
        }
    }

    /// Uploaded GPU albedo texture handle.
    @NotNullByDefault
    private static final class CachedTexture {
        private final GPUTexture texture;
        private long lastFrame;
        private long lastSubmitCompletedFence;

        /// Creates a tracked texture cache entry.
        CachedTexture(GPUTexture texture) {
            this.texture = texture;
        }

        GPUTexture texture() { return texture; }

        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }
    }
}
