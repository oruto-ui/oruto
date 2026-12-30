package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Hardware Z-buffer depth-testing and CCW backface-culling verification on Vulkan 1.1+.
@NotNullByDefault
final class VulkanDepth3DTest {
    private static void putVertex(MemorySegment seg, int idx,
                                  float x, float y, float z,
                                  float r, float g, float b, float a) {
        long base = (long) idx * GPU3DPipelineKind.VERTEX_STRIDE_BYTES;
        seg.set(ValueLayout.JAVA_FLOAT, base, x);
        seg.set(ValueLayout.JAVA_FLOAT, base + 4, y);
        seg.set(ValueLayout.JAVA_FLOAT, base + 8, z);
        seg.set(ValueLayout.JAVA_FLOAT, base + 12, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 24, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 48, r);
        seg.set(ValueLayout.JAVA_FLOAT, base + 52, g);
        seg.set(ValueLayout.JAVA_FLOAT, base + 56, b);
        seg.set(ValueLayout.JAVA_FLOAT, base + 60, a);
    }

    private static void putIdentityUniforms(MemorySegment seg) {
        seg.fill((byte) 0);
        seg.set(ValueLayout.JAVA_FLOAT, 0, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 20, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 40, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 60, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 64, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 84, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 104, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 124, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 128, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 148, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 168, 1f);
    }

