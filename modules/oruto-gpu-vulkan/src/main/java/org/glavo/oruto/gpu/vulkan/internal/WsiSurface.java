package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.Arena;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.gpu.vulkan.internal.VkCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Creates a Vulkan surface without taking ownership of the native window.
@NotNullByDefault
final class WsiSurface {
    /// Static helpers only.
    private WsiSurface() {}

    /// Creates a surface compatible with the selected presentation queue.
    static long create(VulkanDevice d, Surface surface) {
        @Nullable var handles = surface.queryCapability(NativeHandleCapability.class);
        if (handles == null || handles.nativeHandle() == 0) throw new IllegalStateException("No native window");
        var kind = handles.nativeSurfaceKind();
        if (kind == NativeSurfaceKind.UNKNOWN && VkLoader.WINDOWS) {
            kind = NativeSurfaceKind.WIN32_HWND;
        }
        try (var arena = Arena.ofConfined()) {
            var info = struct(arena, 40, 0);
            long window = handles.nativeHandle();
            VkCall create = switch (kind) {
                case ANDROID_NATIVE_WINDOW -> {
                    if (!d.vk.extensions.contains("VK_KHR_android_surface")) {
                        throw new UnsupportedOperationException("VK_KHR_android_surface unavailable");
                    }
                    i(info, 0, 1000008000);
                    put(info, 24, window);
                    yield CREATE_ANDROID_SURFACE;
                }
                case WIN32_HWND -> {
                    if (!VkLoader.WINDOWS) throw new IllegalStateException("HWND requires Windows");
                    i(info, 0, 1000009000);
                    put(info, 24, d.vk.call(GET_MODULE_HANDLE, 0L));
                    put(info, 32, window);
                    yield CREATE_WIN32_SURFACE;
                }
                case WAYLAND_SURFACE, XCB_WINDOW -> {
                    long display = handles.nativeDisplayHandle();
                    if (display == 0) throw new IllegalStateException("Missing display connection");
                    boolean xcb = kind == NativeSurfaceKind.XCB_WINDOW;
                    i(info, 0, xcb ? 1000005000 : 1000006000);
                    put(info, 24, display);
                    if (xcb) i(info, 32, (int) window);
                    else put(info, 32, window);
                    yield xcb ? CREATE_XCB_SURFACE : CREATE_WAYLAND_SURFACE;
                }
                case MACOS_METAL_LAYER -> {
                    i(info, 0, 1000217000);
                    put(info, 24, window);
                    yield CREATE_METAL_SURFACE;
                }
                case UNKNOWN, MACOS_NSVIEW, GBM_SURFACE -> throw new IllegalStateException("Unrecognized native surface");
            };
            var out = arena.allocate(JAVA_LONG);
            d.check(d.vk.call(create, d.vk.instance, info, 0L, out));
            long handle = out.get(JAVA_LONG, 0);
            try {
                var supported = arena.allocate(JAVA_INT);
                d.check(d.vk.call(GET_SURFACE_SUPPORT, d.physical, d.family, handle, supported));
                if (supported.get(JAVA_INT, 0) == 0) throw new IllegalStateException("Queue cannot present");
                return handle;
            } catch (RuntimeException | Error failure) {
                d.vk.call(DESTROY_SURFACE, d.vk.instance, handle, 0L);
                throw failure;
            }
        }
    }
}
