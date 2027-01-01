package org.glavo.oruto.gpu.d3d11.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java capability and property policy selecting between DirectComposition,
/// waitable-object HWND flip swapchains, classic Win8 flip swapchains, and legacy Win7 blit swapchains.
@NotNullByDefault
public final class D3D11CompositionPolicy {
    /// System property controlling DirectComposition auto-detection (`false` disables DComp).
    public static final String DIRECT_COMPOSITION_PROPERTY = "win32.directComposition";
    /// `DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT`.
    public static final int DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT = 0x40;
    /// `DXGI_ALPHA_MODE_PREMULTIPLIED`.
    public static final int DXGI_ALPHA_MODE_PREMULTIPLIED = 1;
    /// `DXGI_ALPHA_MODE_IGNORE`.
    public static final int DXGI_ALPHA_MODE_IGNORE = 3;
    /// `WAIT_OBJECT_0` return code from `WaitForSingleObjectEx`.
    public static final int WAIT_OBJECT_0 = 0;

    /// Swapchain presentation path selected for a D3D11 surface.
    public enum SwapchainPath {
        /// Windows 8.1+ DirectComposition visual tree (`CreateSwapChainForComposition`).
        DIRECT_COMPOSITION,
        /// Windows 8.1+ HWND flip swapchain with `DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT`.
        HWND_WAITABLE,
        /// Windows 8 HWND flip swapchain without waitable frame latency object.
        HWND_FLIP,
        /// Windows 7 / Vista legacy `DXGI_SWAP_EFFECT_DISCARD` blit swapchain.
        HWND_LEGACY_DISCARD
    }

    /// Static policy helpers only.
    private D3D11CompositionPolicy() {}

    /// Returns whether DirectComposition is enabled by the {@code win32.directComposition} system property.
    /// Defaults to {@code true} when unset or blank; only an explicit {@code false} (case-insensitive) disables it.
    public static boolean isEnabledByProperty(@Nullable String propertyValue) {
        if (propertyValue == null) return true;
        return !"false".equalsIgnoreCase(propertyValue.strip());
    }

    /// Reads the live {@code win32.directComposition} system property.
    public static boolean isEnabled() {
        return isEnabledByProperty(System.getProperty(DIRECT_COMPOSITION_PROPERTY));
    }

    /// Selects the highest-tier presentation path supported by the OS and user configuration.
    public static SwapchainPath selectPath(
            boolean propertyEnabled,
            boolean dcompAvailable,
            boolean flipFactoryAvailable,
            boolean waitableSupported
    ) {
        if (!flipFactoryAvailable) return SwapchainPath.HWND_LEGACY_DISCARD;
        if (propertyEnabled && dcompAvailable) return SwapchainPath.DIRECT_COMPOSITION;
        return waitableSupported ? SwapchainPath.HWND_WAITABLE : SwapchainPath.HWND_FLIP;
    }
}
