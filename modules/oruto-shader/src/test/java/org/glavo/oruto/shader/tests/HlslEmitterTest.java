package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.emit.HlslEmitter;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Structural SM 5.0 checks that do not require a native driver.
@NotNullByDefault
final class HlslEmitterTest {
    /// Preserves the D3D11 register layout and lane ABI.
    @Test void combined() {
        var module = OrutoUiShaders.module();
        String source = HlslEmitter.emit(module);
        assertEquals(source, HlslEmitter.emit(module));
        assertEquals(source, OrutoUiShaders.hlslSource());
        for (String marker : List.of("cbuffer FrameUniforms : register(b0)", "register(t0)", "register(t1)",
                "register(t2)", "register(s0)", "register(s1)", "LANE0", "LANE1", "LANE2", "LANE3",
                "nointerpolation", "asuint(", "SV_Position", "SV_VertexID", "SV_Target", "discard;",
                "[loop] for", "SampleLevel(", ".Load(", ".GetDimensions(")) {
            assertTrue(source.contains(marker), marker);
        }
        int entries = 0;
        for (var function : module.functions()) {
            if (function.stage() == null) continue;
            assertTrue(source.contains(" " + function.name() + "("), function.name());
            entries++;
        }
        assertEquals(20, entries);
    }

    /// Individual targets retain their transitive helpers only.
    @Test void single() {
        String source = HlslEmitter.emit(OrutoUiShaders.module(), "ps_sdf_shadow");
        assertTrue(source.contains(" ps_sdf_shadow("));
        assertTrue(source.contains("asuint("));
        assertFalse(source.contains(" ps_sdf_box("));
        assertFalse(source.contains(" vs_sdf_shadow("));
    }
}
