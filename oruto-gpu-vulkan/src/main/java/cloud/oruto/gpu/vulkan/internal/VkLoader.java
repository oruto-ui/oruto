package cloud.oruto.gpu.vulkan.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;
import static cloud.oruto.gpu.vulkan.internal.VkCall.*;
import static cloud.oruto.gpu.vulkan.internal.VkUtil.*;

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
            handles.put(INSTANCE_PROC, Linker.nativeLinker().downcallHandle(
                    library().find(INSTANCE_PROC.symbol).orElseThrow(), INSTANCE_PROC.signature));
            var available = extensions(0);
            for (String name : List.of("VK_KHR_surface", "VK_KHR_win32_surface", "VK_KHR_wayland_surface",
                    "VK_KHR_xcb_surface", "VK_EXT_metal_surface", "VK_KHR_portability_enumeration")) {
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
            return SymbolLookup.libraryLookup(Path.of(System.getenv("SystemRoot"), "System32", name), arena);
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
            handle = resolve(fn);
            handles.put(fn, handle);
        }
        var types = fn.signature.argumentLayouts();
        if (types.size() != args.length) throw new IllegalArgumentException(fn.symbol);
        for (int k = 0; k < args.length; k++) {
            if (types.get(k) == ADDRESS && args[k] instanceof Number n) args[k] = MemorySegment.ofAddress(n.longValue());
        }
        try {
            @Nullable Object result = handle.invokeWithArguments(args);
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

    /// Graphics-capable physical device and preferred queue family.
    @NotNullByDefault
    record Adapter(long physical, int family, MemorySegment properties) {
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

    /// Returns eligible adapters in loader enumeration order.
    List<Adapter> adapters() {
        var count = arena.allocate(JAVA_INT);
        success(call(PHYSICAL_DEVICES, instance, count, 0L));
        var list = arena.allocate(ADDRESS, count.get(JAVA_INT, 0));
        success(call(PHYSICAL_DEVICES, instance, count, list));
        var result = new ArrayList<Adapter>();
        for (int n = 0; n < count.get(JAVA_INT, 0); n++) {
            long adapter = list.getAtIndex(JAVA_LONG, n);
            var properties = arena.allocate(1024, 8);
            call(PROPERTIES, adapter, properties);
            if (properties.get(JAVA_INT, 0) < 0x401000) continue;
            var size = arena.allocate(JAVA_INT);
            call(FAMILIES, adapter, size, 0L);
            var families = arena.allocate(size.get(JAVA_INT, 0) * 24L, 4);
            call(FAMILIES, adapter, size, families);
            int selected = -1;
            for (int k = 0; k < size.get(JAVA_INT, 0); k++) {
                if ((families.get(JAVA_INT, k * 24L) & 1) == 0) continue;
                if (selected == -1) selected = k;
                if (WINDOWS && extensions.contains("VK_KHR_win32_surface") && call(WIN_PRESENT, adapter, k) != 0) {
                    selected = k;
                    break;
                }
            }
            if (selected >= 0) result.add(new Adapter(adapter, selected, properties));
        }
        return result;
    }

    /// Checks setup results before a logical device exists.
    static void success(long code) {
        if (code == -9) throw new UnsupportedOperationException("VK_ERROR_INCOMPATIBLE_DRIVER");
        if (code != 0) throw new IllegalStateException("Vulkan result " + code);
    }

    /// Destroys dispatch roots before unloading libraries.
    @Override public void close() {
        if (!arena.scope().isAlive()) return;
        if (device != 0) call(DESTROY_DEVICE, device, 0L);
        if (instance != 0) call(DESTROY_INSTANCE, instance, 0L);
        arena.close();
    }
}
