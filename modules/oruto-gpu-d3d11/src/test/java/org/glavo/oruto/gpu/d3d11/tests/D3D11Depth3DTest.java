package org.glavo.oruto.gpu.d3d11.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Hardware Z-buffer depth-testing and CCW backface-culling tests on Direct3D 11 (WARP or hardware).
@NotNullByDefault
final class D3D11Depth3DTest {
    /// Writes one 64-byte 3D vertex into {@code seg} at vertex index {@code idx}.
    private static void putVertex(MemorySegment seg, int idx,
                                  float x, float y, float z,
                                  float nx, float ny, float nz,
                                  float r, float g, float b, float a) {
        long base = (long) idx * GPU3DPipelineKind.VERTEX_STRIDE_BYTES;
        seg.set(ValueLayout.JAVA_FLOAT, base, x);
        seg.set(ValueLayout.JAVA_FLOAT, base + 4, y);
        seg.set(ValueLayout.JAVA_FLOAT, base + 8, z);
        seg.set(ValueLayout.JAVA_FLOAT, base + 12, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 16, nx);
        seg.set(ValueLayout.JAVA_FLOAT, base + 20, ny);
        seg.set(ValueLayout.JAVA_FLOAT, base + 24, nz);
        seg.set(ValueLayout.JAVA_FLOAT, base + 28, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 32, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 36, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 40, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 44, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 48, r);
        seg.set(ValueLayout.JAVA_FLOAT, base + 52, g);
        seg.set(ValueLayout.JAVA_FLOAT, base + 56, b);
        seg.set(ValueLayout.JAVA_FLOAT, base + 60, a);
    }

    /// Writes an identity-MVP, unlit-compatible 256-byte uniform block.
    private static void putIdentityUniforms(MemorySegment seg) {
        seg.fill((byte) 0);
        // mvp0..mvp3 = identity
        seg.set(ValueLayout.JAVA_FLOAT, 0, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 20, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 40, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 60, 1f);
        // model0..model3 = identity
        seg.set(ValueLayout.JAVA_FLOAT, 64, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 84, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 104, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 124, 1f);
        // normalMat0..normalMat2 = identity
        seg.set(ValueLayout.JAVA_FLOAT, 128, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 148, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 168, 1f);
        // lightDir, lightColor, ambientSky, ambientGround, materialParams
        seg.set(ValueLayout.JAVA_FLOAT, 176, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, 180, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, 184, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 192, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 196, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 200, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 204, 1f);
    }

    /// Verifies intersecting tilted triangles resolve per-pixel depth regardless of draw order,
    /// and verifies CCW front / CW back culling.
    @Test void intersectingTrianglesDepthAndCull() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        final int size = 64;
        try (var device = D3D11GPUBackend.createWarp();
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
            // Red triangle (CCW): closer on LEFT (z=0.2), farther on RIGHT (z=0.8).
            putVertex(vdata, 0, -0.9f, -0.8f, 0.2f, 0, 0, 1, 1f, 0f, 0f, 1f);
            putVertex(vdata, 1,  0.9f, -0.8f, 0.8f, 0, 0, 1, 1f, 0f, 0f, 1f);
            putVertex(vdata, 2,  0.0f,  0.8f, 0.5f, 0, 0, 1, 1f, 0f, 0f, 1f);
            // Blue triangle (CCW): farther on LEFT (z=0.8), closer on RIGHT (z=0.2).
            putVertex(vdata, 3, -0.9f, -0.8f, 0.8f, 0, 0, 1, 0f, 0f, 1f, 1f);
            putVertex(vdata, 4,  0.9f, -0.8f, 0.2f, 0, 0, 1, 0f, 0f, 1f, 1f);
            putVertex(vdata, 5,  0.0f,  0.8f, 0.5f, 0, 0, 1, 0f, 0f, 1f, 1f);
            // Green triangle (CW back-facing): should be culled with GPUCullMode.BACK.
            putVertex(vdata, 6, -0.9f, -0.8f, 0.1f, 0, 0, 1, 0f, 1f, 0f, 1f);
            putVertex(vdata, 7,  0.0f,  0.8f, 0.1f, 0, 0, 1, 0f, 1f, 0f, 1f);
            putVertex(vdata, 8,  0.9f, -0.8f, 0.1f, 0, 0, 1, 0f, 1f, 0f, 1f);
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
                // Draw red + blue indexed (red first, blue second) + CW green (must be culled).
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

            // Sample left side (x=18, y=46) -> RED; right side (x=46, y=46) -> BLUE.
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

    /// Verifies non-zero uniform offsets and combined VERTEX|UNIFORM buffers stage via WRITE_DISCARD.
    @Test void nonzeroUniformOffsetAndCombinedBuffer() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        final int size = 32;
        try (var device = D3D11GPUBackend.createWarp();
             var arena = Arena.ofConfined()) {
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(readback);
            var colorTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "3D ubo color"));
            var depthTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.DEPTH32_FLOAT, GPUTextureUsage.DEPTH_ATTACHMENT.mask(), "3D ubo depth"));
            var combined = device.createBuffer(new GPUBufferDescriptor(
                    512L, GPUBufferUsage.VERTEX.mask() | GPUBufferUsage.UNIFORM.mask(), true, "3D combined"));
            var vbuf = device.createBuffer(new GPUBufferDescriptor(
                    3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUBufferUsage.VERTEX.mask(), true, "3D verts"));

            var vdata = arena.allocate(3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 16);
            putVertex(vdata, 0, -1f, -1f, 0.5f, 0, 0, 1, 0f, 1f, 0f, 1f);
            putVertex(vdata, 1,  3f, -1f, 0.5f, 0, 0, 1, 0f, 1f, 0f, 1f);
            putVertex(vdata, 2, -1f,  3f, 0.5f, 0, 0, 1, 0f, 1f, 0f, 1f);
            vbuf.upload(vdata, 0, 0, vdata.byteSize());

            // Offset 0 holds zeros; valid identity sits at offset 16 (non-zero, unaligned).
            var udata = arena.allocate(512L, 16);
            udata.fill((byte) 0);
            putIdentityUniforms(udata.asSlice(16, GPU3DPipelineKind.UNIFORM_SIZE_BYTES));
            combined.upload(udata, 0, 0, udata.byteSize());

            var pixels = arena.allocate((long) size * size * 4, 4);
            try (var enc = device.beginFrame()) {
                var gpu3d = enc.queryCapability(GPU3DCapability.class);
                assertNotNull(gpu3d);
                gpu3d.begin3DPass(colorTex, depthTex, GPULoadOp.clear(Color.BLACK), true, 1f,
                        new GPUViewport(0, 0, size, size));
                gpu3d.drawMesh3D(GPU3DPipelineKind.MESH_UNLIT, GPUBlendState.SRC,
                        GPUDepthState.READ_WRITE_LESS, GPUCullMode.NONE, GPUTopology.TRIANGLES,
                        vbuf, 0, 3, null, 0, 0, combined, 16, null, GPUFilterMode.LINEAR);
                gpu3d.end3DPass();
                device.submit(enc);
            }
            readback.readback(colorTex, pixels, size * 4);
            long centerOff = ((long) (size / 2) * size + (size / 2)) * 4;
            int r = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff));
            int g = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 1));
            int b = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 2));
            assertTrue(g > 200 && r < 30 && b < 30,
                    "Center must be GREEN with offset=16 combined buffer, got RGB(" + r + "," + g + "," + b + ")");

            vbuf.close();
            combined.close();
            depthTex.close();
            colorTex.close();
        }
    }
}
