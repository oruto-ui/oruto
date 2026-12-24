package cloud.oruto.output.spout.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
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
    GetLastError("i"),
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
        /// Indexed by enum ordinal.
        static final MethodHandle @Unmodifiable [] METHODS = bind();
        /// Loads the system library only on first use.
        private static MethodHandle @Unmodifiable [] bind() {
            var lib = SymbolLookup.libraryLookup(Path.of(System.getenv("SystemRoot"), "System32", "kernel32.dll"), Arena.global());
            var linker = Linker.nativeLinker();
            return Arrays.stream(values()).map(c -> linker.downcallHandle(lib.find(c.name()).orElseThrow(), c.signature))
                    .toArray(MethodHandle[]::new);
        }
    }

    /// Invokes a fixed-signature kernel call.
    public Object invoke(Object... args) {
        try {
            return Native.METHODS[ordinal()].invokeWithArguments(args);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Requires a successful handle or view allocation.
    public MemorySegment pointer(Object... args) {
        var pointer = (MemorySegment) invoke(args);
        if (pointer.address() == 0) throw new IllegalStateException(name() + " failed");
        return pointer;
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
            signatures.add("      {\"returnType\": \"" + type + "\", \"parameterTypes\": [" + args + "]}");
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
