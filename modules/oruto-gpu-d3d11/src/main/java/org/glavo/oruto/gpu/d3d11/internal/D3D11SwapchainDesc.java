package org.glavo.oruto.gpu.d3d11.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// DXGI swap effects and their compatible Win64 descriptor formats.
@NotNullByDefault
public enum D3D11SwapchainDesc {
    /// Windows 10 flip model.
    FLIP_DISCARD(4, 2),
    /// Windows 8 flip model.
    FLIP_SEQUENTIAL(3, 2),
    /// Original windowed blit model.
    DISCARD(0, 1);

    /// Native DXGI_SWAP_EFFECT value.
    private final int effect;
    /// Number of DXGI buffers used at creation and resize.
    public final int bufferCount;

    /// Pairs an effect with a legal buffer count.
    D3D11SwapchainDesc(int effect, int bufferCount) {
        this.effect = effect;
        this.bufferCount = bufferCount;
    }

    /// Requests IDXGIFactory1 for the original swapchain or IDXGIFactory2 for flip presentation.
    public MemorySegment factoryId(Arena arena) {
        return this == DISCARD
                ? arena.allocateFrom(JAVA_INT, 0x770aae78, 0x4dbaf26f, 0x3c2529a8, 0x87b3d183)
                : arena.allocateFrom(JAVA_INT, 0x50c83a1c, 0x4c48e072, 0x3036b087, 0xd0a636fa);
    }

    /// Builds DXGI_SWAP_CHAIN_DESC1 for flip presentation, or DXGI_SWAP_CHAIN_DESC for blits.
    public MemorySegment build(Arena arena, int width, int height, long hwnd, boolean stretch) {
        return build(arena, width, height, hwnd, stretch, 3, 0);
    }

    /// Builds DXGI_SWAP_CHAIN_DESC1 with explicit alpha mode and flags (such as
    /// {@code DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT}), or DXGI_SWAP_CHAIN_DESC for blits.
    public MemorySegment build(Arena arena, int width, int height, long hwnd, boolean stretch, int alphaMode, int flags) {
        if (this != DISCARD) {
            return arena.allocateFrom(JAVA_INT, width, height, 87, 0, 1, 0, 0x30, bufferCount,
                    stretch ? 0 : 1, effect, alphaMode, flags);
        }
        var desc = arena.allocate(72, 8);
        desc.set(JAVA_INT, 0, width);
        desc.set(JAVA_INT, 4, height);
        desc.set(JAVA_INT, 12, 1); // Refresh rate 0/1
        desc.set(JAVA_INT, 16, 87); // B8G8R8A8_UNORM
        desc.set(JAVA_INT, 28, 1); // Sample count
        desc.set(JAVA_INT, 36, 0x30); // SHADER_INPUT | RENDER_TARGET_OUTPUT
        desc.set(JAVA_INT, 40, bufferCount);
        desc.set(JAVA_LONG, 48, hwnd);
        desc.set(JAVA_INT, 56, 1); // Windowed
        desc.set(JAVA_INT, 60, effect);
        return desc;
    }
}
