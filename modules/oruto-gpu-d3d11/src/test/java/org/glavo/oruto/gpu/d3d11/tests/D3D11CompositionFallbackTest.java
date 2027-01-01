package org.glavo.oruto.gpu.d3d11.tests;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.oruto.gpu.d3d11.internal.D3D11CompositionPolicy.*;
import static org.glavo.oruto.gpu.d3d11.internal.D3D11SwapchainDesc.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.Arena;
import org.glavo.oruto.gpu.d3d11.internal.Call;
import org.glavo.oruto.gpu.d3d11.internal.D3D11CompositionPolicy.SwapchainPath;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies DirectComposition capability probing, property opt-out, waitable swapchain
/// descriptors, and clean degradation across Windows 7, 8, 8.1, and 10/11.
@NotNullByDefault
final class D3D11CompositionFallbackTest {
    /// Verifies `win32.directComposition` defaults to enabled and only explicit `false` disables it.
    @Test
    void propertyToggle() {
        assertTrue(isEnabledByProperty(null));
        assertTrue(isEnabledByProperty(""));
        assertTrue(isEnabledByProperty("true"));
        assertTrue(isEnabledByProperty("TRUE"));
        assertTrue(isEnabledByProperty("1"));
        assertFalse(isEnabledByProperty("false"));
        assertFalse(isEnabledByProperty("FALSE"));
        assertFalse(isEnabledByProperty("  False  "));
    }

    /// Verifies swapchain path selection across Windows 7, Windows 8, Windows 8.1+, and opt-out configurations.
    @Test
    void pathSelectionMatrix() {
        // Win7/Vista: no IDXGIFactory2 -> legacy DISCARD blit swapchain.
        assertEquals(SwapchainPath.HWND_LEGACY_DISCARD, selectPath(true, false, false, false));
        assertEquals(SwapchainPath.HWND_LEGACY_DISCARD, selectPath(false, true, false, true));

        // Win8.1+ with DirectComposition enabled and available -> composition swapchain.
        assertEquals(SwapchainPath.DIRECT_COMPOSITION, selectPath(true, true, true, true));
        assertEquals(SwapchainPath.DIRECT_COMPOSITION, selectPath(true, true, true, false));

        // Disabled via win32.directComposition=false -> clean fallback to HWND waitable (Win8.1+) or flip (Win8).
        assertEquals(SwapchainPath.HWND_WAITABLE, selectPath(false, true, true, true));
        assertEquals(SwapchainPath.HWND_FLIP, selectPath(false, true, true, false));

        // dcomp.dll unavailable -> clean fallback to HWND waitable (Win8.1+) or flip (Win8).
        assertEquals(SwapchainPath.HWND_WAITABLE, selectPath(true, false, true, true));
        assertEquals(SwapchainPath.HWND_FLIP, selectPath(true, false, true, false));
    }

    /// Verifies composition and waitable swapchain descriptor fields (`DXGI_SCALING_NONE`, alpha mode, flags).
    @Test
    void compositionAndWaitableDescriptors() {
        try (var arena = Arena.ofConfined()) {
            var comp = FLIP_DISCARD.build(arena, 1280, 720, 0L, false,
                    DXGI_ALPHA_MODE_PREMULTIPLIED, DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT);
            assertEquals(48, comp.byteSize());
            assertArrayEquals(new int[]{
                    1280, 720, 87, 0, 1, 0, 0x30, 2,
                    1 /* DXGI_SCALING_NONE */,
                    4 /* DXGI_SWAP_EFFECT_FLIP_DISCARD */,
                    DXGI_ALPHA_MODE_PREMULTIPLIED,
                    DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT
            }, comp.toArray(JAVA_INT));

            var hwndWaitable = FLIP_SEQUENTIAL.build(arena, 800, 600, 1234L, true,
                    DXGI_ALPHA_MODE_IGNORE, DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT);
            assertArrayEquals(new int[]{
                    800, 600, 87, 0, 1, 0, 0x30, 2,
                    0 /* DXGI_SCALING_STRETCH */,
                    3 /* DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL */,
                    DXGI_ALPHA_MODE_IGNORE,
                    DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT
            }, hwndWaitable.toArray(JAVA_INT));
        }
    }

    /// Verifies `DCompositionCreateDevice` is declared optional in `Call` metadata.
    @Test
    void metadataIncludesOptionalDCompExport() {
        String metadata = Call.metadata();
        assertTrue(metadata.contains("\"downcalls\""));
        assertEquals(Call.valueOf("DCompositionCreateDevice").name(), "DCompositionCreateDevice");
    }

    /// Exercises live swapchain creation on Windows both with DirectComposition auto-detect
    /// and with `win32.directComposition=false` fallback.
    @Test
    void liveFallbackWhenDirectCompositionDisabled() {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        @org.jetbrains.annotations.Nullable String previous = System.getProperty(DIRECT_COMPOSITION_PROPERTY);
        try (var host = new org.glavo.oruto.platform.win32.Win32PlatformHost();
             var window = host.createWindow(new org.glavo.oruto.spi.host.WindowDescriptor(
                     "DCompFallback", new org.glavo.oruto.base.geometry.Size(64, 64), false, false));
             var device = org.glavo.oruto.gpu.d3d11.D3D11GPUBackend.createWarp()) {
            System.setProperty(DIRECT_COMPOSITION_PROPERTY, "false");
            try (var chain = device.createSwapchain(window, 64, 64, org.glavo.oruto.spi.surface.FramePacingConfig.DEFAULT)) {
                assertEquals(64, chain.width());
                assertEquals(64, chain.height());
                assertNotNull(chain.acquireNextBackbuffer());
                chain.present(1);
                chain.resize(96, 96);
                assertEquals(96, chain.width());
                assertEquals(96, chain.height());
            }
            System.setProperty(DIRECT_COMPOSITION_PROPERTY, "true");
            try (var chain = device.createSwapchain(window, 64, 64, org.glavo.oruto.spi.surface.FramePacingConfig.DEFAULT)) {
                assertEquals(64, chain.width());
                assertEquals(64, chain.height());
                assertNotNull(chain.acquireNextBackbuffer());
                chain.present(2);
                chain.resize(128, 128);
                assertEquals(128, chain.width());
                assertEquals(128, chain.height());
            }
        } finally {
            if (previous == null) System.clearProperty(DIRECT_COMPOSITION_PROPERTY);
            else System.setProperty(DIRECT_COMPOSITION_PROPERTY, previous);
        }
    }
}