    /// Verifies intersecting tilted triangles and CCW culling on Vulkan.
    @Test void intersectingTrianglesDepthAndCull() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
        final int size = 64;
        try (var device = new VulkanGPUBackend().createDevice();
             var arena = Arena.ofConfined()) {
            assertTrue(device.capabilities().supports3DDepthPass());
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(readback);

            var colorTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "3D color"));
            var depthTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.DEPTH32_FLOAT, GPUTextureUsage.DEPTH_ATTACHMENT.mask(), "3D depth"));
            var vbuf = device.createBuffer(new GPUBufferDescriptor(
                    9L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUBufferUsage.VERTEX.mask(), true, "3D vertices"));
            var ibuf = device.createBuffer(new GPUBufferDescriptor(
                    6L * GPU3DPipelineKind.INDEX_STRIDE_BYTES, GPUBufferUsage.INDEX.mask(), true, "3D indices"));
            var ubuf = device.createBuffer(new GPUBufferDescriptor(
                    GPU3DPipelineKind.UNIFORM_SIZE_BYTES, GPUBufferUsage.UNIFORM.mask(), true, "3D uniforms"));

            var vdata = arena.allocate(9L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 16);
            putVertex(vdata, 0, -0.9f, -0.8f, 0.2f, 1f, 0f, 0f, 1f);
            putVertex(vdata, 1,  0.9f, -0.8f, 0.8f, 1f, 0f, 0f, 1f);
            putVertex(vdata, 2,  0.0f,  0.8f, 0.5f, 1f, 0f, 0f, 1f);
            putVertex(vdata, 3, -0.9f, -0.8f, 0.8f, 0f, 0f, 1f, 1f);
            putVertex(vdata, 4,  0.9f, -0.8f, 0.2f, 0f, 0f, 1f, 1f);
            putVertex(vdata, 5,  0.0f,  0.8f, 0.5f, 0f, 0f, 1f, 1f);
            putVertex(vdata, 6, -0.9f, -0.8f, 0.1f, 0f, 1f, 0f, 1f);
            putVertex(vdata, 7,  0.0f,  0.8f, 0.1f, 0f, 1f, 0f, 1f);
            putVertex(vdata, 8,  0.9f, -0.8f, 0.1f, 0f, 1f, 0f, 1f);
            vbuf.upload(vdata, 0, 0, vdata.byteSize());

            var idata = arena.allocate(6L * 4, 4);
            for (int i = 0; i < 6; i++) idata.setAtIndex(ValueLayout.JAVA_INT, i, i);
            ibuf.upload(idata, 0, 0, idata.byteSize());

            var udata = arena.allocate(GPU3DPipelineKind.UNIFORM_SIZE_BYTES, 16);
            putIdentityUniforms(udata);
            ubuf.upload(udata, 0, 0, udata.byteSize());

            var pixels = arena.allocate((long) size * size * 4, 4);
            try (var enc = device.beginFrame()) {
                var gpu3d = enc.queryCapability(GPU3DCapability.class);
                assertNotNull(gpu3d);
                gpu3d.begin3DPass(colorTex, depthTex, GPULoadOp.clear(Color.BLACK), true, 1f,
                        new GPUViewport(0, 0, size, size));
                gpu3d.drawMesh3D(GPU3DPipelineKind.MESH_UNLIT, GPUBlendState.SRC,
                        GPUDepthState.READ_WRITE_LESS, GPUCullMode.BACK, GPUTopology.TRIANGLES,
                        vbuf, 0, 6, ibuf, 0, 6, ubuf, 0, null, GPUFilterMode.LINEAR);
                gpu3d.drawMesh3D(GPU3DPipelineKind.MESH_UNLIT, GPUBlendState.SRC,
                        GPUDepthState.READ_WRITE_LESS, GPUCullMode.BACK, GPUTopology.TRIANGLES,
                        vbuf, 6 * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 3, null, 0, 0,
                        ubuf, 0, null, GPUFilterMode.LINEAR);
                gpu3d.end3DPass();
                device.submit(enc);
            }
            readback.readback(colorTex, pixels, size * 4);

            long leftOff = ((long) 46 * size + 18) * 4;
            long rightOff = ((long) 46 * size + 46) * 4;
            int lr = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff));
            int lg = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff + 1));
            int lb = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff + 2));
            int rr = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff));
            int rg = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff + 1));
            int rb = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff + 2));

            assertTrue(lr > 200 && lg < 30 && lb < 30, "Left must be RED, got RGB(" + lr + "," + lg + "," + lb + ")");
            assertTrue(rb > 200 && rg < 30 && rr < 30, "Right must be BLUE, got RGB(" + rr + "," + rg + "," + rb + ")");

            vbuf.close();
            ibuf.close();
            ubuf.close();
            depthTex.close();
            colorTex.close();
        }
    }

    /// Verifies sampling a freshly rendered color attachment inside a 3D pass with a non-zero uniform offset.
    @Test void renderTargetAlbedoTransitionAndUniformOffset() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
        final int size = 32;
        try (var device = new VulkanGPUBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(readback);
            var albedoTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(),
                    "3D albedo"));
            var colorTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "3D color"));
            var depthTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.DEPTH32_FLOAT, GPUTextureUsage.DEPTH_ATTACHMENT.mask(), "3D depth"));
            var vbuf = device.createBuffer(new GPUBufferDescriptor(
                    3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUBufferUsage.VERTEX.mask(), true, "3D verts"));
            var ubuf = device.createBuffer(new GPUBufferDescriptor(
                    512L, GPUBufferUsage.UNIFORM.mask(), true, "3D ubo offset"));

            var vdata = arena.allocate(3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 16);
            putVertex(vdata, 0, -1f, -1f, 0.5f, 1f, 1f, 1f, 1f);
            putVertex(vdata, 1,  3f, -1f, 0.5f, 1f, 1f, 1f, 1f);
            putVertex(vdata, 2, -1f,  3f, 0.5f, 1f, 1f, 1f, 1f);
            vbuf.upload(vdata, 0, 0, vdata.byteSize());

            var udata = arena.allocate(512L, 16);
            udata.fill((byte) 0);
            putIdentityUniforms(udata.asSlice(256, GPU3DPipelineKind.UNIFORM_SIZE_BYTES));
            // Enable albedoTex sampling (materialParams.z at std140 offset 15*16 + 8 = 248).
            udata.set(ValueLayout.JAVA_FLOAT, 256 + 248, 1f);
            ubuf.upload(udata, 0, 0, udata.byteSize());

            var pixels = arena.allocate((long) size * size * 4, 4);
            try (var enc = device.beginFrame()) {
                enc.beginRenderPass(albedoTex, GPULoadOp.clear(Color.srgb(0f, 1f, 0f, 1f)), new GPUViewport(0, 0, size, size));
                enc.endRenderPass();

                var gpu3d = enc.queryCapability(GPU3DCapability.class);
                assertNotNull(gpu3d);
                gpu3d.begin3DPass(colorTex, depthTex, GPULoadOp.clear(Color.BLACK), true, 1f,
                        new GPUViewport(0, 0, size, size));
                gpu3d.drawMesh3D(GPU3DPipelineKind.MESH_UNLIT, GPUBlendState.SRC,
                        GPUDepthState.READ_WRITE_LESS, GPUCullMode.NONE, GPUTopology.TRIANGLES,
                        vbuf, 0, 3, null, 0, 0, ubuf, 256, albedoTex, GPUFilterMode.NEAREST);
                gpu3d.end3DPass();
                device.submit(enc);
            }
            readback.readback(colorTex, pixels, size * 4);
            long centerOff = ((long) (size / 2) * size + (size / 2)) * 4;
            int r = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff));
            int g = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 1));
            int b = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 2));
            assertTrue(g > 200 && r < 30 && b < 30,
                    "Center must sample GREEN albedoTex, got RGB(" + r + "," + g + "," + b + ")");

            vbuf.close();
            ubuf.close();
            depthTex.close();
            colorTex.close();
            albedoTex.close();
        }
    }
}
