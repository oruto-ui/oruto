package org.glavo.oruto.spi.tests;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for programmable GPU RHI descriptors, validation helpers, and {@link MappableRingBuffer}.
@NotNullByDefault
class ProgrammableRHIValidationTest {
    /// Verifies backward-compatible 6-arg defaults and full-constructor validation on {@link GPUCapabilities}.
    @Test
    void capabilitiesDefaultsAndValidation() {
        var legacy = new GPUCapabilities(GPUBackendKind.MOCK, 4096, true, true, "LegacyAdapter", true);
        assertFalse(legacy.supportsProgrammablePipelines());
        assertFalse(legacy.supportsCompute());
        assertFalse(legacy.supportsStorageBuffers());
        assertEquals(256, legacy.minUniformBufferOffsetAlignment());
        assertEquals(1, legacy.maxColorAttachments());
        assertEquals(4, legacy.maxBindGroups());

        var full = new GPUCapabilities(
                GPUBackendKind.VULKAN, 16384, true, true, "ModernAdapter", true,
                true, true, true, 64, 4, 8);
        assertTrue(full.supportsProgrammablePipelines());
        assertTrue(full.supportsCompute());
        assertTrue(full.supportsStorageBuffers());
        assertEquals(64, full.minUniformBufferOffsetAlignment());
        assertEquals(4, full.maxColorAttachments());
        assertEquals(8, full.maxBindGroups());

        // Non-power-of-two or non-positive alignment must fail.
        assertThrows(IllegalArgumentException.class, () -> new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, false, true, "Bad", true, true, false, false, 0, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, false, true, "Bad", true, true, false, false, -64, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, false, true, "Bad", true, true, false, false, 192, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, false, true, "Bad", true, true, false, false, 256, 0, 4));
        assertThrows(IllegalArgumentException.class, () -> new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, false, true, "Bad", true, true, false, false, 256, 1, 0));
    }

    /// Verifies {@link GPUShaderProgram} defensive copying, content equality, and input validation.
    @Test
    void shaderProgramDefensiveCopyAndEquality() {
        byte[] raw = new byte[]{1, 2, 3, 4};
        var p1 = new GPUShaderProgram("vs", "key-vs", GPUShaderStage.VERTEX, "main",
                Map.of(GPUShaderFormat.SPIRV_1_3, raw));
        raw[0] = 99;
        assertEquals(1, p1.payload(GPUShaderFormat.SPIRV_1_3)[0]);
        assertTrue(p1.hasPayload(GPUShaderFormat.SPIRV_1_3));
        assertFalse(p1.hasPayload(GPUShaderFormat.WGSL));
        assertNull(p1.payload(GPUShaderFormat.WGSL));

        byte[] returned = p1.payload(GPUShaderFormat.SPIRV_1_3);
        returned[1] = 88;
        assertEquals(2, p1.payload(GPUShaderFormat.SPIRV_1_3)[1]);

        var p2 = new GPUShaderProgram("vs", "key-vs", GPUShaderStage.VERTEX, "main",
                Map.of(GPUShaderFormat.SPIRV_1_3, new byte[]{1, 2, 3, 4}));
        assertEquals(p1, p2);
        assertEquals(p1.hashCode(), p2.hashCode());

        assertThrows(IllegalArgumentException.class, () -> new GPUShaderProgram(
                " ", "k", GPUShaderStage.VERTEX, "main", Map.of(GPUShaderFormat.WGSL, new byte[]{1})));
        assertThrows(IllegalArgumentException.class, () -> new GPUShaderProgram(
                "vs", "k", GPUShaderStage.VERTEX, "main", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new GPUShaderProgram(
                "vs", "k", GPUShaderStage.VERTEX, "main", Map.of(GPUShaderFormat.WGSL, new byte[0])));
    }

    /// Verifies strict fail-fast validation on {@link GPUBindGroupDescriptor}.
    @Test
    void bindGroupDescriptorRejectsMismatches() {
        var uniformBuf = new FakeBuffer(512, GPUBufferUsage.UNIFORM.mask());
        var vertexBuf = new FakeBuffer(512, GPUBufferUsage.VERTEX.mask());
        var storageBuf = new FakeBuffer(512, GPUBufferUsage.STORAGE_READ.mask());
        var colorSampled = new FakeTexture(64, 64, GPUTextureFormat.RGBA8_UNORM, GPUTextureUsage.SAMPLED.mask());
        var colorOnlyRt = new FakeTexture(64, 64, GPUTextureFormat.RGBA8_UNORM, GPUTextureUsage.RENDER_TARGET.mask());
        var depthSampled = new FakeTexture(64, 64, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.DEPTH_ATTACHMENT.mask());
        var linearSampler = new FakeSampler(GPUSamplerDescriptor.LINEAR_CLAMP);
        var shadowSampler = new FakeSampler(GPUSamplerDescriptor.SHADOW_PCF);

        var layout = new FakeBindGroupLayout(new GPUBindGroupLayoutDescriptor("full", List.of(
                new GPUBindGroupLayoutEntry(0, GPUShaderStage.ALL_GRAPHICS_BITS, GPUBindingType.UNIFORM_BUFFER, "ubo"),
                new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT_BIT, GPUBindingType.SAMPLED_TEXTURE, "tex"),
                new GPUBindGroupLayoutEntry(2, GPUShaderStage.FRAGMENT_BIT, GPUBindingType.SAMPLER, "samp"),
                new GPUBindGroupLayoutEntry(3, GPUShaderStage.FRAGMENT_BIT, GPUBindingType.DEPTH_TEXTURE, "shadowMap"),
                new GPUBindGroupLayoutEntry(4, GPUShaderStage.FRAGMENT_BIT, GPUBindingType.COMPARISON_SAMPLER, "shadowSamp"),
                new GPUBindGroupLayoutEntry(5, GPUShaderStage.VERTEX_BIT, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "ssbo")
        )));

        var validEntries = List.<GPUBindGroupEntry>of(
                new GPUBindGroupEntry.BufferBinding(0, uniformBuf, 0, 256),
                new GPUBindGroupEntry.TextureBinding(1, colorSampled),
                new GPUBindGroupEntry.SamplerBinding(2, linearSampler),
                new GPUBindGroupEntry.TextureBinding(3, depthSampled),
                new GPUBindGroupEntry.SamplerBinding(4, shadowSampler),
                new GPUBindGroupEntry.BufferBinding(5, storageBuf, 0, 256)
        );
        assertDoesNotThrow(() -> new GPUBindGroupDescriptor("ok", layout, validEntries));

        // Entry count mismatch.
        assertThrows(IllegalArgumentException.class,
                () -> new GPUBindGroupDescriptor("short", layout, validEntries.subList(0, 5)));

        // Duplicate binding.
        var dup = new ArrayList<>(validEntries);
        dup.set(5, new GPUBindGroupEntry.BufferBinding(0, uniformBuf, 0, 256));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("dup", layout, dup));

        // Unknown binding index.
        var unknown = new ArrayList<>(validEntries);
        unknown.set(5, new GPUBindGroupEntry.BufferBinding(99, storageBuf, 0, 256));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("unk", layout, unknown));

        // Wrong resource kind (texture bound to buffer slot).
        var wrongKind = new ArrayList<>(validEntries);
        wrongKind.set(0, new GPUBindGroupEntry.TextureBinding(0, colorSampled));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("kind", layout, wrongKind));

        // Missing UNIFORM usage bit.
        var missingUbo = new ArrayList<>(validEntries);
        missingUbo.set(0, new GPUBindGroupEntry.BufferBinding(0, vertexBuf, 0, 256));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("noubo", layout, missingUbo));

        // Missing SAMPLED usage bit.
        var missingSampled = new ArrayList<>(validEntries);
        missingSampled.set(1, new GPUBindGroupEntry.TextureBinding(1, colorOnlyRt));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("nosamp", layout, missingSampled));

        // Non-depth texture on DEPTH_TEXTURE slot.
        var nonDepth = new ArrayList<>(validEntries);
        nonDepth.set(3, new GPUBindGroupEntry.TextureBinding(3, colorSampled));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("nodepth", layout, nonDepth));

        // Comparison sampler on regular SAMPLER slot.
        var cmpOnRegular = new ArrayList<>(validEntries);
        cmpOnRegular.set(2, new GPUBindGroupEntry.SamplerBinding(2, shadowSampler));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("cmp", layout, cmpOnRegular));

        // Regular sampler on COMPARISON_SAMPLER slot.
        var regOnCmp = new ArrayList<>(validEntries);
        regOnCmp.set(4, new GPUBindGroupEntry.SamplerBinding(4, linearSampler));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("reg", layout, regOnCmp));

        // Missing STORAGE_READ usage bit.
        var missingStorage = new ArrayList<>(validEntries);
        missingStorage.set(5, new GPUBindGroupEntry.BufferBinding(5, uniformBuf, 0, 256));
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("nossbo", layout, missingStorage));

        // BufferBinding overflow check.
        assertThrows(IllegalArgumentException.class,
                () -> new GPUBindGroupEntry.BufferBinding(0, uniformBuf, Long.MAX_VALUE, 16));
    }

    /// Verifies dynamic offset count, sign, alignment, and range validation in {@link GPUProgrammableValidation}.
    @Test
    void dynamicOffsetValidation() {
        var caps = new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, true, true, "ProgMock", true,
                true, false, true, 256, 4, 4);
        var vs = shader("vs", GPUShaderStage.VERTEX);
        var fs = shader("fs", GPUShaderStage.FRAGMENT);
        var dynLayout = new FakeBindGroupLayout(new GPUBindGroupLayoutDescriptor("dyn", List.of(
                new GPUBindGroupLayoutEntry(0, GPUShaderStage.VERTEX_BIT, GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "frameUbo")
        )));
        var pipeline = new GPURenderPipelineDescriptor(
                "pipe", vs, fs, List.of(), List.of(dynLayout),
                GPUTopology.TRIANGLES, GPUCullMode.BACK, GPUDepthState.DISABLED,
                List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC_OVER_PREMULTIPLIED);
        var ubo = new FakeBuffer(1024, GPUBufferUsage.UNIFORM.mask());
        var group = new FakeBindGroup(new GPUBindGroupDescriptor("g0", dynLayout,
                List.of(new GPUBindGroupEntry.BufferBinding(0, ubo, 0, 256))));

        // Valid aligned offsets spanning [0..256), [256..512), [768..1024).
        assertDoesNotThrow(() -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{0}));
        assertDoesNotThrow(() -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{256}));
        assertDoesNotThrow(() -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{768}));

        // Count mismatch.
        assertThrows(IllegalArgumentException.class,
                () -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{}));
        assertThrows(IllegalArgumentException.class,
                () -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{0, 256}));

        // Negative offset.
        assertThrows(IllegalArgumentException.class,
                () -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{-256}));

        // Misaligned offset.
        assertThrows(IllegalArgumentException.class,
                () -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{128}));

        // Out-of-bounds offset (1024 + 256 > 1024).
        assertThrows(IllegalArgumentException.class,
                () -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 0, group, new int[]{1024}));

        // Out-of-bounds group index.
        assertThrows(IllegalArgumentException.class,
                () -> GPUProgrammableValidation.validateBindGroup(caps, pipeline, 1, group, new int[]{0}));
    }

    /// Verifies depth-only pipeline acceptance and invalid pipeline combination rejections.
    @Test
    void renderPipelineValidation() {
        var vs = shader("vs", GPUShaderStage.VERTEX);
        var fs = shader("fs", GPUShaderStage.FRAGMENT);
        var attr0 = new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0);
        var attrDup = new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X2, "TEXCOORD", 0);
        var layout0 = new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(attr0));
        var layoutDup = new GPUVertexBufferLayout(8, GPUVertexStepMode.INSTANCE, List.of(attrDup));

        // Valid depth-only shadow pass pipeline.
        var shadowPipe = assertDoesNotThrow(() -> new GPURenderPipelineDescriptor(
                "shadow", vs, null, List.of(layout0), List.of(),
                GPUTopology.TRIANGLES, GPUCullMode.BACK, GPUDepthState.READ_WRITE_LESS,
                List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC));
        assertEquals(64, shadowPipe.stateCacheKey().length());
        assertEquals(shadowPipe.stateCacheKey(), shadowPipe.stateCacheKey());

        // Null fragmentShader with non-empty colorFormats must fail.
        assertThrows(IllegalArgumentException.class, () -> new GPURenderPipelineDescriptor(
                "bad-shadow", vs, null, List.of(layout0), List.of(),
                GPUTopology.TRIANGLES, GPUCullMode.BACK, GPUDepthState.READ_WRITE_LESS,
                List.of(GPUTextureFormat.RGBA8_UNORM), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC));

        // Depth test enabled with null depthFormat must fail.
        assertThrows(IllegalArgumentException.class, () -> new GPURenderPipelineDescriptor(
                "bad-depth", vs, fs, List.of(layout0), List.of(),
                GPUTopology.TRIANGLES, GPUCullMode.BACK, GPUDepthState.READ_WRITE_LESS,
                List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC));

        // Duplicate vertex attribute location across buffer slots must fail.
        assertThrows(IllegalArgumentException.class, () -> new GPURenderPipelineDescriptor(
                "dup-loc", vs, fs, List.of(layout0, layoutDup), List.of(),
                GPUTopology.TRIANGLES, GPUCullMode.BACK, GPUDepthState.DISABLED,
                List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC));

        // Wrong shader stage.
        assertThrows(IllegalArgumentException.class, () -> new GPURenderPipelineDescriptor(
                "wrong-vs", fs, fs, List.of(), List.of(),
                GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.DISABLED,
                List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC));
    }

    /// Verifies 3-frame fence recycling, non-clobbering growth when behind, burst overflow, dirty flush, and close.
    @Test
    void mappableRingBufferLifecycle() {
        var device = new FakeDevice();
        var ring = new MappableRingBuffer(device, GPUBufferUsage.UNIFORM.mask(), 256, "uboRing");
        assertEquals(3, ring.sliceCount());
        assertEquals(768L, ring.totalAllocatedBytes());
        assertEquals(-1, ring.activeSliceIndex());

        // Frame 1: two aligned allocations + incremental flush check.
        ring.beginFrame();
        int s0 = ring.activeSliceIndex();
        var a1 = ring.allocate(12, 16);
        assertEquals(0, a1.offsetBytes());
        a1.mapped().set(ValueLayout.JAVA_INT_UNALIGNED, 0, 0x11223344);
        ring.flush();

        var a2 = ring.allocate(20, 16);
        assertEquals(16, a2.offsetBytes());
        a2.mapped().set(ValueLayout.JAVA_INT_UNALIGNED, 0, 0x55667788);
        ring.endFrame(1L);

        var buf0 = (FakeBuffer) a1.buffer();
        assertEquals(2, buf0.uploads.size());
        assertEquals(new UploadRecord(0L, 12L), buf0.uploads.get(0));
        assertEquals(new UploadRecord(16L, 20L), buf0.uploads.get(1));

        // Frame 2 and Frame 3 use distinct base slices while fence is still 0.
        ring.beginFrame();
        int s1 = ring.activeSliceIndex();
        var b = ring.allocate(64, 16);
        ring.endFrame(2L);

        ring.beginFrame();
        int s2 = ring.activeSliceIndex();
        var c = ring.allocate(64, 16);
        ring.endFrame(3L);

        assertNotEquals(s0, s1);
        assertNotEquals(s1, s2);
        assertNotEquals(s0, s2);
        assertNotSame(a1.buffer(), b.buffer());
        assertNotSame(b.buffer(), c.buffer());
        assertEquals(3, ring.sliceCount());

        // Frame 4 with fence still 0 MUST NOT overwrite any in-flight slice: grows an overflow slice.
        ring.beginFrame();
        assertEquals(4, ring.sliceCount());
        var d = ring.allocate(64, 16);
        assertNotSame(a1.buffer(), d.buffer());
        assertNotSame(b.buffer(), d.buffer());
        assertNotSame(c.buffer(), d.buffer());
        ring.endFrame(4L);

        // Advance fence to 2: base slices 0 and 1 can be reused; overflow slice (fence 4) stays live.
        device.completedFence = 2L;
        ring.beginFrame();
        assertEquals(4, ring.sliceCount());
        var e = ring.allocate(64, 16);
        assertSame(a1.buffer(), e.buffer());
        ring.endFrame(5L);

        // Burst overflow inside Frame 6 exceeding slice capacity (256 bytes).
        ring.beginFrame();
        var burst1 = ring.allocate(200, 16);
        var burst2 = ring.allocate(128, 16);
        assertNotSame(burst1.buffer(), burst2.buffer());
        assertEquals(0, burst2.offsetBytes());
        assertEquals(5, ring.sliceCount());
        ring.endFrame(6L);

        // Advance fence to 6: all completed overflow slices retire back to base count of 3.
        device.completedFence = 6L;
        ring.beginFrame();
        assertEquals(3, ring.sliceCount());
        ring.endFrame(7L);

        ring.close();
        ring.close(); // Idempotent close.
        assertEquals(0, ring.sliceCount());
        assertThrows(IllegalStateException.class, ring::beginFrame);
        assertTrue(device.closedBuffers.get() >= 5);
    }

    /// Verifies {@link GPUBufferUsage#STORAGE} and {@link GPUTextureUsage#STORAGE} descriptor validation and bind-group enforcement.
    @Test
    void storageUsageAndBindGroupValidation() {
        // Usage mask validation must accept the new STORAGE bit (1 << 5 = 32) and reject unknown bits (1 << 6 = 64).
        assertDoesNotThrow(() -> new GPUBufferDescriptor(256, GPUBufferUsage.STORAGE.mask(), false, "rwSsbo"));
        assertDoesNotThrow(() -> new GPUBufferDescriptor(
                256, GPUBufferUsage.STORAGE.mask() | GPUBufferUsage.STORAGE_READ.mask(), false, "bothSsbo"));
        assertThrows(IllegalArgumentException.class, () -> new GPUBufferDescriptor(256, 1 << 6, false, "badBuf"));

        assertDoesNotThrow(() -> new GPUTextureDescriptor(
                64, 64, GPUTextureFormat.RGBA8_UNORM, GPUTextureUsage.STORAGE.mask(), "uavTex"));
        assertThrows(IllegalArgumentException.class, () -> new GPUTextureDescriptor(
                64, 64, GPUTextureFormat.RGBA8_UNORM, 1 << 6, "badTex"));

        var readOnlyBuf = new FakeBuffer(256, GPUBufferUsage.STORAGE_READ.mask());
        var rwStorageBuf = new FakeBuffer(256, GPUBufferUsage.STORAGE.mask());
        var uniformBuf = new FakeBuffer(256, GPUBufferUsage.UNIFORM.mask());
        var sampledTex = new FakeTexture(64, 64, GPUTextureFormat.RGBA8_UNORM, GPUTextureUsage.SAMPLED.mask());
        var storageTex = new FakeTexture(64, 64, GPUTextureFormat.RGBA8_UNORM, GPUTextureUsage.STORAGE.mask());
        var depthStorageTex = new FakeTexture(64, 64, GPUTextureFormat.DEPTH32_FLOAT, GPUTextureUsage.STORAGE.mask());

        var layout = new FakeBindGroupLayout(new GPUBindGroupLayoutDescriptor("compute", List.of(
                new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "inBuf"),
                new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_BUFFER, "outBuf"),
                new GPUBindGroupLayoutEntry(2, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_TEXTURE, "outTex")
        )));

        // READ_ONLY_STORAGE_BUFFER accepts both STORAGE_READ and STORAGE.
        assertDoesNotThrow(() -> new GPUBindGroupDescriptor("ro-sr", layout, List.of(
                new GPUBindGroupEntry.BufferBinding(0, readOnlyBuf, 0, 256),
                new GPUBindGroupEntry.BufferBinding(1, rwStorageBuf, 0, 256),
                new GPUBindGroupEntry.TextureBinding(2, storageTex)
        )));
        assertDoesNotThrow(() -> new GPUBindGroupDescriptor("ro-rw", layout, List.of(
                new GPUBindGroupEntry.BufferBinding(0, rwStorageBuf, 0, 256),
                new GPUBindGroupEntry.BufferBinding(1, rwStorageBuf, 0, 256),
                new GPUBindGroupEntry.TextureBinding(2, storageTex)
        )));

        // READ_ONLY_STORAGE_BUFFER still rejects non-storage buffers.
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("ro-bad", layout, List.of(
                new GPUBindGroupEntry.BufferBinding(0, uniformBuf, 0, 256),
                new GPUBindGroupEntry.BufferBinding(1, rwStorageBuf, 0, 256),
                new GPUBindGroupEntry.TextureBinding(2, storageTex)
        )));

        // STORAGE_BUFFER requires STORAGE (STORAGE_READ alone is insufficient).
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("rw-ro", layout, List.of(
                new GPUBindGroupEntry.BufferBinding(0, readOnlyBuf, 0, 256),
                new GPUBindGroupEntry.BufferBinding(1, readOnlyBuf, 0, 256),
                new GPUBindGroupEntry.TextureBinding(2, storageTex)
        )));

        // STORAGE_TEXTURE requires STORAGE usage.
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("tex-nos", layout, List.of(
                new GPUBindGroupEntry.BufferBinding(0, readOnlyBuf, 0, 256),
                new GPUBindGroupEntry.BufferBinding(1, rwStorageBuf, 0, 256),
                new GPUBindGroupEntry.TextureBinding(2, sampledTex)
        )));

        // STORAGE_TEXTURE rejects DEPTH32_FLOAT.
        assertThrows(IllegalArgumentException.class, () -> new GPUBindGroupDescriptor("tex-depth", layout, List.of(
                new GPUBindGroupEntry.BufferBinding(0, readOnlyBuf, 0, 256),
                new GPUBindGroupEntry.BufferBinding(1, rwStorageBuf, 0, 256),
                new GPUBindGroupEntry.TextureBinding(2, depthStorageTex)
        )));
    }

    /// Verifies {@link GPUComputePipelineDescriptor} stage check, defensive copy, and deterministic cache key.
    @Test
    void computePipelineDescriptorAndCacheKey() {
        var cs = shader("cs", GPUShaderStage.COMPUTE);
        var fs = shader("fs", GPUShaderStage.FRAGMENT);
        var layout = new FakeBindGroupLayout(new GPUBindGroupLayoutDescriptor("cs-g0", List.of(
                new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_BUFFER, "data")
        )));

        var mutableLayouts = new ArrayList<GPUBindGroupLayout>(List.of(layout));
        var desc = new GPUComputePipelineDescriptor("compute-pipe", cs, mutableLayouts);
        mutableLayouts.clear();
        assertEquals(1, desc.bindGroupLayouts().size());
        assertThrows(UnsupportedOperationException.class, () -> desc.bindGroupLayouts().clear());

        String key1 = desc.stateCacheKey();
        assertEquals(64, key1.length());
        assertEquals(key1, new GPUComputePipelineDescriptor("other-label", cs, List.of(layout)).stateCacheKey());

        var csOther = new GPUShaderProgram("cs2", "key-cs2", GPUShaderStage.COMPUTE, "main",
                Map.of(GPUShaderFormat.SPIRV_1_3, new byte[]{1, 2, 3, 4}));
        assertNotEquals(key1, new GPUComputePipelineDescriptor("compute-pipe", csOther, List.of(layout)).stateCacheKey());
        assertNotEquals(key1, new GPUComputePipelineDescriptor("compute-pipe", cs, List.of()).stateCacheKey());

        assertEquals(1, desc.workgroupSizeX());
        assertEquals(1, desc.workgroupSizeY());
        assertEquals(1, desc.workgroupSizeZ());
        var wgDesc = new GPUComputePipelineDescriptor("wg", cs, List.of(layout), 8, 8, 1);
        assertEquals(8, wgDesc.workgroupSizeX());
        assertEquals(8, wgDesc.workgroupSizeY());
        assertEquals(1, wgDesc.workgroupSizeZ());
        assertNotEquals(key1, wgDesc.stateCacheKey());
        assertThrows(IllegalArgumentException.class,
                () -> new GPUComputePipelineDescriptor("bad-wg-x", cs, List.of(), 0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new GPUComputePipelineDescriptor("bad-wg-y", cs, List.of(), 1, 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new GPUComputePipelineDescriptor("bad-wg-z", cs, List.of(), 1, 1, -4));

        assertThrows(IllegalArgumentException.class,
                () -> new GPUComputePipelineDescriptor("bad-stage", fs, List.of()));
    }

    /// Verifies compute validation helpers and default unsupported/no-op interface methods.
    @Test
    void computeValidationHelpers() {
        var noComputeCaps = new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, true, true, "NoCompute", true,
                true, false, true, 256, 4, 2);
        var computeCaps = new GPUCapabilities(
                GPUBackendKind.VULKAN, 16384, true, true, "ComputeMock", true,
                true, true, true, 256, 4, 2);

        var cs = shader("cs", GPUShaderStage.COMPUTE);
        var dynLayout = new FakeBindGroupLayout(new GPUBindGroupLayoutDescriptor("cs-dyn", List.of(
                new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT, GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "params")
        )));
        var pipeline = new GPUComputePipelineDescriptor("cs-pipe", cs, List.of(dynLayout));
        var tooManyLayouts = new GPUComputePipelineDescriptor("cs-many", cs, List.of(dynLayout, dynLayout, dynLayout));

        assertThrows(UnsupportedOperationException.class,
                () -> GPUProgrammableValidation.validateComputeSupport(noComputeCaps));
        assertThrows(UnsupportedOperationException.class,
                () -> GPUProgrammableValidation.validateComputePipeline(noComputeCaps, pipeline));

        assertDoesNotThrow(() -> GPUProgrammableValidation.validateComputeSupport(computeCaps));
        assertDoesNotThrow(() -> GPUProgrammableValidation.validateComputePipeline(computeCaps, pipeline));
        assertThrows(IllegalArgumentException.class,
                () -> GPUProgrammableValidation.validateComputePipeline(computeCaps, tooManyLayouts));

        var ubo = new FakeBuffer(512, GPUBufferUsage.UNIFORM.mask());
        var group = new FakeBindGroup(new GPUBindGroupDescriptor("cs-g0", dynLayout,
                List.of(new GPUBindGroupEntry.BufferBinding(0, ubo, 0, 256))));
        assertDoesNotThrow(() -> GPUProgrammableValidation.validateComputeBindGroup(
                computeCaps, pipeline, 0, group, new int[]{256}));
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateComputeBindGroup(
                computeCaps, pipeline, 0, group, new int[]{128}));
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateComputeBindGroup(
                computeCaps, pipeline, 0, group, new int[]{512}));
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateComputeBindGroup(
                computeCaps, pipeline, 1, group, new int[]{0}));

        assertDoesNotThrow(() -> GPUProgrammableValidation.validateDispatch(0, 0, 0));
        assertDoesNotThrow(() -> GPUProgrammableValidation.validateDispatch(8, 4, 1));
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateDispatch(-1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateDispatch(1, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateDispatch(1, 1, -1));

        // Verify default methods on GPUProgrammableDevice and GPUProgrammableEncoder.
        var defaultDevice = new DefaultProgrammableDevice();
        assertThrows(UnsupportedOperationException.class, () -> defaultDevice.createComputePipeline(pipeline));
        var defaultEncoder = new DefaultProgrammableEncoder();
        assertThrows(UnsupportedOperationException.class, () -> defaultEncoder.beginComputePass("c"));
        assertThrows(UnsupportedOperationException.class, () -> defaultEncoder.dispatchWorkgroups(1, 1, 1));
        assertThrows(UnsupportedOperationException.class, defaultEncoder::endComputePass);
        assertDoesNotThrow(() -> defaultEncoder.memoryBarrier(GPUBarrierScope.COMPUTE_TO_GRAPHICS));
    }

    /// Verifies {@link RenderGraphStats} validation, defensive copying, and helper methods.
    @Test
    void renderGraphStatsValidation() {
        assertEquals(0, RenderGraphStats.EMPTY.totalPasses());
        assertEquals(0, RenderGraphStats.EMPTY.executedPasses());
        assertTrue(RenderGraphStats.EMPTY.passNames().isEmpty());
        assertTrue(RenderGraphStats.EMPTY.resourceEdges().isEmpty());

        var passNames = new ArrayList<>(List.of("shadow", "blur", "composite"));
        var edges = new ArrayList<>(List.of("shadow->composite", "blur->composite"));
        var stats = new RenderGraphStats(4, 1, 3, 1, 8_388_608L, passNames, edges);
        passNames.clear();
        edges.clear();
        assertEquals(3, stats.executedPasses());
        assertEquals(3, stats.passNames().size());
        assertEquals(2, stats.resourceEdges().size());
        assertThrows(UnsupportedOperationException.class, () -> stats.passNames().clear());
        assertThrows(UnsupportedOperationException.class, () -> stats.resourceEdges().clear());

        assertThrows(IllegalArgumentException.class, () -> new RenderGraphStats(-1, 0, 0, 0, 0L, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RenderGraphStats(2, -1, 0, 0, 0L, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RenderGraphStats(2, 3, 0, 0, 0L, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RenderGraphStats(1, 0, -1, 0, 0L, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RenderGraphStats(1, 0, 1, -1, 0L, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RenderGraphStats(1, 0, 1, 2, 0L, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RenderGraphStats(1, 0, 1, 1, -1L, List.of(), List.of()));
    }

    /// Minimal stub verifying default compute methods on {@link GPUProgrammableDevice}.
    @NotNullByDefault
    private static final class DefaultProgrammableDevice implements GPUProgrammableDevice {
        @Override public GPUSampler createSampler(GPUSamplerDescriptor descriptor) { throw new UnsupportedOperationException(); }
        @Override public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) { throw new UnsupportedOperationException(); }
        @Override public GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor) { throw new UnsupportedOperationException(); }
        @Override public GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor) { throw new UnsupportedOperationException(); }
    }

    /// Minimal stub verifying default compute and barrier methods on {@link GPUProgrammableEncoder}.
    @NotNullByDefault
    private static final class DefaultProgrammableEncoder implements GPUProgrammableEncoder {
        @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {}
        @Override public void setPipeline(GPURenderPipeline pipeline) {}
        @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {}
        @Override public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {}
        @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {}
        @Override public void setScissor(int x, int y, int width, int height) {}
        @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {}
        @Override public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {}
        @Override public void endProgrammableRenderPass() {}
    }

    /// Creates a minimal valid {@link GPUShaderProgram} for validation tests.
    private static GPUShaderProgram shader(String name, GPUShaderStage stage) {
        return new GPUShaderProgram(name, "key-" + name, stage, "main",
                Map.of(GPUShaderFormat.SPIRV_1_3, new byte[]{1, 2, 3, 4}));
    }

    /// Recorded buffer upload span.
    @NotNullByDefault
    private record UploadRecord(long dstOffset, long lengthBytes) {}

    /// Minimal fake buffer tracking uploads and close state.
    @NotNullByDefault
    private static final class FakeBuffer implements GPUBuffer {
        final long byteSize;
        final int usageMask;
        final List<UploadRecord> uploads = new ArrayList<>();
        final @Nullable AtomicInteger closedCounter;
        boolean closed;

        FakeBuffer(long byteSize, int usageMask) {
            this(byteSize, usageMask, null);
        }

        FakeBuffer(long byteSize, int usageMask, @Nullable AtomicInteger closedCounter) {
            this.byteSize = byteSize;
            this.usageMask = usageMask;
            this.closedCounter = closedCounter;
        }

        @Override public long byteSize() { return byteSize; }
        @Override public int usageMask() { return usageMask; }
        @Override public void upload(MemorySegment source, long srcOffset, long dstOffset, long lengthBytes) {
            uploads.add(new UploadRecord(dstOffset, lengthBytes));
        }
        @Override public void close() {
            if (!closed) {
                closed = true;
                if (closedCounter != null) closedCounter.incrementAndGet();
            }
        }
    }

    /// Minimal fake texture.
    @NotNullByDefault
    private record FakeTexture(int width, int height, GPUTextureFormat format, int usageMask) implements GPUTexture {
        @Override public void uploadRegion(int x, int y, int width, int height, MemorySegment pixels, int rowStrideBytes) {}
        @Override public void close() {}
    }

    /// Minimal fake sampler.
    @NotNullByDefault
    private record FakeSampler(GPUSamplerDescriptor descriptor) implements GPUSampler {
        @Override public void close() {}
    }

    /// Minimal fake bind-group layout.
    @NotNullByDefault
    private record FakeBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) implements GPUBindGroupLayout {
        @Override public void close() {}
    }

    /// Minimal fake bind group.
    @NotNullByDefault
    private record FakeBindGroup(GPUBindGroupDescriptor descriptor) implements GPUBindGroup {
        @Override public void close() {}
    }

    /// Minimal fake GPU device for {@link MappableRingBuffer} fence tests.
    @NotNullByDefault
    private static final class FakeDevice implements GPUDevice {
        final GPUCapabilities caps = new GPUCapabilities(
                GPUBackendKind.MOCK, 4096, true, true, "FakeRing", true,
                true, false, false, 256, 4, 4);
        final AtomicInteger closedBuffers = new AtomicInteger();
        long completedFence;

        @Override public long deviceGeneration() { return 1L; }
        @Override public QueueKey primaryQueue() { return new QueueKey(1L, 0); }
        @Override public GPUCapabilities capabilities() { return caps; }
        @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
            return new FakeBuffer(descriptor.byteSize(), descriptor.usageMask(), closedBuffers);
        }
        @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
            throw new UnsupportedOperationException();
        }
        @Override public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
            throw new UnsupportedOperationException();
        }
        @Override public GPUCommandEncoder beginFrame() { throw new UnsupportedOperationException(); }
        @Override public long submit(GPUCommandEncoder encoder) { throw new UnsupportedOperationException(); }
        @Override public long completedFence() { return completedFence; }
        @Override public boolean isLost() { return false; }
        @Override public void close() {}
    }
}
