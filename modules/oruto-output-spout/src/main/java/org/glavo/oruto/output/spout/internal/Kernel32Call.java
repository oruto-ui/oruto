package org.glavo.oruto.output.spout.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import static java.lang.foreign.ValueLayout.*;

/// Win64 kernel calls with platform-neutral metadata generation.
@NotNullByDefault
public enum Kernel32Call {
    CreateFileMappingW("pppiiip"),
    OpenFileMappingW("piip"),
    MapViewOfFile("ppiiil"),
    UnmapViewOfFile("ip"),
    VirtualQuery("lppl"),
    CreateMutexW("ppip"),
    WaitForSingleObject("ipi"),
    ReleaseMutex("ip"),
    CreateSemaphoreW("ppiip"),
    ReleaseSemaphore("ipip"),
    CloseHandle("ip");

    /// Exact Win64 signature.
    private final FunctionDescriptor signature;

    /// Decodes the compact ABI.
    Kernel32Call(String code) {
        var args = new MemoryLayout[code.length() - 1];
        for (int i = 0; i < args.length; i++) args[i] = layout(code.charAt(i + 1));
        signature = FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    /// Lazy process-wide bindings.
    @NotNullByDefault
    @SuppressWarnings("restricted")
    private static final class Native {
        /// Capture-state layout for Win32 GetLastError.
        static final StructLayout STATE = Linker.Option.captureStateLayout();
        /// Field handle reading captured GetLastError without another downcall.
        static final VarHandle LAST_ERROR = STATE.varHandle(MemoryLayout.PathElement.groupElement("GetLastError"));
        /// Per-thread capture-state buffer for ReleaseSemaphore.
        static final ThreadLocal<MemorySegment> CAPTURE = ThreadLocal.withInitial(() -> Arena.ofAuto().allocate(STATE));
        /// Indexed by enum ordinal.
        static final MethodHandle @Unmodifiable [] METHODS = bind();
        /// Loads the system library only on first use.
        private static MethodHandle @Unmodifiable [] bind() {
            @Nullable String root = System.getenv("SystemRoot");
            var lib = SymbolLookup.libraryLookup(
                    Path.of(root == null || root.isBlank() ? "C:\\Windows" : root, "System32", "kernel32.dll"),
                    Arena.global());
            var linker = Linker.nativeLinker();
            return Arrays.stream(values()).map(c -> c == ReleaseSemaphore
                    ? linker.downcallHandle(lib.find(c.name()).orElseThrow(), c.signature,
                            Linker.Option.captureCallState("GetLastError"))
                    : linker.downcallHandle(lib.find(c.name()).orElseThrow(), c.signature))
                    .toArray(MethodHandle[]::new);
        }
    }

    /// Reads the last Win32 error captured by the most recent ReleaseSemaphore call on this thread.
    public static int lastError() {
        return (int) Native.LAST_ERROR.get(Native.CAPTURE.get(), 0L);
    }

    /// Direct native call for ABI pppiiip.
    public MemorySegment pointer(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4, MemorySegment a5) {
        try {
            var pointer = (MemorySegment) Native.METHODS[ordinal()].invokeExact(a0, a1, a2, a3, a4, a5);
            if (pointer.address() == 0) throw new IllegalStateException(name() + " failed");
            return pointer;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI piip.
    public MemorySegment pointer(int a0, int a1, MemorySegment a2) {
        try {
            var pointer = (MemorySegment) Native.METHODS[ordinal()].invokeExact(a0, a1, a2);
            if (pointer.address() == 0) throw new IllegalStateException(name() + " failed");
            return pointer;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI ppiiil.
    public MemorySegment pointer(MemorySegment a0, int a1, int a2, int a3, long a4) {
        try {
            var pointer = (MemorySegment) Native.METHODS[ordinal()].invokeExact(a0, a1, a2, a3, a4);
            if (pointer.address() == 0) throw new IllegalStateException(name() + " failed");
            return pointer;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI ip.
    public int invoke(MemorySegment a0) {
        try {
            return (int) Native.METHODS[ordinal()].invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI lppl.
    public long invoke(MemorySegment a0, MemorySegment a1, long a2) {
        try {
            return (long) Native.METHODS[ordinal()].invokeExact(a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI ppip.
    public MemorySegment pointer(MemorySegment a0, int a1, MemorySegment a2) {
        try {
            var pointer = (MemorySegment) Native.METHODS[ordinal()].invokeExact(a0, a1, a2);
            if (pointer.address() == 0) throw new IllegalStateException(name() + " failed");
            return pointer;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI ipi.
    public int invoke(MemorySegment a0, int a1) {
        try {
            return (int) Native.METHODS[ordinal()].invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI ppiip.
    public MemorySegment pointer(MemorySegment a0, int a1, int a2, MemorySegment a3) {
        try {
            var pointer = (MemorySegment) Native.METHODS[ordinal()].invokeExact(a0, a1, a2, a3);
            if (pointer.address() == 0) throw new IllegalStateException(name() + " failed");
            return pointer;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Direct native call for ABI ipip.
    public int invoke(MemorySegment a0, int a1, MemorySegment a2) {
        try {
            return (int) Native.METHODS[ordinal()].invokeExact(Native.CAPTURE.get(), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Handles are pointer-sized on the supported ABIs.
    private static MemoryLayout layout(char type) {
        return switch (type) {
            case 'p' -> ADDRESS;
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            default -> throw new IllegalArgumentException();
        };
    }

    /// Canonical metadata generated from the actual argument layouts.
    public static String metadata() {
        var signatures = new LinkedHashSet<String>();
        for (var call : values()) {
            var type = call.signature.returnLayout().map(Kernel32Call::type).orElse("void");
            var args = call.signature.argumentLayouts().stream().map(Kernel32Call::type)
                    .map(t -> "\"" + t + "\"").collect(Collectors.joining(", "));
            var suffix = call == ReleaseSemaphore ? ", \"options\": {\"captureCallState\": true}" : "";
            signatures.add("      {\"returnType\": \"" + type + "\", \"parameterTypes\": [" + args + "]" + suffix + "}");
        }
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", signatures) + "\n    ]\n  }\n}\n";
    }

    /// Canonical C type for this ABI.
    private static String type(MemoryLayout layout) {
        if (layout.equals(ADDRESS)) return "void*";
        if (layout.equals(JAVA_INT)) return "int";
        if (layout.equals(JAVA_LONG)) return "long long";
        throw new IllegalArgumentException(layout.toString());
    }
}
