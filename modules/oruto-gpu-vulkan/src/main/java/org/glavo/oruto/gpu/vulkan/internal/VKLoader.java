package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.nativeabi.ForeignCalls;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;

/// Owns one dispatch hierarchy and its library lifetime.
@NotNullByDefault
@SuppressWarnings("restricted")
final class VKLoader implements AutoCloseable {
    /// Whether the loader uses Win32 conventions.
    static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    /// Dispatch and adapter records can move to the rendering thread.
    final Arena arena = Arena.ofShared();
    /// Resolved signatures scoped to this device.
    private final EnumMap<VKCall, MethodHandle> handles = new EnumMap<>(VKCall.class);
    /// Owning Vulkan instance.
    long instance;
    /// Selected device, if created.
    long device;
    /// Active instance extensions.
    final Set<String> extensions = new LinkedHashSet<>();

    /// Starts a 1.1 instance with available platform extensions.
    VKLoader() {
        try {
            if (ADDRESS.byteSize() != 8) throw new UnsupportedOperationException("64-bit Vulkan required");
            handles.put(INSTANCE_PROC, ForeignCalls.adapt(Linker.nativeLinker().downcallHandle(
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
            return SymbolLookup.libraryLookup(org.glavo.oruto.win32.abi.Win32Libraries.system32Dll(name), arena);
        } catch (IllegalArgumentException missing) {
            throw new UnsupportedOperationException("Missing system library " + name, missing);
        }
    }

    /// Resolves each command through its owning dispatch scope.
    private MethodHandle resolve(VKCall fn) {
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
    long call(VKCall fn, Object... args) {
        @Nullable MethodHandle handle = handles.get(fn);
        if (handle == null) {
            handle = ForeignCalls.adapt(resolve(fn));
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
    private Set<String> names(VKCall fn, long adapter) {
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

    /// Physical device, preferred graphics family (or -1 if ineligible), and compute-queue support.
    @NotNullByDefault
    record Adapter(long physical, int family, boolean compute, MemorySegment properties) {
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
            long queueInfo = properties.get(JAVA_INT, 0) < 0x401000 ? -1L : graphicsFamilyInfo(adapter);
            int family = queueInfo < 0L ? -1 : (int) queueInfo;
            boolean compute = queueInfo >= 0L && (queueInfo >>> 32) != 0L;
            result.add(new Adapter(adapter, family, compute, properties));
        }
        return List.copyOf(result);
    }

    /// Packs the preferred graphics family index in the low 32 bits and its compute-support flag in bit 32,
    /// or returns {@code -1L} when no eligible graphics queue exists.
    private long graphicsFamilyInfo(long adapter) {
        var size = arena.allocate(JAVA_INT);
        call(FAMILIES, adapter, size, 0L);
        var families = arena.allocate(size.get(JAVA_INT, 0) * 24L, 4);
        call(FAMILIES, adapter, size, families);
        int selected = -1;
        boolean selectedCompute = false;
        for (int k = 0; k < size.get(JAVA_INT, 0); k++) {
            int flags = families.get(JAVA_INT, k * 24L);
            if ((flags & 1) == 0 || families.get(JAVA_INT, k * 24L + 4) == 0) continue;
            boolean hasCompute = (flags & 2) != 0; // VK_QUEUE_COMPUTE_BIT
            if (selected == -1 || (!selectedCompute && hasCompute)) {
                selected = k;
                selectedCompute = hasCompute;
            }
            if (WINDOWS && extensions.contains("VK_KHR_win32_surface") && call(WIN_PRESENT, adapter, k) != 0) {
                return Integer.toUnsignedLong(k) | (hasCompute ? (1L << 32) : 0L);
            }
        }
        return selected == -1 ? -1L : Integer.toUnsignedLong(selected) | (selectedCompute ? (1L << 32) : 0L);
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

    /// Hot command pointers keep their exact native types.
    private final MethodHandle[] commands = new MethodHandle[VKCall.values().length];

    /// Resolves each command once per device.
    private MethodHandle command(VKCall fn) {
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

    /// Typed vkCmdPipelineBarrier dispatch for image layout barriers.
    void cmdPipelineBarrier(long a0, int a1, int a2, int a3, int a4, long a5, int a6, long a7, int a8, MemorySegment a9) {
        try {
            command(BARRIER).invokeExact(MemorySegment.ofAddress(a0), a1, a2, a3, a4, MemorySegment.ofAddress(a5), a6, MemorySegment.ofAddress(a7), a8, a9);
        } catch (Throwable failure) {
            throw new IllegalStateException(BARRIER.symbol, failure);
        }
    }

    /// Typed vkCmdPipelineBarrier dispatch for a single global memory barrier.
    void cmdPipelineMemoryBarrier(long cmd, int srcStageMask, int dstStageMask, MemorySegment memoryBarrier) {
        try {
            command(BARRIER).invokeExact(
                    MemorySegment.ofAddress(cmd), srcStageMask, dstStageMask, 0,
                    1, memoryBarrier, 0, MemorySegment.NULL, 0, MemorySegment.NULL);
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

    /// Typed vkCmdDispatch dispatch.
    void cmdDispatch(long cmd, int groupCountX, int groupCountY, int groupCountZ) {
        try {
            command(CMD_DISPATCH).invokeExact(
                    MemorySegment.ofAddress(cmd), groupCountX, groupCountY, groupCountZ);
        } catch (Throwable failure) {
            throw new IllegalStateException(CMD_DISPATCH.symbol, failure);
        }
    }
}
