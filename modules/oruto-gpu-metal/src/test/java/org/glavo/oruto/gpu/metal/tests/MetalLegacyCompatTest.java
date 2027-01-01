package org.glavo.oruto.gpu.metal.tests;

import org.glavo.oruto.gpu.metal.internal.MetalLanguageSupport;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import org.glavo.oruto.spi.gpu.GPUPipelineKind;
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
        var standard = OrutoUIShaders.mslSource();
        var legacy = OrutoUIShaders.mslSourceWithoutLCD();
        assertTrue(standard.contains("index(1)"));
        assertFalse(legacy.contains("index("));
        assertFalse(legacy.contains("glyph_lcd"));
        for (var kind : GPUPipelineKind.values()) {
            for (var prefix : List.of("vs_", "ps_")) {
                var entry = prefix + kind.name().toLowerCase(Locale.ROOT) + "(";
                assertTrue(standard.contains(entry), entry);
                assertEquals(kind != GPUPipelineKind.GLYPH_LCD, legacy.contains(entry), entry);
            }
        }
        var mesh = Oruto3DShaders.mslSource();
        assertFalse(mesh.contains("index("));
        for (var entry : List.of(Oruto3DShaders.VS_LIT, Oruto3DShaders.VS_UNLIT,
                Oruto3DShaders.FS_LIT, Oruto3DShaders.FS_UNLIT)) assertTrue(mesh.contains(entry + "("), entry);
    }

    /// Metal 1.1 skips LCD entirely and an accepting driver needs just one compilation.
    @Test void firstChoice() {
        for (int minor = 11; minor <= 14; minor++) {
            var attempts = new ArrayList<Boolean>();
            boolean expected = minor > 11;
            boolean accepted = MetalLanguageSupport.forVersion(10, minor).compileUI((source, lcd) -> {
                attempts.add(lcd);
                assertSame(lcd ? OrutoUIShaders.mslSource() : OrutoUIShaders.mslSourceWithoutLCD(), source);
            });
            assertEquals(expected, accepted);
            assertEquals(List.of(expected), attempts);
        }
    }

    /// A rejection retries without LCD and disables the renderer's dual-source capability.
    @Test void driverRejection() {
        var attempts = new ArrayList<Boolean>();
        assertFalse(MetalLanguageSupport.forVersion(10, 12).compileUI((source, lcd) -> {
            attempts.add(lcd);
            if (source.contains("index(1)")) throw new IllegalStateException("Unsupported output index");
        }));
        assertEquals(List.of(true, false), attempts);
    }

    /// Failure of the core shader set still reports both native diagnostics.
    @Test void coreFailure() {
        var failure = assertThrows(IllegalStateException.class, () ->
                MetalLanguageSupport.forVersion(10, 13).compileUI((source, lcd) -> {
                    throw new IllegalStateException(lcd ? "LCD" : "Core");
                }));
        assertEquals("Core", failure.getMessage());
        assertEquals("LCD", failure.getSuppressed()[0].getMessage());
    }

    /// Synchronous CATransaction presentation activates strictly when presentsWithTransaction is enabled
    /// and all required Core Animation and Metal selectors are present.
    @Test void synchronousPresentationPolicy() {
        assertTrue(org.glavo.oruto.gpu.metal.internal.MetalSwapchain
                .shouldPresentSynchronously(true, true, true, true, true));
        assertFalse(org.glavo.oruto.gpu.metal.internal.MetalSwapchain
                .shouldPresentSynchronously(true, false, true, true, true));
        assertFalse(org.glavo.oruto.gpu.metal.internal.MetalSwapchain
                .shouldPresentSynchronously(false, true, true, true, true));
        assertFalse(org.glavo.oruto.gpu.metal.internal.MetalSwapchain
                .shouldPresentSynchronously(true, true, false, true, true));
        assertFalse(org.glavo.oruto.gpu.metal.internal.MetalSwapchain
                .shouldPresentSynchronously(true, true, true, false, true));
        assertFalse(org.glavo.oruto.gpu.metal.internal.MetalSwapchain
                .shouldPresentSynchronously(true, true, true, true, false));
    }
}
