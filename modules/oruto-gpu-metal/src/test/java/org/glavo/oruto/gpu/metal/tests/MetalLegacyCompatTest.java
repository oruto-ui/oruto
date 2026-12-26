package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.internal.MetalLanguageSupport;
import org.glavo.oruto.shader.ui.Oruto3dShaders;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import org.glavo.oruto.spi.gpu.GpuPipelineKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Portable Metal compiler selection and fallback contracts.
@NotNullByDefault
class MetalLegacyCompatTest {
    /// Each desktop language revision is capped at the dialect used by modern Oruto shaders.
    @Test void dialects() {
        assertThrows(UnsupportedOperationException.class, () -> MetalLanguageSupport.forVersion(10, 9));
        assertThrows(UnsupportedOperationException.class, () -> MetalLanguageSupport.forVersion(10, 10));
        assertEquals(new MetalLanguageSupport(0x10001L, false), MetalLanguageSupport.forVersion(10, 11));
        assertEquals(new MetalLanguageSupport(0x10002L, true), MetalLanguageSupport.forVersion(10, 12));
        assertEquals(new MetalLanguageSupport(0x20000L, true), MetalLanguageSupport.forVersion(10, 13));
        var modern = new MetalLanguageSupport(0x20001L, true);
        assertEquals(modern, MetalLanguageSupport.forVersion(10, 14));
        assertEquals(modern, MetalLanguageSupport.forVersion(10, 15));
        for (int major : List.of(11, 15, 26)) assertEquals(modern, MetalLanguageSupport.forVersion(major, 0));
    }

    /// The fallback has no dual-output layouts and retains every other UI entry.
    @Test void singleSource() {
        var standard = OrutoUiShaders.mslSource();
        var legacy = OrutoUiShaders.mslSourceWithoutLcd();
        assertTrue(standard.contains("index(1)"));
        assertFalse(legacy.contains("index("));
        assertFalse(legacy.contains("glyph_lcd"));
        for (var kind : GpuPipelineKind.values()) {
            for (var prefix : List.of("vs_", "ps_")) {
                var entry = prefix + kind.name().toLowerCase(Locale.ROOT) + "(";
                assertTrue(standard.contains(entry), entry);
                assertEquals(kind != GpuPipelineKind.GLYPH_LCD, legacy.contains(entry), entry);
            }
        }
        var mesh = Oruto3dShaders.mslSource();
        assertFalse(mesh.contains("index("));
        for (var entry : List.of(Oruto3dShaders.VS_LIT, Oruto3dShaders.VS_UNLIT,
                Oruto3dShaders.FS_LIT, Oruto3dShaders.FS_UNLIT)) assertTrue(mesh.contains(entry + "("), entry);
    }

    /// Metal 1.1 skips LCD entirely and an accepting driver needs just one compilation.
    @Test void firstChoice() {
        for (int minor = 11; minor <= 14; minor++) {
            var attempts = new ArrayList<Boolean>();
            boolean expected = minor > 11;
            boolean accepted = MetalLanguageSupport.forVersion(10, minor).compileUi((source, lcd) -> {
                attempts.add(lcd);
                assertSame(lcd ? OrutoUiShaders.mslSource() : OrutoUiShaders.mslSourceWithoutLcd(), source);
            });
            assertEquals(expected, accepted);
            assertEquals(List.of(expected), attempts);
        }
    }

    /// A rejection retries without LCD and disables the renderer's dual-source capability.
    @Test void driverRejection() {
        var attempts = new ArrayList<Boolean>();
        assertFalse(MetalLanguageSupport.forVersion(10, 12).compileUi((source, lcd) -> {
            attempts.add(lcd);
            if (source.contains("index(1)")) throw new IllegalStateException("Unsupported output index");
        }));
        assertEquals(List.of(true, false), attempts);
    }

    /// Failure of the core shader set still reports both native diagnostics.
    @Test void coreFailure() {
        var failure = assertThrows(IllegalStateException.class, () ->
                MetalLanguageSupport.forVersion(10, 13).compileUi((source, lcd) -> {
                    throw new IllegalStateException(lcd ? "LCD" : "Core");
                }));
        assertEquals("Core", failure.getMessage());
        assertEquals("LCD", failure.getSuppressed()[0].getMessage());
    }
}
