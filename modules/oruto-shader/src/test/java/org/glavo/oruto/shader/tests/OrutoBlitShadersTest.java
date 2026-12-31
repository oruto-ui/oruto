package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.ui.OrutoBlitShaders;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link OrutoBlitShaders} generates valid OpenGL ES 3.0 shaders from pure-Java IR.
@NotNullByDefault
final class OrutoBlitShadersTest {
    /// Ensures both vertex and fragment blit stages emit complete ESSL 3.0 source.
    @Test
    void emitsEssl300BlitStages() {
        String vs = OrutoBlitShaders.essl300BlitVertex();
        String fs = OrutoBlitShaders.essl300BlitFragment();
        assertTrue(vs.startsWith("#version 300 es"));
        assertTrue(vs.contains("gl_VertexID"));
        assertTrue(vs.contains("v_loc0"));
        assertTrue(vs.contains("gl_Position"));
        assertTrue(fs.startsWith("#version 300 es"));
        assertTrue(fs.contains("v_loc0"));
        assertTrue(fs.contains("sampler2D srcTex"));
        assertTrue(fs.contains("linearToSrgb"));
        assertTrue(fs.contains("fragColor"));
    }
}
