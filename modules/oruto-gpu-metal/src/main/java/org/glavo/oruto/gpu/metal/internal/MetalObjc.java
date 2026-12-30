package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.gpu.metal.MetalGPUBackendProvider;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.jetbrains.annotations.*;
import static java.lang.foreign.ValueLayout.*;

/// Fixed-signature message dispatch. Only the nested runtime links macOS symbols.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class MetalObjc {
    /// Function signatures include the return type followed by the native parameters.
    private static final @Unmodifiable Map<String, String> FUNCTIONS = Map.ofEntries(
            Map.entry("objc_getClass", "pp"),
            Map.entry("sel_registerName", "pp"),
            Map.entry("objc_autoreleasePoolPush", "p"),
            Map.entry("objc_autoreleasePoolPop", "vp"),
            Map.entry("MTLCreateSystemDefaultDevice", "p"),
            Map.entry("MTLCopyAllDevices", "p"),
            Map.entry("IOSurfaceLookup", "pi"),
            Map.entry("IOSurfaceCreate", "pp"),
            Map.entry("IOSurfaceGetID", "ip"),
            Map.entry("IOSurfaceGetBytesPerRow", "lp"),
            Map.entry("CFRelease", "vp"),
            Map.entry("CGColorSpaceCreateWithName", "pp"),
            Map.entry("CGColorSpaceRelease", "vp"));
    /// Message signatures omit the implicit receiver and selector.
    private static final @Unmodifiable List<String> MESSAGES = List.of(
            "p", "pp", "ppp", "pppp", "pl", "pll", "l", "ll", "b", "bp", "bpp",
            "v", "vl", "vd", "vp", "vb", "vpl", "vpll", "vll", "vlll", "vlllpl", "vllll", "vS", "vD", "vC",
            "vV", "vRlpl", "vplRl", "vpllOOpllO", "O", "pppl", "pb", "vpp");

    /// Utility class.
    private MetalObjc() {}

    /// Materializes the exact ABI argument types used by both linking and metadata.
    private static MemoryLayout layout(char c) {
        return switch (c) {
            case 'p' -> ADDRESS;
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            case 'd' -> JAVA_DOUBLE;
            case 'b' -> JAVA_BYTE;
            case 'O' -> MetalStructs.ORIGIN;
            case 'S' -> MetalStructs.SCISSOR;
            case 'R' -> MetalStructs.REGION;
            case 'D' -> MetalStructs.CG_SIZE;
            case 'C' -> MetalStructs.CLEAR_COLOR;
            case 'V' -> MetalStructs.VIEWPORT;
            default -> throw new IllegalArgumentException("Unknown Metal argument " + c);
        };
    }

    /// Adds the two Objective-C arguments before the declared parameters.
    private static FunctionDescriptor descriptor(String code, boolean message) {
        int prefix = message ? 2 : 0;
        var args = new MemoryLayout[prefix + code.length() - 1];
        if (message) args[0] = args[1] = ADDRESS;
        for (int i = 1; i < code.length(); i++) args[i - 1 + prefix] = layout(code.charAt(i));
        return code.charAt(0) == 'v' ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    /// GraalVM layout syntax including nested aggregate members.
    private static String type(MemoryLayout layout) {
        if (layout instanceof StructLayout group) return group.memberLayouts().stream()
                .map(MetalObjc::type).collect(Collectors.joining(", ", "struct(", ")"));
        if (layout instanceof AddressLayout) return "void*";
        if (layout instanceof ValueLayout.OfDouble) return "double";
        if (layout instanceof ValueLayout.OfLong) return "long long";
        if (layout instanceof ValueLayout.OfInt) return "int";
        if (layout instanceof ValueLayout.OfByte) return "char";
        throw new IllegalArgumentException(layout.toString());
    }

    /// Produces the published metadata without initializing a linker.
    public static String metadata() {
        var entries = new TreeSet<String>();
        var signatures = new ArrayList<FunctionDescriptor>();
        FUNCTIONS.values().forEach(code -> signatures.add(descriptor(code, false)));
        MESSAGES.forEach(code -> signatures.add(descriptor(code, true)));
        for (var fd : signatures) {
            var args = fd.argumentLayouts().stream().map(MetalObjc::type)
                    .map(t -> "\"" + t + "\"").collect(Collectors.joining(", "));
            entries.add("      {\"returnType\": \"" + fd.returnLayout().map(MetalObjc::type).orElse("void")
                    + "\", \"parameterTypes\": [" + args + "]}");
        }
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", entries) + "\n    ]\n  }\n}\n";
    }

    /// Probes the default adapter once, leaving unsupported hosts free to use software presentation.
    public static boolean isAvailable() { return Native.AVAILABLE; }

    /// Process-wide frameworks, fixed downcalls and interned selectors.
    @NotNullByDefault
    private static final class Native {
        /// Native methods and dispatch variants.
        static final Map<String, MethodHandle> CALLS = new HashMap<>();
        /// Selectors are interned by libobjc for the lifetime of the process.
        static final Map<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();
        /// Exact handles for fixed message overloads.
        static final java.util.Map<String, java.lang.invoke.MethodHandle> EXACT = new java.util.HashMap<>();
        /// CoreGraphics symbol lookup used to resolve named CGColorSpace constants.
        static @Nullable SymbolLookup CORE_GRAPHICS;
        /// Cached only after the dispatch tables are ready.
        static final boolean AVAILABLE = probe();

        /// Optional system frameworks can be absent even on a 64-bit Mac.
        @SuppressWarnings("try")
        private static boolean probe() {
            if (!MetalGPUBackendProvider.isAvailable(System.getProperty("os.name"), ADDRESS.byteSize())) return false;
            try {
                link();
                try (var scope = pool()) {
                    var device = defaultDevice();
                    if (device.address() == 0) return false;
                    release(device);
                    return true;
                }
            } catch (IllegalArgumentException | NoSuchElementException | IllegalCallerException | UnsatisfiedLinkError unavailable) {
                return false;
            }
        }

        /// Resolves frameworks through the dynamic loader, including the dyld shared cache.
        private static void link() {
            var linker = Linker.nativeLinker();
            var objc = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global());
            var lookup = objc;
            for (String name : List.of("Foundation", "QuartzCore", "Metal", "IOSurface", "CoreFoundation", "CoreGraphics")) {
                var fw = SymbolLookup.libraryLookup("/System/Library/Frameworks/" + name
                        + ".framework/" + name, Arena.global());
                if (name.equals("CoreGraphics")) CORE_GRAPHICS = fw;
                lookup = lookup.or(fw);
            }
            for (var entry : FUNCTIONS.entrySet()) {
                var address = lookup.find(entry.getKey());
                if (address.isEmpty() && entry.getKey().equals("MTLCopyAllDevices")) continue;
                CALLS.put(entry.getKey(), linker.downcallHandle(address.orElseThrow(), descriptor(entry.getValue(), false)));
            }
            String arch = System.getProperty("os.arch");
            boolean intel = arch.equals("x86_64") || arch.equals("amd64");
            for (var code : MESSAGES) {
                var fd = descriptor(code, true);
                // FFM supplies the hidden result address. Only Intel uses a separate dispatcher.
                boolean stret = intel && fd.returnLayout().orElse(ADDRESS).byteSize() > 16;
                var address = objc.find(stret ? "objc_msgSend_stret" : "objc_msgSend").orElseThrow();
                CALLS.put(code, linker.downcallHandle(address, fd));
            }
            EXACT.putAll(CALLS);
            CALLS.replaceAll((key, handle) -> adapt(handle));
        }
    }

    /// Applies a prelinked signature without inferring native types from selector text.
    private static @Nullable Object call(String key, Object... args) {
        @Nullable var method = Native.CALLS.get(key);
        if (method == null) throw new IllegalArgumentException("Unregistered Metal ABI " + key);
        try {
            return (Object) method.invokeExact(args);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal dispatch failed: " + key, failure);
        }
    }

    /// Looks up an interned class or selector name.
    private static MemorySegment lookup(String function, String name) {
        try (var arena = Arena.ofConfined()) {
            return (MemorySegment) call(function, arena.allocateFrom(name));
        }
    }

    /// A missing optional class returns nil.
    static MemorySegment cls(String name) { return lookup("objc_getClass", name); }

    /// Resolves a named method once.
    private static MemorySegment selector(String name) {
        return Native.SELECTORS.computeIfAbsent(name, n -> lookup("sel_registerName", n));
    }

    /// Distinguishes by-value structures from pointer parameters.
    @NotNullByDefault
    record Aggregate(char type, MemorySegment data) {}

    /// Integer aggregate, passed by value.
    static Aggregate words(MemorySegment data) {
        return new Aggregate(switch (Math.toIntExact(data.byteSize())) {
            case 24 -> 'O';
            case 32 -> 'S';
            case 48 -> 'R';
            default -> throw new IllegalArgumentException("Invalid Metal integer layout");
        }, data);
    }

    /// Floating-point aggregate, passed by value.
    static Aggregate doubles(MemorySegment data) {
        return new Aggregate(switch (Math.toIntExact(data.byteSize())) {
            case 16 -> 'D';
            case 32 -> 'C';
            case 48 -> 'V';
            default -> throw new IllegalArgumentException("Invalid Metal floating layout");
        }, data);
    }

    /// Dispatches only registered combinations of primitive and aggregate parameters.
    private static @Nullable Object message(char result, MemorySegment receiver, String name, Object[] args) {
        var code = new StringBuilder().append(result);
        var values = new Object[args.length + 2];
        values[0] = receiver;
        values[1] = selector(name);
        for (int i = 0; i < args.length; i++) {
            var arg = args[i];
            code.append(switch (arg) {
                case Long ignored -> 'l';
                case Double ignored -> 'd';
                case Byte ignored -> 'b';
                case MemorySegment ignored -> 'p';
                case Aggregate group -> group.type;
                default -> throw new IllegalArgumentException("Invalid parameter for " + name);
            });
            values[i + 2] = arg instanceof Aggregate group ? group.data : arg;
        }
        return call(code.toString(), values);
    }

    /// Creates an owned surface.
    static MemorySegment ioSurfaceCreate(MemorySegment dict) { return (MemorySegment) call("IOSurfaceCreate", dict); }
    /// Global surface identifier.
    static int ioSurfaceGetId(MemorySegment surface) { return (int) call("IOSurfaceGetID", surface); }
    /// Actual storage stride.
    static long ioSurfaceGetBytesPerRow(MemorySegment surface) { return (long) call("IOSurfaceGetBytesPerRow", surface); }
    /// Balances a CoreFoundation create operation.
    static void cfRelease(MemorySegment ref) { call("CFRelease", ref); }
    /// Creates an owned CGColorSpace from a CoreGraphics symbol name such as {@code kCGColorSpaceDisplayP3}.
    static MemorySegment createCgColorSpace(String symbolName) {
        @Nullable var cg = Native.CORE_GRAPHICS;
        if (cg == null) return MemorySegment.NULL;
        var sym = cg.find(symbolName);
        if (sym.isEmpty()) return MemorySegment.NULL;
        var cfName = sym.orElseThrow().reinterpret(8).get(ADDRESS, 0);
        if (cfName.address() == 0) return MemorySegment.NULL;
        return (MemorySegment) call("CGColorSpaceCreateWithName", cfName);
    }
    /// Releases a CGColorSpace created by {@link #createCgColorSpace(String)}.
    static void releaseCgColorSpace(MemorySegment colorSpace) {
        if (colorSpace.address() != 0) call("CGColorSpaceRelease", colorSpace);
    }

    /// Pointer-valued method.
    static MemorySegment ptr(MemorySegment receiver, String name, Object... args) {
        return (MemorySegment) message('p', receiver, name, args);
    }

    /// Void method.
    static void send(MemorySegment receiver, String name, Object... args) { message('v', receiver, name, args); }

    /// NSUInteger result on both supported ABIs.
    static long number(MemorySegment receiver, String name, Object... args) {
        return (long) message('l', receiver, name, args);
    }

    /// BOOL result on both supported ABIs.
    static boolean bool(MemorySegment receiver, String name, Object... args) {
        return (byte) message('b', receiver, name, args) != 0;
    }

    /// Checks optional runtime features.
    static boolean responds(MemorySegment receiver, String name) {
        return receiver.address() != 0 && bool(receiver, "respondsToSelector:", selector(name));
    }

    /// Owned default GPU reference.
    static MemorySegment defaultDevice() { return (MemorySegment) call("MTLCreateSystemDefaultDevice"); }

    /// Owned NSArray, or nil on systems without multi-device discovery.
    static MemorySegment copyDevices() {
        return Native.CALLS.containsKey("MTLCopyAllDevices") ? (MemorySegment) call("MTLCopyAllDevices")
                : MemorySegment.NULL;
    }

    /// Retains the selected device before balancing the array's copy reference.
    static MemorySegment acquireDevice(int index) {
        if (index < 0) return defaultDevice();
        try (var array = new Owned(copyDevices())) {
            var devices = array.object();
            if (devices.address() == 0) {
                if (index == 0) return defaultDevice();
            } else if (index < number(devices, "count")) {
                return retain(ptr(devices, "objectAtIndex:", (long) index));
            }
            throw new IllegalStateException("Unknown Metal adapter " + index);
        }
    }

    /// Scopes a temporary create or copy reference, including nil.
    @NotNullByDefault
    record Owned(MemorySegment object) implements AutoCloseable {
        /// Balances the reference before the surrounding autorelease pool drains.
        @Override public void close() { release(object); }
    }

    /// Converts a borrowed object to an owned object.
    static MemorySegment retain(MemorySegment object) { return ptr(object, "retain"); }

    /// Balances one created or retained reference.
    static void release(MemorySegment object) { if (object.address() != 0) send(object, "release"); }

    /// Creates a temporary NSString within the caller's autorelease pool.
    static MemorySegment string(String value) {
        try (var arena = Arena.ofConfined()) {
            return ptr(cls("NSString"), "stringWithUTF8String:", arena.allocateFrom(value));
        }
    }

    /// Copies a borrowed UTF-8 string before draining its pool.
    static String text(MemorySegment object) {
        if (object.address() == 0) return "";
        long bytes = number(object, "lengthOfBytesUsingEncoding:", 4L);
        return ptr(object, "UTF8String").reinterpret(bytes + 1).getString(0);
    }

    /// Foundation release used by shader compilation and binary archive keys.
    @NotNullByDefault
    record SystemVersion(int major, int minor, int patch) {
        /// Preserves the existing release component of the cache filename.
        @Override public String toString() { return major + "." + minor + "." + patch; }
    }

    /// All Metal-capable macOS releases provide NSOperatingSystemVersion.
    static SystemVersion osVersion() {
        try (var arena = Arena.ofConfined()) {
            var info = ptr(cls("NSProcessInfo"), "processInfo");
            var version = (MemorySegment) call("O", arena, info, selector("operatingSystemVersion"));
            return new SystemVersion((int) version.get(JAVA_LONG, 0), (int) version.get(JAVA_LONG, 8),
                    (int) version.get(JAVA_LONG, 16));
        }
    }

    /// Opens a thread-local autorelease scope.
    static Pool pool() { return new Pool((MemorySegment) call("objc_autoreleasePoolPush")); }

    /// Must close on the creating thread, in stack order.
    @NotNullByDefault
    record Pool(MemorySegment token) implements AutoCloseable {
        /// Drains objects autoreleased since push.
        @Override public void close() { call("objc_autoreleasePoolPop", token); }
    }

    /// Returns an owned IOSurface reference.
    static MemorySegment ioSurfaceLookup(int id) { return (MemorySegment) call("IOSurfaceLookup", id); }

    /// Adapts heterogeneous ABI signatures once during symbol resolution.
    private static java.lang.invoke.MethodHandle adapt(java.lang.invoke.MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(java.lang.invoke.MethodType.methodType(Object.class, Object[].class));
    }

    /// Direct Objective-C message with ABI p.
    static MemorySegment ptr(MemorySegment receiver, String name) {
        try {
            return (MemorySegment) Native.EXACT.get("p").invokeExact(receiver, selector(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pp.
    static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0) {
        try {
            return (MemorySegment) Native.EXACT.get("pp").invokeExact(receiver, selector(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI ppp.
    static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1) {
        try {
            return (MemorySegment) Native.EXACT.get("ppp").invokeExact(receiver, selector(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pppp.
    static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            return (MemorySegment) Native.EXACT.get("pppp").invokeExact(receiver, selector(name), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI v.
    static void send(MemorySegment receiver, String name) {
        try {
            Native.EXACT.get("v").invokeExact(receiver, selector(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vp.
    static void send(MemorySegment receiver, String name, MemorySegment a0) {
        try {
            Native.EXACT.get("vp").invokeExact(receiver, selector(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vpp.
    static void send(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1) {
        try {
            Native.EXACT.get("vpp").invokeExact(receiver, selector(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI l.
    static long number(MemorySegment receiver, String name) {
        try {
            return (long) Native.EXACT.get("l").invokeExact(receiver, selector(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI b.
    static boolean bool(MemorySegment receiver, String name) {
        try {
            return (byte) Native.EXACT.get("b").invokeExact(receiver, selector(name)) != 0;
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vb.
    static void send(MemorySegment receiver, String name, byte a0) {
        try {
            Native.EXACT.get("vb").invokeExact(receiver, selector(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pl.
    static MemorySegment ptr(MemorySegment receiver, String name, long a0) {
        try {
            return (MemorySegment) Native.EXACT.get("pl").invokeExact(receiver, selector(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pll.
    static MemorySegment ptr(MemorySegment receiver, String name, long a0, long a1) {
        try {
            return (MemorySegment) Native.EXACT.get("pll").invokeExact(receiver, selector(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vl.
    static void send(MemorySegment receiver, String name, long a0) {
        try {
            Native.EXACT.get("vl").invokeExact(receiver, selector(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vpl.
    static void send(MemorySegment receiver, String name, MemorySegment a0, long a1) {
        try {
            Native.EXACT.get("vpl").invokeExact(receiver, selector(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vpll.
    static void send(MemorySegment receiver, String name, MemorySegment a0, long a1, long a2) {
        try {
            Native.EXACT.get("vpll").invokeExact(receiver, selector(name), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vll.
    static void send(MemorySegment receiver, String name, long a0, long a1) {
        try {
            Native.EXACT.get("vll").invokeExact(receiver, selector(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vllll.
    static void send(MemorySegment receiver, String name, long a0, long a1, long a2, long a3) {
        try {
            Native.EXACT.get("vllll").invokeExact(receiver, selector(name), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI ll.
    static long number(MemorySegment receiver, String name, long a0) {
        try {
            return (long) Native.EXACT.get("ll").invokeExact(receiver, selector(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }
}
