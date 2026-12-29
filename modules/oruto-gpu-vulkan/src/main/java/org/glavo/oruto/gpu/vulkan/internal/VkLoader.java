package org.glavo.oruto.gpu.vulkan.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkUtil.*;

/// Owns one dispatch hierarchy and its library lifetime.
@NotNullByDefault
@SuppressWarnings("restricted")
final class VkLoader implements AutoCloseable {
    /// Whether the loader uses Win32 conventions.
    static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    /// Dispatch and adapter records can move to the rendering thread.
    final Arena arena = Arena.ofShared();
    /// Resolved signatures scoped to this device.
    private final EnumMap<VkCall, MethodHandle> handles = new EnumMap<>(VkCall.class);
    /// Owning Vulkan instance.
    long instance;
    /// Selected device, if created.
    long device;
    /// Active instance extensions.
    final Set<String> extensions = new LinkedHashSet<>();

    /// Starts a 1.1 instance with available platform extensions.
    VkLoader() {
        try {
            if (ADDRESS.byteSize() != 8) throw new UnsupportedOperationException("64-bit Vulkan required");
            handles.put(INSTANCE_PROC, adapt(Linker.nativeLinker().downcallHandle(
                    library().find(INSTANCE_PROC.symbol).orElseThrow(), INSTANCE_PROC.signature)));
            var available = extensions(0);
            for (String name : List.of("VK_KHR_surface", "VK_KHR_win32_surface", "VK_KHR_wayland_surface",
                    "VK_KHR_android_surface", "VK_KHR_xcb_surface", "VK_EXT_metal_surface",
                    "VK_KHR_portability_enumeration", "VK_EXT_swapchain_colorspace")) {
                if (available.contains(name)) extensions.add(name);
            }
            var app = struct(arena, 48, 0);
            ptr(app, 16, arena.allocateFrom("Oruto"));
            i(app, 44, 0x401000);
            var info = struct(arena, 64, 1);
            if (extensions.contains("VK_KHR_portability_enumeration")) i(info, 16, 1);
            ptr(info, 24, app);
            if (Boolean.getBoolean("oruto.vulkan.validation")
                    && names(LAYERS, 0).contains("VK_LAYER_KHRONOS_validation")) {
                strings(info, 32, List.of("VK_LAYER_KHRONOS_validation"));
            }
            strings(info, 48, extensions);
            var out = arena.allocate(JAVA_LONG);
            success(call(CREATE_INSTANCE, info, 0L, out));
            instance = out.get(JAVA_LONG, 0);
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    /// Opens the system loader without extracting bundled libraries.
    private SymbolLookup library() {
        if (WINDOWS) return windows("vulkan-1.dll");
        for (String name : System.getProperty("os.name").startsWith("Mac")
                ? List.of("libvulkan.1.dylib", "libMoltenVK.dylib") : List.of("libvulkan.so.1", "libvulkan.so")) {
            try {
                return SymbolLookup.libraryLookup(name, arena);
            } catch (IllegalArgumentException missing) {
                // Continue to the alternate system library.
            }
        }
        throw new UnsupportedOperationException("No system Vulkan loader");
    }

    /// Restricts DLL resolution to System32.
    private SymbolLookup windows(String name) {
        try {
            @Nullable String root = System.getenv("SystemRoot");
            return SymbolLookup.libraryLookup(
                    Path.of(root == null || root.isBlank() ? "C:\\Windows" : root, "System32", name), arena);
        } catch (IllegalArgumentException missing) {
            throw new UnsupportedOperationException("Missing system library " + name, missing);
        }
    }

    /// Resolves each command through its owning dispatch scope.
    private MethodHandle resolve(VkCall fn) {
        MemorySegment address;
        if (fn == GET_MODULE_HANDLE) address = windows("kernel32.dll").find(fn.symbol).orElseThrow();
        else {
            boolean global = fn == CREATE_INSTANCE || fn == INSTANCE_EXTENSIONS || fn == LAYERS;
            long pointer = call(fn.instanceLevel() ? INSTANCE_PROC : DEVICE_PROC,
                    global ? 0L : fn.instanceLevel() ? instance : device, arena.allocateFrom(fn.symbol));
            if (pointer == 0) throw new UnsupportedOperationException(fn.symbol);
            address = MemorySegment.ofAddress(pointer);
        }
        return Linker.nativeLinker().downcallHandle(address, fn.signature);
    }

    /// Invokes a bound command, accepting raw handles or scoped native segments.
    long call(VkCall fn, Object... args) {
        @Nullable MethodHandle handle = handles.get(fn);
        if (handle == null) {
            handle = adapt(resolve(fn));
            handles.put(fn, handle);
        }
        var types = fn.signature.argumentLayouts();
        if (types.size() != args.length) throw new IllegalArgumentException(fn.symbol);
        for (int k = 0; k < args.length; k++) {
            if (types.get(k) == ADDRESS && args[k] instanceof Number n) args[k] = MemorySegment.ofAddress(n.longValue());
        }
        try {
            @Nullable Object result = (Object) handle.invokeExact(args);
            if (result instanceof MemorySegment pointer) return pointer.address();
            return result == null ? 0 : ((Number) result).longValue();
        } catch (Throwable failure) {
            throw new IllegalStateException(fn.symbol, failure);
        }
    }

    /// Enumerates extension names for the instance or an adapter.
    Set<String> extensions(long adapter) {
        return names(adapter == 0 ? INSTANCE_EXTENSIONS : DEVICE_EXTENSIONS, adapter);
    }

    /// Reads layer or extension properties.
    private Set<String> names(VkCall fn, long adapter) {
        var result = new HashSet<String>();
        var count = arena.allocate(JAVA_INT);
        int stride = fn == LAYERS ? 520 : 260;
        MemorySegment data = MemorySegment.NULL;
        for (int pass = 0; pass < 2; pass++) {
            success(switch (fn) {
                case LAYERS -> call(fn, count, data);
                case INSTANCE_EXTENSIONS -> call(fn, 0L, count, data);
                default -> call(fn, adapter, 0L, count, data);
            });
            if (pass == 0) data = arena.allocate((long) stride * count.get(JAVA_INT, 0), 4);
        }
        for (int n = 0; n < count.get(JAVA_INT, 0); n++) result.add(data.getString((long) n * stride));
        return result;
    }

    /// Writes a count and an aligned pointer array.
    void strings(MemorySegment info, int offset, Collection<String> names) {
        if (names.isEmpty()) return;
        var array = arena.allocate(ADDRESS, names.size());
        int n = 0;
        for (String name : names) array.setAtIndex(ADDRESS, n++, arena.allocateFrom(name));
        i(info, offset, names.size());
        ptr(info, offset + 8, array);
    }

    /// Physical device and preferred graphics family, or -1 for an ineligible device.
    @NotNullByDefault
    record Adapter(long physical, int family, MemorySegment properties) {
        /// Requires Vulkan 1.1 and a graphics-capable queue.
        boolean eligible() { return family >= 0; }

        /// Stable selection preference for Vulkan physical device types.
        int rank() {
            return switch (properties.get(JAVA_INT, 16)) {
                case 2 -> 4;
                case 1 -> 3;
                case 3 -> 2;
                case 4 -> 0;
                default -> 1;
            };
        }
    }

    /// Retains the original graphics-only indices used by createForPhysicalDevice.
    @Unmodifiable List<Adapter> adapters() {
        return physicalAdapters().stream().filter(Adapter::eligible).toList();
    }

    /// Keeps physical indices stable even when a device cannot render.
    @Unmodifiable List<Adapter> physicalAdapters() {
        var count = arena.allocate(JAVA_INT);
        success(call(PHYSICAL_DEVICES, instance, count, 0L));
        var list = arena.allocate(ADDRESS, count.get(JAVA_INT, 0));
        success(call(PHYSICAL_DEVICES, instance, count, list));
        var result = new ArrayList<Adapter>();
        for (int n = 0; n < count.get(JAVA_INT, 0); n++) {
            long adapter = list.getAtIndex(JAVA_LONG, n);
            var properties = arena.allocate(1024, 8);
            call(PROPERTIES, adapter, properties);
            int family = properties.get(JAVA_INT, 0) < 0x401000 ? -1 : graphicsFamily(adapter);
            result.add(new Adapter(adapter, family, properties));
        }
        return List.copyOf(result);
    }

    /// Prefers a graphics queue that can present directly on Windows.
    private int graphicsFamily(long adapter) {
        var size = arena.allocate(JAVA_INT);
        call(FAMILIES, adapter, size, 0L);
        var families = arena.allocate(size.get(JAVA_INT, 0) * 24L, 4);
        call(FAMILIES, adapter, size, families);
        int selected = -1;
        for (int k = 0; k < size.get(JAVA_INT, 0); k++) {
            if ((families.get(JAVA_INT, k * 24L) & 1) == 0 || families.get(JAVA_INT, k * 24L + 4) == 0) continue;
            if (selected == -1) selected = k;
            if (WINDOWS && extensions.contains("VK_KHR_win32_surface") && call(WIN_PRESENT, adapter, k) != 0) {
                return k;
            }
        }
        return selected;
    }

    /// Checks setup results before a logical device exists.
    static void success(long code) {
        if (code == -9) throw new UnsupportedOperationException("VK_ERROR_INCOMPATIBLE_DRIVER");
        if (code != 0) throw new IllegalStateException("Vulkan result " + code);
    }

    /// Destroys dispatch roots before unloading libraries.
    @Override public void close() {
        if (!arena.scope().isAlive()) return;
        try (arena) {
            try {
                if (device != 0) call(DESTROY_DEVICE, device, 0L);
            } finally {
                if (instance != 0) call(DESTROY_INSTANCE, instance, 0L);
            }
        }
    }

    /// Adapts heterogeneous ABI signatures once during symbol resolution.
    private static java.lang.invoke.MethodHandle adapt(java.lang.invoke.MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(java.lang.invoke.MethodType.methodType(Object.class, Object[].class));
    }

    /// Hot command pointers keep their exact native types.
    private final MethodHandle[] commands = new MethodHandle[VkCall.values().length];

    /// Resolves each command once per device.
    private MethodHandle command(VkCall fn) {
        int index = fn.ordinal();
        var h = commands[index];
        if (h == null) commands[index] = h = resolve(fn);
        return h;
    }

    /// Typed vkEndCommandBuffer dispatch.
    int endCommandBuffer(long a0) {
        try {
            return (int) command(END_COMMAND_BUFFER).invokeExact(MemorySegment.ofAddress(a0));
        } catch (Throwable failure) {
            throw new IllegalStateException(END_COMMAND_BUFFER.symbol, failure);
        }
    }

    /// Typed vkQueueSubmit dispatch.
    int queueSubmit(long a0, int a1, MemorySegment a2, long a3) {
        try {
            return (int) command(QUEUE_SUBMIT).invokeExact(MemorySegment.ofAddress(a0), a1, a2, MemorySegment.ofAddress(a3));
        } catch (Throwable failure) {
            throw new IllegalStateException(QUEUE_SUBMIT.symbol, failure);
        }
    }

    /// Typed vkCmdPipelineBarrier dispatch.
    void cmdPipelineBarrier(long a0, int a1, int a2, int a3, int a4, long a5, int a6, long a7, int a8, MemorySegment a9) {
        try {
            command(BARRIER).invokeExact(MemorySegment.ofAddress(a0), a1, a2, a3, a4, MemorySegment.ofAddress(a5), a6, MemorySegment.ofAddress(a7), a8, a9);
        } catch (Throwable failure) {
            throw new IllegalStateException(BARRIER.symbol, failure);
        }
    }

    /// Typed vkCmdCopyBufferToImage dispatch.
    void cmdCopyBufferToImage(long a0, long a1, long a2, int a3, int a4, MemorySegment a5) {
        try {
            command(UPLOAD).invokeExact(MemorySegment.ofAddress(a0), MemorySegment.ofAddress(a1), MemorySegment.ofAddress(a2), a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(UPLOAD.symbol, failure);
        }
    }

    /// Typed vkCmdCopyImageToBuffer dispatch.
    void cmdCopyImageToBuffer(long a0, long a1, int a2, long a3, int a4, MemorySegment a5) {
        try {
            command(READ).invokeExact(MemorySegment.ofAddress(a0), MemorySegment.ofAddress(a1), a2, MemorySegment.ofAddress(a3), a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(READ.symbol, failure);
        }
    }

    /// Typed vkCmdCopyImage dispatch.
    void cmdCopyImage(long a0, long a1, int a2, long a3, int a4, int a5, MemorySegment a6) {
        try {
            command(COPY).invokeExact(MemorySegment.ofAddress(a0), MemorySegment.ofAddress(a1), a2, MemorySegment.ofAddress(a3), a4, a5, a6);
        } catch (Throwable failure) {
            throw new IllegalStateException(COPY.symbol, failure);
        }
    }

    /// Typed vkAcquireNextImageKHR dispatch.
    int acquireNextImageKHR(long a0, long a1, long a2, long a3, long a4, MemorySegment a5) {
        try {
            return (int) command(ACQUIRE_NEXT_IMAGE).invokeExact(MemorySegment.ofAddress(a0), MemorySegment.ofAddress(a1), a2, MemorySegment.ofAddress(a3), MemorySegment.ofAddress(a4), a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(ACQUIRE_NEXT_IMAGE.symbol, failure);
        }
    }

    /// Typed vkQueuePresentKHR dispatch.
    int queuePresentKHR(long a0, MemorySegment a1) {
        try {
            return (int) command(QUEUE_PRESENT).invokeExact(MemorySegment.ofAddress(a0), a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(QUEUE_PRESENT.symbol, failure);
        }
    }

    /// Typed vkMapMemory dispatch.
    int mapMemory(long a0, long a1, long a2, long a3, int a4, MemorySegment a5) {
        try {
            return (int) command(MAP_MEMORY).invokeExact(MemorySegment.ofAddress(a0), MemorySegment.ofAddress(a1), a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(MAP_MEMORY.symbol, failure);
        }
    }

    /// Typed vkUnmapMemory dispatch.
    void unmapMemory(long a0, long a1) {
        try {
            command(UNMAP_MEMORY).invokeExact(MemorySegment.ofAddress(a0), MemorySegment.ofAddress(a1));
        } catch (Throwable failure) {
            throw new IllegalStateException(UNMAP_MEMORY.symbol, failure);
        }
    }

    /// Typed vkBeginCommandBuffer dispatch.
    int beginCommandBuffer(long a0, MemorySegment a1) {
        try {
            return (int) command(BEGIN_COMMAND_BUFFER).invokeExact(MemorySegment.ofAddress(a0), a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(BEGIN_COMMAND_BUFFER.symbol, failure);
        }
    }

    /// Typed vkUpdateDescriptorSets dispatch.
    void updateDescriptorSets(long a0, int a1, MemorySegment a2, int a3, long a4) {
        try {
            command(UPDATE_DESCRIPTOR_SETS).invokeExact(MemorySegment.ofAddress(a0), a1, a2, a3, MemorySegment.ofAddress(a4));
        } catch (Throwable failure) {
            throw new IllegalStateException(UPDATE_DESCRIPTOR_SETS.symbol, failure);
        }
    }

    /// Typed vkCmdBeginRenderPass dispatch.
    void cmdBeginRenderPass(long a0, MemorySegment a1, int a2) {
        try {
            command(CMD_BEGIN_RENDER_PASS).invokeExact(MemorySegment.ofAddress(a0), a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_BEGIN_RENDER_PASS.symbol, failure);
        }
    }

    /// Typed vkCmdEndRenderPass dispatch.
    void cmdEndRenderPass(long a0) {
        try {
            command(CMD_END_RENDER_PASS).invokeExact(MemorySegment.ofAddress(a0));
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_END_RENDER_PASS.symbol, failure);
        }
    }

    /// Typed vkCmdSetViewport dispatch.
    void cmdSetViewport(long a0, int a1, int a2, MemorySegment a3) {
        try {
            command(CMD_SET_VIEWPORT).invokeExact(MemorySegment.ofAddress(a0), a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_SET_VIEWPORT.symbol, failure);
        }
    }

    /// Typed vkCmdSetScissor dispatch.
    void cmdSetScissor(long a0, int a1, int a2, MemorySegment a3) {
        try {
            command(CMD_SET_SCISSOR).invokeExact(MemorySegment.ofAddress(a0), a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_SET_SCISSOR.symbol, failure);
        }
    }

    /// Typed vkCmdBindPipeline dispatch.
    void cmdBindPipeline(long a0, int a1, long a2) {
        try {
            command(CMD_BIND_PIPELINE).invokeExact(MemorySegment.ofAddress(a0), a1, MemorySegment.ofAddress(a2));
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_BIND_PIPELINE.symbol, failure);
        }
    }

    /// Typed vkCmdBindDescriptorSets dispatch.
    void cmdBindDescriptorSets(long a0, int a1, long a2, int a3, int a4, MemorySegment a5, int a6, MemorySegment a7) {
        try {
            command(CMD_BIND_DESCRIPTOR_SETS).invokeExact(MemorySegment.ofAddress(a0), a1, MemorySegment.ofAddress(a2), a3, a4, a5, a6, a7);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_BIND_DESCRIPTOR_SETS.symbol, failure);
        }
    }

    /// Typed vkCmdBindVertexBuffers dispatch.
    void cmdBindVertexBuffers(long a0, int a1, int a2, MemorySegment a3, MemorySegment a4) {
        try {
            command(CMD_BIND_VERTEX_BUFFERS).invokeExact(MemorySegment.ofAddress(a0), a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_BIND_VERTEX_BUFFERS.symbol, failure);
        }
    }

    /// Typed vkCmdDraw dispatch.
    void cmdDraw(long a0, int a1, int a2, int a3, int a4) {
        try {
            command(CMD_DRAW).invokeExact(MemorySegment.ofAddress(a0), a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_DRAW.symbol, failure);
        }
    }

    /// Typed vkCmdBindIndexBuffer dispatch.
    void cmdBindIndexBuffer(long a0, long a1, long a2, int a3) {
        try {
            command(CMD_BIND_INDEX_BUFFER).invokeExact(
                    MemorySegment.ofAddress(a0), MemorySegment.ofAddress(a1), a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_BIND_INDEX_BUFFER.symbol, failure);
        }
    }

    /// Typed vkCmdDrawIndexed dispatch.
    void cmdDrawIndexed(long a0, int a1, int a2, int a3, int a4, int a5) {
        try {
            command(CMD_DRAW_INDEXED).invokeExact(
                    MemorySegment.ofAddress(a0), a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_DRAW_INDEXED.symbol, failure);
        }
    }
}
