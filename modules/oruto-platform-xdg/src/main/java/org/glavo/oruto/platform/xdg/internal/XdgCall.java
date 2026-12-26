package org.glavo.oruto.platform.xdg.internal;

import org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost;
import org.glavo.oruto.platform.xdg.internal.xcb.XcbHost;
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
public final class XdgCall {
    /// Library scoped to the owning display.
    private final SymbolLookup lookup;
    /// Symbol contracts shared with native-image generation.
    private final @Unmodifiable Map<String, String> signatures;
    /// Lazy optional symbols permit older system libraries.
    private final Map<String, MethodHandle> handles = new ConcurrentHashMap<>();

    /// Binds only on a supported host.
    private XdgCall(SymbolLookup lookup, Map<String, String> signatures) {
        this.lookup = lookup;
        this.signatures = Map.copyOf(signatures);
    }

    /// Process ABI, independent of the vendor libc soname.
    public static XdgCall libc(Map<String, String> signatures) {
        var functions = new HashMap<>(signatures);
        if (functions.containsKey("poll") && bsd()) functions.put("poll", "ipii");
        return new XdgCall(Linker.nativeLinker().defaultLookup(), functions);
    }

    /// Returns the desktop user's real UID for EXTERNAL authentication.
    public static int uid() { return libc(Map.of("getuid", "i")).i("getuid"); }

    /// BSD uses unsigned int nfds_t and a different EAGAIN value.
    public static boolean bsd() { return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("bsd"); }

    /// O_RDWR | O_CREAT | O_EXCL for an unlink-on-open shared mapping.
    public static int shmFlags(String os) {
        return os.toLowerCase(Locale.ROOT).contains("bsd") ? 0xa02 : 0xc2;
    }

    /// Opens the first installed ABI, preferring versioned shared objects.
    public static XdgCall loadAny(Arena arena, List<String> candidates, Map<String, String> signatures) {
        for (String name : candidates) {
            try {
                return new XdgCall(SymbolLookup.libraryLookup(name, arena), signatures);
            } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) {
                // Try the next soname.
            }
        }
        throw new IllegalArgumentException("No installed library among " + candidates);
    }

    /// Allocates a close-on-exec pipe or releases both ends on error.
    public boolean pipe(MemorySegment pair) {
        if (i("pipe", pair) != 0) return false;
        int reader = pair.get(JAVA_INT, 0), writer = pair.get(JAVA_INT, 4);
        if (i("fcntl", reader, 2, 1) == 0 && i("fcntl", writer, 2, 1) == 0) return true;
        i("close", reader);
        i("close", writer);
        return false;
    }

    /// Isolated native storage for simultaneous readers and writers.
    private static final ThreadLocal<MemorySegment> STATE = ThreadLocal.withInitial(
            () -> Arena.ofAuto().allocate(Linker.Option.captureStateLayout()));

    /// POSIX errno captured atomically with the previous fallible call.
    public static int errno() {
        return STATE.get().get(JAVA_INT, Linker.Option.captureStateLayout().byteOffset(
                MemoryLayout.PathElement.groupElement("errno")));
    }

    /// Functions whose errors distinguish retry from disconnect.
    private static boolean capture(String name) {
        return switch (name) {
            case "poll", "read", "write", "wl_display_flush" -> true;
            default -> false;
        };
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
        var args = signature.chars().skip(1).mapToObj(XdgCall::layout).toArray(MemoryLayout[]::new);
        return signature.charAt(0) == 'v' ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(signature.charAt(0)), args);
    }

    /// Resolves an exported function with a declared signature.
    private MethodHandle bind(String symbol) {
        return adapt(link(symbol));
    }

    /// Binds a native function without a generic call adapter.
    private MethodHandle link(String symbol) {
        return Linker.nativeLinker().downcallHandle(lookup.find(symbol).orElseThrow(
                () -> new UnsupportedOperationException("Missing function " + symbol)),
                descriptor(Objects.requireNonNull(signatures.get(symbol), symbol)),
                capture(symbol) ? new Linker.Option[]{Linker.Option.captureCallState("errno")}
                        : (symbol.equals("fcntl") || symbol.equals("ioctl") || symbol.equals("open")) ? new Linker.Option[]{Linker.Option.firstVariadicArg(2)}
                        : new Linker.Option[0]);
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
            if (capture(symbol)) {
                var captured = new Object[args.length + 1];
                captured[0] = STATE.get();
                System.arraycopy(args, 0, captured, 1, args.length);
                return (Object) call.invokeExact(captured);
            }
            return (Object) call.invokeExact(args);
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
    private static String entries(Collection<String> signatures, String options) {
        return signatures.stream().distinct().sorted().map(s -> {
            descriptor(s);
            return "      {\"returnType\": " + type(s.charAt(0)) + ", \"parameterTypes\": ["
                    + s.chars().skip(1).mapToObj(XdgCall::type).collect(Collectors.joining(", ")) + "]" + options + "}";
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
        var down = new ArrayList<>(XdgEventLoop.CALLS.values());
        down.addAll(List.of("ii", "iipi"));
        down.addAll(XdgKeyboard.signatures().values());
        down.addAll(WaylandHost.signatures().values());
        down.addAll(XcbHost.signatures().values());
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + entries(down, "")
                + ",\n" + entries(List.of("ipli", "ipii", "lipl", "ip"), ", \"options\": {\"captureCallState\": true}")
                + ",\n" + entries(List.of("iiii", "iilp", "ipi"), ", \"options\": {\"firstVariadicArg\": 2}")
                + "\n    ],\n    \"upcalls\": [\n" + entries(WaylandHost.upcalls(), "") + "\n    ]\n  }\n}\n";
    }

    /// Adapts heterogeneous ABI signatures once during symbol resolution.
    private static java.lang.invoke.MethodHandle adapt(java.lang.invoke.MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(java.lang.invoke.MethodType.methodType(Object.class, Object[].class));
    }

    /// Poll and wake pipe functions stay monomorphic after the first event-loop turn.
    private final Map<String, MethodHandle> direct = new ConcurrentHashMap<>();

    /// Resolves only when the symbol is first used.
    private MethodHandle exact(String name) {
        var handle = direct.get(name);
        return handle != null ? handle : direct.computeIfAbsent(name, this::link);
    }

    /// BSD uses a narrower descriptor count.
    int poll(MemorySegment descriptors, int count, int timeout) {
        try {
            var method = exact("poll");
            if ("ipii".equals(signatures.get("poll"))) {
                return (int) method.invokeExact(STATE.get(), descriptors, count, timeout);
            }
            return (int) method.invokeExact(STATE.get(), descriptors, (long) count, timeout);
        } catch (Throwable failure) {
            throw new IllegalStateException("poll", failure);
        }
    }

    /// Reads or writes a wakeup without allocating argument arrays.
    long transfer(String name, int fd, MemorySegment data, long size) {
        try {
            return (long) exact(name).invokeExact(STATE.get(), fd, data, size);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }
}
