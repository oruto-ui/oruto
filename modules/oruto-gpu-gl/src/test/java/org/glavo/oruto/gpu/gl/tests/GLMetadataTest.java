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
    /// Checks metadata presence, exact canonical parity with {@link org.glavo.oruto.gpu.gl.internal.GLMetadata},
    /// and absence of reflection config.
    @Test
    void metadataPresentAndReflectionFree() throws IOException {
        String path = "META-INF/native-image/org.glavo.oruto/oruto-gpu-gl/reachability-metadata.json";
        try (@Nullable InputStream stream = OpenGLBackend.class.getModule().getResourceAsStream(path)) {
            assertNotNull(stream, path);
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(org.glavo.oruto.gpu.gl.internal.GLMetadata.metadata(), json);
            assertFalse(json.contains("\"reflection\""));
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
