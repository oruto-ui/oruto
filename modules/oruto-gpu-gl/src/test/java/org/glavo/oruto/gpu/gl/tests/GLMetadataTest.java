package org.glavo.oruto.gpu.gl.tests;

import org.glavo.oruto.gpu.gl.OpenGLBackend;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies OpenGL / GLES 3.0 native-image reachability metadata is packaged and reflection-free.
@NotNullByDefault
class GLMetadataTest {
    /// Checks metadata presence, canonical foreign entries, and absence of reflection config.
    @Test
    void metadataPresentAndReflectionFree() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-gpu-gl/reachability-metadata.json";
        try (@Nullable InputStream stream = OpenGLBackend.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(json.contains("\"foreign\""));
            assertTrue(json.contains("\"downcalls\""));
            assertFalse(json.contains("\"reflection\""));
            // The four x86 buffer calls share these layouts with existing GL commands.
            assertTrue(json.contains("\"parameterTypes\": [\"int\", \"int\", \"void*\", \"int\"]"));
            assertTrue(json.contains("\"parameterTypes\": [\"int\", \"int\", \"int\", \"void*\"]"));
            assertTrue(json.contains("\"parameterTypes\": [\"int\", \"int\", \"int\", \"int\", \"int\"]"));
            // Verify key 37A 3D depth downcall signatures are declared.
            assertTrue(json.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"int\", \"int\", \"int\", \"void*\"]}"));
            assertTrue(json.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"int\", \"int\", \"long long\", \"long long\", \"long long\"]}"));
            assertTrue(json.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"char\"]}"));
            assertTrue(json.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"char\", \"char\", \"char\", \"char\"]}"));
            assertTrue(json.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"int\", \"int\", \"int\", \"char\", \"int\", \"void*\"]}"));
            assertTrue(json.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"double\"]}"));
            assertTrue(json.contains("{\"returnType\": \"void\", \"parameterTypes\": [\"float\"]}"));
        }
    }

    /// Android discovery does not require a display server.
    @Test
    @org.junit.jupiter.api.parallel.ResourceLock(org.junit.jupiter.api.parallel.Resources.SYSTEM_PROPERTIES)
    void androidDiscovery() {
        String previous = System.getProperty("os.name", "");
        try {
            System.setProperty("os.name", "Android");
            var gl = new org.glavo.oruto.gpu.gl.OpenGLBackendProvider();
            assertEquals(0, gl.priority());
            assertFalse(gl.isAvailable());
            assertEquals(80, new org.glavo.oruto.gpu.gl.GLESBackendProvider().priority());
        } finally {
            System.setProperty("os.name", previous);
        }
    }
}
