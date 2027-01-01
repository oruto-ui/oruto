package org.glavo.oruto.media.mpv.internal;

import org.glavo.oruto.media.mpv.MPVProbeStatus;
import org.glavo.oruto.win32.abi.Win32Libraries;
import org.glavo.oruto.win32.abi.WindowsABI;
import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

import static java.lang.foreign.MemorySegment.NULL;

/// Loads a concrete DLL with its own directory included in dependency resolution.
@NotNullByDefault
@SuppressWarnings("restricted")
final class WindowsLibrary {
    /// Process-lifetime system library.
    private static final SymbolLookup KERNEL = SymbolLookup.libraryLookup(Win32Libraries.system32Dll("kernel32.dll"), Arena.global());
    /// Loads with per-call search flags.
    private static final MethodHandle LOAD = bind(MPVNativeABI.LoadLibraryExW);
    /// Captures the error before JVM transitions can overwrite the thread's last error.
    private static final StructLayout STATE = Linker.Option.captureStateLayout();
    /// Windows error field within the native call state.
    private static final long ERROR = STATE.byteOffset(MemoryLayout.PathElement.groupElement("GetLastError"));
    /// Resolves exported functions on this library only.
    private static final MethodHandle ADDRESS = bind(MPVNativeABI.GetProcAddress);
    /// Releases only unsuccessful probes.
    private static final MethodHandle FREE = bind(MPVNativeABI.FreeLibrary);

    /// Static loader operations.
    private WindowsLibrary() {}

    /// Links kernel functions once.
    private static MethodHandle bind(MPVNativeABI api) {
        var address = KERNEL.find(api.name()).orElseThrow();
        var linker = Linker.nativeLinker();
        var opts = WindowsABI.options();
        return api == MPVNativeABI.LoadLibraryExW
                ? linker.downcallHandle(address, api.descriptor,
                        withCapture(opts, Linker.Option.captureCallState("GetLastError")))
                : linker.downcallHandle(address, api.descriptor, opts);
    }

    /// Appends an extra linker option to {@code base}.
    private static Linker.Option[] withCapture(Linker.Option[] base, Linker.Option extra) {
        var combined = java.util.Arrays.copyOf(base, base.length + 1);
        combined[base.length] = extra;
        return combined;
    }

    /// Acquires a module and binds its lifetime to the library cache entry.
    static SymbolLookup load(Path path, Arena lifetime) {
        try (var arena = Arena.ofConfined()) {
            var file = arena.allocateFrom(path.toString(), StandardCharsets.UTF_16LE);
            var state = arena.allocate(STATE);
            MemorySegment handle;
            try {
                handle = (MemorySegment) LOAD.invokeExact(state, file, NULL, 0x1100);
            } catch (Throwable failure) {
                throw new IllegalStateException("LoadLibraryExW failed", failure);
            }
            if (handle.address() == 0) {
                int code = state.get(ValueLayout.JAVA_INT, ERROR);
                var status = switch (code) {
                    case 2, 3 -> MPVProbeStatus.NOT_FOUND;
                    case 126 -> MPVProbeStatus.MISSING_DEPENDENCIES;
                    case 193, 216 -> MPVProbeStatus.WRONG_ARCHITECTURE;
                    default -> MPVProbeStatus.LOAD_FAILED;
                };
                throw new MPVLibrary.Failure(status, "LoadLibraryExW failed with Windows error " + code);
            }
            handle.reinterpret(1, lifetime, WindowsLibrary::release);
            return name -> find(handle, name);
        }
    }

    /// Looks up an ASCII export.
    private static Optional<MemorySegment> find(MemorySegment handle, String name) {
        try (var arena = Arena.ofConfined()) {
            var address = (MemorySegment) ADDRESS.invokeExact(handle, arena.allocateFrom(name));
            return address.address() == 0 ? Optional.empty() : Optional.of(address);
        } catch (Throwable failure) {
            throw new IllegalStateException("GetProcAddress failed", failure);
        }
    }

    /// Balances the unsuccessful load after all clients have been destroyed.
    private static void release(MemorySegment handle) {
        try {
            int result = (int) FREE.invokeExact(handle);
            if (result == 0) throw new IllegalStateException("FreeLibrary failed");
        } catch (Throwable failure) {
            throw new IllegalStateException("Unable to release library", failure);
        }
    }
}
