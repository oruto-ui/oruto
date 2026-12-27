package org.glavo.oruto.webview.system.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.*;
import java.util.*;
import java.util.stream.Collectors;
import static java.lang.foreign.ValueLayout.*;

/// Closed set of native browser ABIs, available without loading platform libraries.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class WebViewSystemMetadata {
    /// Registered function signatures.
    private static final @Unmodifiable List<String> DOWN = List.of(
            "ii", "iqp", "ipip", "ipppii", "ipipipiippp", "ippiilp", "ippiil", "ippiiip", "ipiiil", "vppi",
            "bpp", "bppp", "bpppp", "ibippp", "ip", "ipi", "ipl", "ipllii",
            "ipp", "ippi", "ippiip", "ippippp", "ippp", "ipppp", "ipppppp", "ipr", "lp",
            "lpppppi", "p", "pi", "pp", "ppi", "ppiipp", "ppl", "ppp",
            "pppRp", "pppb", "pppl", "pppp", "ppppl", "pppplb", "pppplp", "pppplpp", "ppppp",
            "v", "vp", "vpi", "vpii", "vpip", "vpp", "vppR", "vppb", "vppl",
            "vpplp", "vpplppppp", "vppp", "vpppp", "vppppp");
    /// Registered callback signatures.
    private static final @Unmodifiable List<String> UP = List.of(
            "ip", "ipip", "ippp", "pppp", "ppppppp", "vpip", "vpp", "vppp", "vpppp", "vppppp");
    /// Constant-time membership lookup sets matching {@link #DOWN} and {@link #UP}.
    private static final @Unmodifiable Set<String> DOWN_SET = Set.copyOf(DOWN);
    /// Constant-time callback membership lookup set.
    private static final @Unmodifiable Set<String> UP_SET = Set.copyOf(UP);
    /// No instances.
    private WebViewSystemMetadata() {}

    /// Maps signature characters to C layouts.
    private static MemoryLayout layout(char c) {
        return switch (c) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'i' -> JAVA_INT;
            case 'b' -> JAVA_BYTE;
            case 'q' -> MemoryLayout.structLayout(JAVA_INT, JAVA_INT, JAVA_INT);
            case 'r' -> MemoryLayout.structLayout(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT);
            case 'R' -> MemoryLayout.structLayout(MemoryLayout.structLayout(JAVA_DOUBLE, JAVA_DOUBLE),
                    MemoryLayout.structLayout(JAVA_DOUBLE, JAVA_DOUBLE));
            default -> throw new IllegalArgumentException("Invalid ABI " + c);
        };
    }

    /// Fixed prototype for an FFM call.
    private static FunctionDescriptor descriptor(String code) {
        var args = code.substring(1).chars().mapToObj(c -> layout((char)c)).toArray(MemoryLayout[]::new);
        return code.startsWith("v") ? FunctionDescriptor.ofVoid(args) : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    /// C names recognized by native-image.
    private static String type(char c) {
        return switch (c) {
            case 'v' -> "void";
            case 'p' -> "void*";
            case 'b' -> "char";
            case 'i' -> "int";
            case 'l' -> "long long";
            case 'q' -> "struct(int, int, int)";
            case 'r' -> "struct(int, int, int, int)";
            case 'R' -> "struct(struct(double, double), struct(double, double))";
            default -> throw new IllegalArgumentException();
        };
    }

    /// Canonical JSON entries.
    private static String entries(List<String> codes) {
        return codes.stream().map(code -> "      {\"returnType\": \"" + type(code.charAt(0))
                + "\", \"parameterTypes\": [" + code.substring(1).chars().mapToObj(c -> "\"" + type((char)c) + "\"")
                .collect(Collectors.joining(", ")) + "]}").collect(Collectors.joining(",\n"));
    }
    /// Complete GraalVM metadata.
    public static String metadata() {
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + entries(DOWN)
                + "\n    ],\n    \"upcalls\": [\n" + entries(UP) + "\n    ]\n  }\n}\n";
    }

    /// Reuses unbound handles for COM and Objective-C dispatch.
    private static final Map<String, MethodHandle> CALLS = new java.util.concurrent.ConcurrentHashMap<>();
    /// Invokes a registered prototype.
    static @Nullable Object call(String code, MemorySegment fn, Object... args) {
        if (!DOWN_SET.contains(code)) throw new IllegalArgumentException("Unregistered ABI " + code);
        var handle = CALLS.computeIfAbsent(code, WebViewSystemMetadata::link);
        try { return (Object) handle.invokeExact(fn, args); }
        catch (Throwable t) { throw new IllegalStateException("Native call " + code, t); }
    }

    /// Binds a statically named callback with an explicit lifetime.
    static MemorySegment stub(String code, MethodHandles.Lookup lookup, String name, Arena arena) {
        if (!UP_SET.contains(code)) throw new IllegalArgumentException("Unregistered callback " + code);
        var descriptor = descriptor(code);
        try {
            var method = lookup.findStatic(lookup.lookupClass(), name, descriptor.toMethodType());
            return Linker.nativeLinker().upcallStub(method, descriptor, arena);
        } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
    }

    /// Resolves one required system export.
    static MemorySegment symbol(SymbolLookup lib, String name) {
        return lib.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name));
    }
    /// Decodes a borrowed UTF-8 string before returning to native code.
    static String utf8(MemorySegment ptr) {
        return ptr.address() == 0 ? "" : ptr.reinterpret(Integer.MAX_VALUE).getString(0);
    }

    /// Keeps the entry pointer separate from the native arguments.
    private static java.lang.invoke.MethodHandle link(String code) {
        var handle = exact(code);
        return handle.asSpreader(Object[].class, handle.type().parameterCount() - 1)
                .asType(java.lang.invoke.MethodType.methodType(Object.class, MemorySegment.class, Object[].class));
    }

    /// Preserves native argument types for common callbacks and GLib iterations.
    private static final Map<String, MethodHandle> EXACT = new java.util.concurrent.ConcurrentHashMap<>();

    /// Links only the registered ABI.
    private static MethodHandle exact(String code) {
        if (!DOWN_SET.contains(code)) throw new IllegalArgumentException(code);
        return EXACT.computeIfAbsent(code, key -> Linker.nativeLinker().downcallHandle(descriptor(key)));
    }

    /// Executes a nonblocking GLib event-loop iteration.
    static int iteration(MemorySegment fn, MemorySegment context, int block) {
        try {
            return (int) exact("ipi").invokeExact(fn, context, block);
        } catch (Throwable failure) {
            throw new IllegalStateException("GLib iteration", failure);
        }
    }
}
