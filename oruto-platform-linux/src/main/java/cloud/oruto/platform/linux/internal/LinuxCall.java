package cloud.oruto.platform.linux.internal;

import cloud.oruto.platform.linux.internal.wayland.WaylandHost;
import cloud.oruto.platform.linux.internal.xcb.XcbHost;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// LP64 downcalls. Signatures use the return type followed by fixed argument types.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class LinuxCall {
    /// Library scoped to the owning display.
    private final SymbolLookup lookup;
    /// Symbol contracts shared with native-image generation.
    private final @Unmodifiable Map<String, String> signatures;
    /// Lazy optional symbols permit older system libraries.
    private final Map<String, MethodHandle> handles = new ConcurrentHashMap<>();

    /// Binds only on a supported host.
    public LinuxCall(String name, Arena arena, Map<String, String> signatures) {
        lookup = SymbolLookup.libraryLookup(name, arena);
        this.signatures = Map.copyOf(signatures);
    }

    /// Looks up an optional export.
    public @Nullable MemorySegment find(String name) {
        return lookup.find(name).orElse(null);
    }

    /// Maps signed and unsigned arguments to identical ABI widths.
    private static MemoryLayout layout(int code) {
        return switch (code) {
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            case 's' -> JAVA_SHORT;
            case 'b' -> JAVA_BYTE;
            case 'p' -> ADDRESS;
            default -> throw new IllegalArgumentException("Unknown ABI type " + code);
        };
    }

    /// Builds the descriptor used by both native calls and callbacks.
    public static FunctionDescriptor descriptor(String signature) {
        var args = signature.chars().skip(1).mapToObj(LinuxCall::layout).toArray(MemoryLayout[]::new);
        return signature.charAt(0) == 'v' ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(signature.charAt(0)), args);
    }

    /// Resolves an exported function with a declared signature.
    private MethodHandle bind(String symbol) {
        return Linker.nativeLinker().downcallHandle(lookup.find(symbol).orElseThrow(
                () -> new UnsupportedOperationException("Missing function " + symbol)),
                descriptor(Objects.requireNonNull(signatures.get(symbol), symbol)));
    }

    /// Narrows protocol integers to the declared C parameter widths.
    private @Nullable Object invoke(String symbol, Object[] args) {
        var call = handles.computeIfAbsent(symbol, this::bind);
        String sig = signatures.get(symbol);
        for (int n = 0; n < args.length; n++) {
            if (args[n] instanceof Number number) {
                switch (sig.charAt(n + 1)) {
                    case 'b' -> args[n] = number.byteValue();
                    case 's' -> args[n] = number.shortValue();
                    case 'i' -> args[n] = number.intValue();
                    case 'l' -> args[n] = number.longValue();
                    default -> throw new IllegalArgumentException("Expected address in " + symbol);
                }
            }
        }
        try {
            return call.invokeWithArguments(args);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native invocation failed: " + symbol, ex);
        }
    }

    /// Calls an integer function.
    public int i(String symbol, Object... args) { return ((Number) invoke(symbol, args)).intValue(); }
    /// Calls a long function.
    public long l(String symbol, Object... args) { return (long) invoke(symbol, args); }
    /// Calls a pointer function.
    public MemorySegment p(String symbol, Object... args) { return (MemorySegment) invoke(symbol, args); }
    /// Calls a void function.
    public void v(String symbol, Object... args) { invoke(symbol, args); }

    /// Stable distinct native-image entries independent of map iteration order.
    private static String entries(Collection<String> signatures) {
        return signatures.stream().distinct().sorted().map(s -> {
            descriptor(s);
            return "      {\"returnType\": " + type(s.charAt(0)) + ", \"parameterTypes\": ["
                    + s.chars().skip(1).mapToObj(LinuxCall::type).collect(Collectors.joining(", ")) + "]}";
        }).collect(Collectors.joining(",\n"));
    }

    /// Canonical native-image names.
    private static String type(int code) {
        String name = switch (code) {
            case 'v' -> "void";
            case 'p' -> "void*";
            case 'i' -> "int";
            case 's' -> "short";
            case 'b' -> "char";
            case 'l' -> "long long";
            default -> throw new IllegalArgumentException();
        };
        return "\"" + name + "\"";
    }

    /// Generates metadata without linking any shared object.
    public static String metadata() {
        var down = new ArrayList<>(LinuxEventLoop.CALLS.values());
        down.addAll(LinuxKeyboard.signatures().values());
        down.addAll(WaylandHost.signatures().values());
        down.addAll(XcbHost.signatures().values());
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + entries(down)
                + "\n    ],\n    \"upcalls\": [\n" + entries(WaylandHost.upcalls()) + "\n    ]\n  }\n}\n";
    }
}
