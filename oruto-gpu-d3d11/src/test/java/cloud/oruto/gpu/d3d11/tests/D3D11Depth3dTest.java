package cloud.oruto.gpu.d3d11.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.gpu.d3d11.D3D11GpuHal;
import cloud.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Hardware Z-buffer depth-testing and CCW backface-culling tests on Direct3D 11 (WARP or hardware).
@NotNullByDefault
final class D3D11Depth3dTest {
    /// Writes one 64-byte 3D vertex into {@code seg} at vertex index {@code idx}.
    private static void putVertex(MemorySegment seg, int idx,
                                  float x, float y, float z,
                                  float nx, float ny, float nz,
                                  float r, float g, float b, float a) {
        long base = (long) idx * Gpu3dPipelineKind.VERTEX_STRIDE_BYTES;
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
        if (!System.getProperty("os.name").startsWith("Windows")) return;
        final int size = 64;
        try (var device = D3D11GpuHal.createWarp();
             var arena = Arena.ofConfined()) {
            assertTrue(device.capabilities().supports3dDepthPass());
            var readback = device.queryCapability(GpuReadbackCapability.class);
            assertNotNull(readback);

            var colorTex = device.createTexture(new GpuTextureDescriptor(size, size,
                    GpuTextureFormat.RGBA8_UNORM,
                    GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.COPY_SRC.mask(),
                    "3D color"));
            var depthTex = device.createTexture(new GpuTextureDescriptor(size, size,
                    GpuTextureFormat.DEPTH32_FLOAT, GpuTextureUsage.DEPTH_ATTACHMENT.mask(), "3D depth"));
            var vbuf = device.createBuffer(new GpuBufferDescriptor(
                    9L * Gpu3dPipelineKind.VERTEX_STRIDE_BYTES, GpuBufferUsage.VERTEX.mask(), true, "3D vertices"));
            var ibuf = device.createBuffer(new GpuBufferDescriptor(
                    6L * Gpu3dPipelineKind.INDEX_STRIDE_BYTES, GpuBufferUsage.INDEX.mask(), true, "3D indices"));
            var ubuf = device.createBuffer(new GpuBufferDescriptor(
                    Gpu3dPipelineKind.UNIFORM_SIZE_BYTES, GpuBufferUsage.UNIFORM.mask(), true, "3D uniforms"));

            var vdata = arena.allocate(9L * Gpu3dPipelineKind.VERTEX_STRIDE_BYTES, 16);
            // Red triangle (CCW): closer on LEFT (z=0.2), farther on RIGHT (z=0.8).
            putVertex(vdata, 0, -0.9f, -0.8f, 0.2f, 0, 0, 1, 1f, 0f, 0f, 1f);
            putVertex(vdata, 1,  0.9f, -0.8f, 0.8f, 0, 0, 1, 1f, 0f, 0f, 1f);
            putVertex(vdata, 2,  0.0f,  0.8f, 0.5f, 0, 0, 1, 1f, 0f, 0f, 1f);
            // Blue triangle (CCW): farther on LEFT (z=0.8), closer on RIGHT (z=0.2).
            putVertex(vdata, 3, -0.9f, -0.8f, 0.8f, 0, 0, 1, 0f, 0f, 1f, 1f);
            putVertex(vdata, 4,  0.9f, -0.8f, 0.2f, 0, 0, 1, 0f, 0f, 1f, 1f);
            putVertex(vdata, 5,  0.0f,  0.8f, 0.5f, 0, 0, 1, 0f, 0f, 1f, 1f);
            // Green triangle (CW back-facing): should be culled with GpuCullMode.BACK.
            putVertex(vdata, 6, -0.9f, -0.8f, 0.1f, 0, 0, 1, 0f, 1f, 0f, 1f);
            putVertex(vdata, 7,  0.0f,  0.8f, 0.1f, 0, 0, 1, 0f, 1f, 0f, 1f);
            putVertex(vdata, 8,  0.9f, -0.8f, 0.1f, 0, 0, 1, 0f, 1f, 0f, 1f);
            vbuf.upload(vdata, 0, 0, vdata.byteSize());

            var idata = arena.allocate(6L * 4, 4);
            for (int i = 0; i < 6; i++) idata.setAtIndex(ValueLayout.JAVA_INT, i, i);
            ibuf.upload(idata, 0, 0, idata.byteSize());

            var udata = arena.allocate(Gpu3dPipelineKind.UNIFORM_SIZE_BYTES, 16);
            putIdentityUniforms(udata);
            ubuf.upload(udata, 0, 0, udata.byteSize());

            var pixels = arena.allocate((long) size * size * 4, 4);
            try (var enc = device.beginFrame()) {
                var gpu3d = enc.queryCapability(Gpu3dCapability.class);
                assertNotNull(gpu3d);
                gpu3d.begin3dPass(colorTex, depthTex, GpuLoadOp.clear(Color.BLACK), true, 1f,
                        new GpuViewport(0, 0, size, size));
                // Draw red + blue indexed (red first, blue second) + CW green (must be culled).
                gpu3d.drawMesh3d(Gpu3dPipelineKind.MESH_UNLIT, GpuBlendState.SRC,
                        GpuDepthState.READ_WRITE_LESS, GpuCullMode.BACK, GpuTopology.TRIANGLES,
                        vbuf, 0, 6, ibuf, 0, 6, ubuf, 0, null, GpuFilterMode.LINEAR);
                gpu3d.drawMesh3d(Gpu3dPipelineKind.MESH_UNLIT, GpuBlendState.SRC,
                        GpuDepthState.READ_WRITE_LESS, GpuCullMode.BACK, GpuTopology.TRIANGLES,
                        vbuf, 6 * Gpu3dPipelineKind.VERTEX_STRIDE_BYTES, 3, null, 0, 0,
                        ubuf, 0, null, GpuFilterMode.LINEAR);
                gpu3d.end3dPass();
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
}
