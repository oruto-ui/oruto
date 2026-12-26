package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3d;
import org.glavo.oruto.spi.gpu.Gpu3dCapability;
import org.glavo.oruto.spi.gpu.Gpu3dPipelineKind;
import org.glavo.oruto.spi.gpu.GpuBlendState;
import org.glavo.oruto.spi.gpu.GpuBuffer;
import org.glavo.oruto.spi.gpu.GpuBufferDescriptor;
import org.glavo.oruto.spi.gpu.GpuBufferUsage;
import org.glavo.oruto.spi.gpu.GpuCommandEncoder;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuFilterMode;
import org.glavo.oruto.spi.gpu.GpuLoadOp;
import org.glavo.oruto.spi.gpu.GpuTexture;
import org.glavo.oruto.spi.gpu.GpuTextureDescriptor;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.gpu.GpuTextureUsage;
import org.glavo.oruto.spi.gpu.GpuViewport;
import java.lang.foreign.Arena;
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

/// Hardware Z-buffered 3D scene renderer driving {@link Gpu3dCapability} with cached mesh/texture uploads
/// and aligned 256-byte {@code Mesh3dUniforms} slots.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Gpu3dSceneRenderer implements AutoCloseable {
    /// Device bound to this cache's allocated buffers and textures.
    private final GpuDevice device;
    /// Device generation identity used to detect backend switches or device recreation.
    private final long deviceGeneration;
    /// Cached GPU vertex/index buffers keyed by {@code (meshRevisionId, baseColorRgba8)}.
    private final Map<MeshKey, CachedMesh> meshCache = new HashMap<>();
    /// Cached GPU albedo textures keyed by {@link Texture3d#id()}.
    private final Map<Long, CachedTexture> textureCache = new HashMap<>();
    /// Shared dynamic uniform buffer storing {@code N * 256} bytes for all draws in a pass.
    private @Nullable GpuBuffer uniformBuffer;
    /// Current capacity of {@link #uniformBuffer} in draw slots.
    private int uniformCapacitySlots;
    /// Reusable heap staging buffer for uniform packing.
    private byte[] uniformStageBytes = new byte[Gpu3dPipelineKind.UNIFORM_SIZE_BYTES * 8];
    /// Reusable segment view wrapping {@link #uniformStageBytes}.
    private MemorySegment uniformStage = MemorySegment.ofArray(uniformStageBytes);
    /// Scratch draw lists reused across frames.
    private final List<Node3d> opaque = new ArrayList<>();
    /// Translucent nodes sorted back-to-front.
    private final List<SortItem> translucent = new ArrayList<>();
    /// Keys touched in the latest render call for simple LRU/sweep eviction.
    private final Set<MeshKey> seenMeshes = new HashSet<>();
    /// Texture IDs touched in the latest render call.
    private final Set<Long> seenTextures = new HashSet<>();
    /// Monotonic render call counter used for deferred fence-safe cache eviction.
    private long frameCounter;
    /// Whether {@link #close()} has already released resources.
    private boolean closed;

    /// Creates a renderer bound to {@code device}.
    public Gpu3dSceneRenderer(GpuDevice device) {
        this.device = Objects.requireNonNull(device);
        this.deviceGeneration = device.deviceGeneration();
    }

    /// Returns the bound {@link GpuDevice#deviceGeneration()}.
    public long deviceGeneration() {
        return deviceGeneration;
    }

    /// Records a complete hardware Z-buffered 3D render pass for {@code scene} into {@code colorTarget} and {@code depthTarget}.
    public void render(Scene3d scene, GpuCommandEncoder encoder, GpuTexture colorTarget, GpuTexture depthTarget) {
        if (closed) throw new IllegalStateException("Gpu3dSceneRenderer is closed");
        Objects.requireNonNull(scene);
        Objects.requireNonNull(encoder);
        Objects.requireNonNull(colorTarget);
        Objects.requireNonNull(depthTarget);
        if (depthTarget.format() != GpuTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Expected DEPTH32_FLOAT depth target");
        }
        int width = colorTarget.width();
        int height = colorTarget.height();
        if (depthTarget.width() != width || depthTarget.height() != height) {
            throw new IllegalArgumentException("Color and depth target dimensions must match");
        }
        @Nullable Gpu3dCapability cap3d = encoder.queryCapability(Gpu3dCapability.class);
        if (cap3d == null) {
            throw new UnsupportedOperationException("Active GPU backend does not support Gpu3dCapability");
        }

        opaque.clear();
        translucent.clear();
        seenMeshes.clear();
        seenTextures.clear();
        frameCounter++;
        long completedFence = device.completedFence();

        Vec3 camPos = scene.camera().position();
        List<Node3d> nodes = scene.nodes();
        for (int i = 0; i < nodes.size(); i++) {
            Node3d node = nodes.get(i);
            if (!node.visible() || node.mesh().indexCount() == 0) continue;
            if (node.material().transparent()) {
                float distSq = node.worldBounds().center().sub(camPos).lengthSquared();
                translucent.add(new SortItem(node, distSq));
            } else {
                opaque.add(node);
            }
        }
        translucent.sort(Comparator.comparingDouble(SortItem::distSq).reversed());

        int totalDraws = opaque.size() + translucent.size();
        if (totalDraws > 0) {
            ensureUniformBuffer(totalDraws);
        }

        // Upload all uniform blocks up front before opening the render pass (safe across D3D11/Vulkan/Metal/GL/WebGPU).
        float aspect = (float) width / (float) height;
        Mat4 vp = scene.camera().viewProjectionMatrix(aspect);
        LightRig3d lights = scene.lights();
        Color keyLin = lights.keyColor().toLinearSrgb();
        Color skyLin = lights.ambientSky().toLinearSrgb();
        Color gndLin = lights.ambientGround().toLinearSrgb();
        int slot = 0;
        for (int i = 0; i < opaque.size(); i++) {
            packUniform(slot++, opaque.get(i), vp, camPos, lights, keyLin, skyLin, gndLin);
        }
        for (int i = 0; i < translucent.size(); i++) {
            packUniform(slot++, translucent.get(i).node(), vp, camPos, lights, keyLin, skyLin, gndLin);
        }
        if (totalDraws > 0) {
            long bytes = (long) totalDraws * Gpu3dPipelineKind.UNIFORM_SIZE_BYTES;
            Objects.requireNonNull(uniformBuffer).upload(uniformStage, 0L, 0L, bytes);
        }

        // Upload any missing mesh buffers and albedo textures before beginning the render pass.
        for (int i = 0; i < opaque.size(); i++) {
            prepareNodeResources(opaque.get(i), completedFence);
        }
        for (int i = 0; i < translucent.size(); i++) {
            prepareNodeResources(translucent.get(i).node(), completedFence);
        }
        sweepRetired(completedFence);

        GpuViewport viewport = new GpuViewport(0, 0, width, height);
        cap3d.begin3dPass(colorTarget, depthTarget, GpuLoadOp.clear(scene.backgroundColor()), true, 1.0f, viewport);
        cap3d.set3dScissor(0, 0, width, height);

        GpuBuffer ubo = uniformBuffer;
        int drawSlot = 0;
        for (int i = 0; i < opaque.size(); i++) {
            drawNode(cap3d, opaque.get(i), Objects.requireNonNull(ubo), drawSlot++);
        }
        for (int i = 0; i < translucent.size(); i++) {
            drawNode(cap3d, translucent.get(i).node(), Objects.requireNonNull(ubo), drawSlot++);
        }
        cap3d.end3dPass();
    }

    /// Ensures the dynamic uniform buffer and heap staging array can hold at least {@code slots} 256-byte entries.
    private void ensureUniformBuffer(int slots) {
        if (uniformBuffer != null && uniformCapacitySlots >= slots) return;
        if (uniformBuffer != null) {
            uniformBuffer.close();
            uniformBuffer = null;
        }
        int nextCap = Math.max(8, Integer.highestOneBit(slots - 1) << 1);
        long byteSize = (long) nextCap * Gpu3dPipelineKind.UNIFORM_SIZE_BYTES;
        uniformBuffer = device.createBuffer(new GpuBufferDescriptor(
                byteSize, GpuBufferUsage.UNIFORM.mask(), true, "Mesh3dUniforms"));
        uniformCapacitySlots = nextCap;
        if (uniformStageBytes.length < byteSize) {
            uniformStageBytes = new byte[(int) byteSize];
            uniformStage = MemorySegment.ofArray(uniformStageBytes);
        }
    }

    /// Packs one 256-byte std140 {@code Mesh3dUniforms} block matching {@code Oruto3dShaders}.
    private void packUniform(int slot, Node3d node, Mat4 vp, Vec3 camPos, LightRig3d lights,
                             Color keyLin, Color skyLin, Color gndLin) {
        long base = (long) slot * Gpu3dPipelineKind.UNIFORM_SIZE_BYTES;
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

        Material3d mat = node.material();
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
    private void prepareNodeResources(Node3d node, long completedFence) {
        Mesh3d mesh = node.mesh();
        Material3d mat = node.material();
        int tintRgba = mat.baseColor().toRgba8();
        MeshKey key = new MeshKey(mesh.revisionId(), tintRgba);
        seenMeshes.add(key);
        CachedMesh cachedMesh = meshCache.get(key);
        if (cachedMesh == null) {
            cachedMesh = uploadMesh(mesh, mat.baseColor());
            meshCache.put(key, cachedMesh);
        }
        cachedMesh.touch(frameCounter, completedFence);
        @Nullable Texture3d tex = mat.albedoTexture();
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
    private void drawNode(Gpu3dCapability cap3d, Node3d node, GpuBuffer ubo, int slot) {
        Mesh3d mesh = node.mesh();
        Material3d mat = node.material();
        MeshKey key = new MeshKey(mesh.revisionId(), mat.baseColor().toRgba8());
        CachedMesh cached = Objects.requireNonNull(meshCache.get(key));
        @Nullable Texture3d texAsset = mat.albedoTexture();
        @Nullable GpuTexture gpuTex = texAsset == null ? null : Objects.requireNonNull(textureCache.get(texAsset.id())).texture();
        GpuFilterMode filter = texAsset == null ? GpuFilterMode.LINEAR : texAsset.filterMode();
        GpuBlendState blend = mat.transparent() ? GpuBlendState.SRC_OVER_PREMULTIPLIED : GpuBlendState.SRC;

        cap3d.drawMesh3d(
                mat.pipelineKind(),
                blend,
                mat.depthState(),
                mat.cullMode(),
                mesh.topology(),
                cached.vertexBuffer(), 0, cached.vertexCount(),
                cached.indexBuffer(), 0, cached.indexCount(),
                ubo, slot * Gpu3dPipelineKind.UNIFORM_SIZE_BYTES,
                gpuTex, filter);
    }

    /// Uploads a mesh (optionally multiplying vertex colors by {@code baseColor} when non-white).
    private CachedMesh uploadMesh(Mesh3d mesh, Color baseColor) {
        long vBytes = mesh.vertexByteSize();
        long iBytes = mesh.indexByteSize();
        GpuBuffer vb = device.createBuffer(new GpuBufferDescriptor(
                vBytes, GpuBufferUsage.VERTEX.mask(), true, "Mesh3dVB"));
        GpuBuffer ib = device.createBuffer(new GpuBufferDescriptor(
                iBytes, GpuBufferUsage.INDEX.mask(), true, "Mesh3dIB"));
        try (var arena = Arena.ofConfined()) {
            MemorySegment vSeg = arena.allocate(vBytes, 8);
            mesh.copyVerticesTo(vSeg, 0L);
            if (baseColor.toRgba8() != 0xffff_ffff) {
                Color tint = baseColor.toLinearSrgb();
                int count = mesh.vertexCount();
                for (int i = 0; i < count; i++) {
                    long off = (long) i * Gpu3dPipelineKind.VERTEX_STRIDE_BYTES + 48L;
                    vSeg.set(ValueLayout.JAVA_FLOAT_UNALIGNED, off, vSeg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, off) * tint.c0());
                    vSeg.set(ValueLayout.JAVA_FLOAT_UNALIGNED, off + 4L, vSeg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, off + 4L) * tint.c1());
                    vSeg.set(ValueLayout.JAVA_FLOAT_UNALIGNED, off + 8L, vSeg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, off + 8L) * tint.c2());
                    vSeg.set(ValueLayout.JAVA_FLOAT_UNALIGNED, off + 12L, vSeg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, off + 12L) * tint.alpha());
                }
            }
            vb.upload(vSeg, 0L, 0L, vBytes);

            MemorySegment iSeg = arena.allocate(iBytes, 8);
            mesh.copyIndicesTo(iSeg, 0L);
            ib.upload(iSeg, 0L, 0L, iBytes);
            return new CachedMesh(vb, ib, mesh.vertexCount(), mesh.indexCount());
        } catch (RuntimeException | Error ex) {
            vb.close();
            ib.close();
            throw ex;
        }
    }

    /// Uploads an RGBA8 texture asset to the GPU.
    private CachedTexture uploadTexture(Texture3d texture) {
        GpuTexture gpuTex = device.createTexture(new GpuTextureDescriptor(
                texture.width(), texture.height(), GpuTextureFormat.RGBA8_UNORM,
                GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.COPY_DST.mask(), "Mesh3dAlbedo"));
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
    private record MeshKey(long revisionId, int tintRgba8) {}

    /// Uploaded GPU vertex + index buffers for one mesh variant.
    @NotNullByDefault
    private static final class CachedMesh implements AutoCloseable {
        private final GpuBuffer vertexBuffer;
        private final GpuBuffer indexBuffer;
        private final int vertexCount;
        private final int indexCount;
        private long lastFrame;
        private long lastSubmitCompletedFence;

        /// Creates a tracked mesh cache entry.
        CachedMesh(GpuBuffer vertexBuffer, GpuBuffer indexBuffer, int vertexCount, int indexCount) {
            this.vertexBuffer = vertexBuffer;
            this.indexBuffer = indexBuffer;
            this.vertexCount = vertexCount;
            this.indexCount = indexCount;
        }

        GpuBuffer vertexBuffer() { return vertexBuffer; }
        GpuBuffer indexBuffer() { return indexBuffer; }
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
        private final GpuTexture texture;
        private long lastFrame;
        private long lastSubmitCompletedFence;

        /// Creates a tracked texture cache entry.
        CachedTexture(GpuTexture texture) {
            this.texture = texture;
        }

        GpuTexture texture() { return texture; }

        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }
    }

    /// Distance sort wrapper for translucent nodes.
    @NotNullByDefault
    private record SortItem(Node3d node, float distSq) {}
}
