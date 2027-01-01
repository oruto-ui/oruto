package org.glavo.oruto.gpu.gl.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.gl.GLProfile;
import org.glavo.oruto.gpu.gl.OpenGLBackend;
import org.glavo.oruto.gpu.gl.internal.ProgramBinaryCache;
import org.glavo.oruto.parity.CPUParitySuite;
import org.glavo.oruto.parity.GlyphParity;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.Locale;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies provider discovery, priority ordering, program binary caching, lifecycle, and CPU parity.
@NotNullByDefault
class GLBackendTest {
    /// Checks provider metadata and platform priority ordering.
    @Test void providerMetadataAndPriority() {
        var providers = ServiceLoader.load(GPUBackendProvider.class).stream()
                .map(ServiceLoader.Provider::get).toList();
        var opengl = providers.stream().filter(p -> p.id().equals("opengl")).findFirst().orElseThrow();
        var gles = providers.stream().filter(p -> p.id().equals("gles")).findFirst().orElseThrow();
        assertEquals(GPUBackendKind.OPENGL, opengl.kind());
        assertEquals(GPUBackendKind.GLES3, gles.kind());
        assertInstanceOf(OpenGLBackend.class, opengl.create());
        assertInstanceOf(OpenGLBackend.class, gles.create());

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            assertEquals(60, opengl.priority());
            assertEquals(OpenGLBackend.isAvailable(GLProfile.OPENGL_3_3), opengl.isAvailable());
            if (!Boolean.getBoolean("oruto.gles.allowDesktop")) {
                assertFalse(gles.isAvailable());
            }
        } else if (os.contains("linux") || os.contains("bsd")) {
            assertEquals(55, opengl.priority());
            assertEquals(60, gles.priority());
            assertTrue(gles.priority() > opengl.priority());
        } else {
            assertFalse(opengl.isAvailable());
        }
    }

    /// Checks deterministic cache keying and round-trip persistence for program binaries.
    @Test void programBinaryCacheKeyingAndPersistence(@TempDir Path dir) {
        String oldDir = System.setProperty("oruto.gl.pipelineCacheDir", dir.toString());
        String oldEnabled = System.setProperty("oruto.gl.pipelineCache", "true");
        try {
            var cache = new ProgramBinaryCache(GLProfile.OPENGL_3_3, "TestGPU", "3.3.0", true);
            String k1 = cache.programKey("sdf_box", "vs1", "fs1");
            String k2 = cache.programKey("sdf_box", "vs1", "fs1");
            String k3 = cache.programKey("sdf_box", "vs2", "fs1");
            assertEquals(k1, k2);
            assertNotEquals(k1, k3);
            assertNull(cache.load(k1));
            byte[] payload = {1, 2, 3, 4, 5};
            cache.save(k1, 0x8E21, payload);
            var loaded = cache.load(k1);
            assertNotNull(loaded);
            assertEquals(0x8E21, loaded.format());
            assertArrayEquals(payload, loaded.bytes());

            // Corrupt one payload byte and verify CRC32 validation rejects the entry.
            var file = dir.resolve(k1);
            byte[] disk = java.nio.file.Files.readAllBytes(file);
            disk[16] ^= 0x01;
            java.nio.file.Files.write(file, disk);
            assertNull(cache.load(k1));
        } catch (java.io.IOException ex) {
            fail(ex);
        } finally {
            restore("oruto.gl.pipelineCacheDir", oldDir);
            restore("oruto.gl.pipelineCache", oldEnabled);
        }
    }

    /// Runs glyph parity and checks device capabilities & dual-source LCD support on OpenGL 3.3 Core.
    @Test void openGLDeviceLifecycleAndGlyphs() {
        Assumptions.assumeTrue(OpenGLBackend.isAvailable(GLProfile.OPENGL_3_3), "OpenGL 3.3 Core unavailable");
        try (var device = new OpenGLBackend(GLProfile.OPENGL_3_3).createDevice()) {
            assertEquals(GPUBackendKind.OPENGL, device.capabilities().backendKind());
            assertTrue(device.capabilities().supportsDualSourceBlending());
            assertNotNull(device.queryCapability(GPUReadbackCapability.class));
            verifyMidGrayClear(device);
            GlyphParity.compare(device);
        }
    }

    /// Runs glyph parity on OpenGL ES 3.0 when available (e.g., Linux Mesa EGL CI).
    @Test void glesDeviceLifecycleAndGlyphs() {
        Assumptions.assumeTrue(OpenGLBackend.isAvailable(GLProfile.GLES_3_0), "OpenGL ES 3.0 unavailable");
        try (var device = new OpenGLBackend(GLProfile.GLES_3_0).createDevice()) {
            assertEquals(GPUBackendKind.GLES3, device.capabilities().backendKind());
            assertNotNull(device.queryCapability(GPUReadbackCapability.class));
            verifyMidGrayClear(device);
            GlyphParity.compare(device);
        }
    }

    /// Verifies clearing an sRGB render target to mid-gray produces ~128 (not ~54 raw linear).
    private static void verifyMidGrayClear(GPUDevice device) {
        int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var target = device.createTexture(new GPUTextureDescriptor(4, 4, GPUTextureFormat.RGBA8_UNORM, usage, "ClearGamma"))) {
            try (var encoder = device.beginFrame()) {
                encoder.beginRenderPass(target, GPULoadOp.clear(Color.srgb(0.5f, 0.5f, 0.5f, 1f)),
                        new GPUViewport(0, 0, 4, 4));
                encoder.endRenderPass();
                device.submit(encoder);
            }
            byte[] pixels = new byte[4 * 4 * 4];
            device.queryCapability(GPUReadbackCapability.class).readback(target, MemorySegment.ofArray(pixels), 16);
            int r = pixels[0] & 255;
            int g = pixels[1] & 255;
            int b = pixels[2] & 255;
            int a = pixels[3] & 255;
            assertTrue(Math.abs(r - 128) <= 1, "Expected sRGB R~128, got " + r);
            assertTrue(Math.abs(g - 128) <= 1, "Expected sRGB G~128, got " + g);
            assertTrue(Math.abs(b - 128) <= 1, "Expected sRGB B~128, got " + b);
            assertEquals(255, a);
        }
    }

    /// Restores a system property after test execution.
    private static void restore(String key, @org.jetbrains.annotations.Nullable String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    /// Runs the full CPU parity suite against Desktop OpenGL 3.3 Core.
    @NotNullByDefault
    static class OpenGLParityTest extends CPUParitySuite {
        @Override protected int adapterCount() {
            return OpenGLBackend.isAvailable(GLProfile.OPENGL_3_3) ? 1 : 0;
        }

        @Override protected GPUDevice open(int index) {
            return new OpenGLBackend(GLProfile.OPENGL_3_3).createDevice();
        }
    }

    /// Runs the full CPU parity suite against OpenGL ES 3.0 when available.
    @NotNullByDefault
    static class GLESParityTest extends CPUParitySuite {
        @Override protected int adapterCount() {
            return OpenGLBackend.isAvailable(GLProfile.GLES_3_0) ? 1 : 0;
        }

        @Override protected GPUDevice open(int index) {
            return new OpenGLBackend(GLProfile.GLES_3_0).createDevice();
        }
    }
}
