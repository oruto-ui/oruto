package org.glavo.oruto.shader.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.shader.ui.OrutoUiShaders;

@NotNullByDefault
final class DualSourceLcdShaderTest {
    @Test void secondaryOutputs() {
        String hlsl = OrutoUiShaders.hlslSource(), msl = OrutoUiShaders.mslSource();
        assertTrue(hlsl.contains("SV_Target0") && hlsl.contains("SV_Target1"));
        assertTrue(msl.contains("[[color(0), index(0)]]") && msl.contains("[[color(0), index(1)]]"));
        assertFalse(OrutoUiShaders.wgslSource().contains("glyph_lcd"));
    }
}
