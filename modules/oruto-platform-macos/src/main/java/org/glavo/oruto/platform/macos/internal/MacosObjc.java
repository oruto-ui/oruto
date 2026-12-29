package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import static java.lang.foreign.ValueLayout.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacosStructs.*;

/// Fixed LP64 signatures. Loading metadata never initializes AppKit.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class MacosObjc {
    /// Absolute framework symbols with their result and parameter types.
    private static final @Unmodifiable Map<String,String> FUNCTIONS = Map.ofEntries(
            Map.entry("GetApplicationEventTarget","p"), Map.entry("InstallEventHandler","ipplppp"),
            Map.entry("RegisterEventHotKey","iiiKpip"), Map.entry("UnregisterEventHotKey","ip"),
            Map.entry("GetEventParameter","ipiiplpp"), Map.entry("RemoveEventHandler","ip"),
            Map.entry("pthread_main_np","i"), Map.entry("objc_getClass","pp"),
            Map.entry("sel_registerName","pp"), Map.entry("objc_allocateClassPair","pppl"),
            Map.entry("class_addMethod","bpppp"), Map.entry("objc_registerClassPair","vp"),
            Map.entry("objc_getProtocol","pp"), Map.entry("class_addProtocol","bpp"),
            Map.entry("objc_autoreleasePoolPush","p"), Map.entry("objc_autoreleasePoolPop","vp"),
            Map.entry("CGColorSpaceCreateDeviceRGB","p"), Map.entry("CGColorSpaceRelease","vp"),
            Map.entry("CFDataCreate","pppl"), Map.entry("CFRelease","vp"),
            Map.entry("CGDataProviderCreateWithCFData","pp"), Map.entry("CGDataProviderRelease","vp"),
            Map.entry("CGDisplayCreateImage","pi"), Map.entry("CGWindowListCreateImage","pRiii"),
            Map.entry("CGPreflightScreenCaptureAccess","b"),
            Map.entry("CGImageGetWidth","lp"), Map.entry("CGImageGetHeight","lp"),
            Map.entry("CGBitmapContextCreate","ppllllpi"), Map.entry("CGContextDrawImage","vpRp"),
            Map.entry("CGContextRelease","vp"),
            Map.entry("CGImageCreate","plllllpippbi"), Map.entry("CGImageRelease","vp"),
            Map.entry("CGAssociateMouseAndMouseCursorPosition","ii"),
            Map.entry("IOPMAssertionCreateWithName","ipipp"), Map.entry("IOPMAssertionRelease","ii"),
            Map.entry("IOPSCopyPowerSourcesInfo","p"), Map.entry("IOPSCopyPowerSourcesList","pp"),
            Map.entry("IOPSGetPowerSourceDescription","ppp"), Map.entry("NSAccessibilityPostNotification","vpp"));
    /// Objective-C signatures omit self and _cmd.
    private static final @Unmodifiable List<String> MESSAGES = List.of(
            "f","p","pp","ppp","pppp","ppl","pl","pd","pR","pRllb","plppb","pdpppb","plPldlpsll",
            "l","ll","s","d","b","bp","bpp","v","vp","vpp","vppp","vpppp","vl","vd","vb","vpb",
            "vP","vpl","vR","vRb","P","PP","PPp","R","RR","RRp","V","bl","pRlpp","ppP");
    /// Callback signatures include implicit parameters.
    private static final @Unmodifiable List<String> CALLBACKS = List.of(
            "bpp","bppp","vpp","vppp","ppp","pppP","pppl","lppp","lppP",
            "vpppNN","vpppN","Npp","RppNp","pppNp","vppb","vpl","ppppll","Rpp","ippp");
    /// Static bridge only.
    private MacosObjc() {}
    /// Native type for one signature character.
    private static MemoryLayout layout(char c) {
        return switch (c) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'b' -> JAVA_BYTE;
            case 's' -> JAVA_SHORT;
            case 'i' -> JAVA_INT;
            case 'f' -> JAVA_FLOAT;
            case 'd' -> JAVA_DOUBLE;
            case 'K' -> MemoryLayout.structLayout(JAVA_INT,JAVA_INT);
            case 'P' -> POINT;
            case 'R' -> RECT;
            case 'N' -> RANGE;
            case 'V' -> MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG);
            default -> throw new IllegalArgumentException("Unknown ABI code " + c);
        };
    }
    /// Inserts receiver and selector for messages.
    private static String full(String code) { return code.charAt(0) + "pp" + code.substring(1); }
    /// Fixed non-variadic ABI.
    private static FunctionDescriptor descriptor(String code) {
        var args = code.substring(1).chars().mapToObj(c -> layout((char)c)).toArray(MemoryLayout[]::new);
        return code.startsWith("v") ? FunctionDescriptor.ofVoid(args) : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }
    /// Native Image layout notation.
    private static String type(char c) {
        return switch (c) {
            case 'v' -> "void"; case 'p' -> "void*"; case 'l' -> "long long"; case 'b' -> "char";
            case 's' -> "short"; case 'i' -> "int"; case 'd' -> "double"; case 'f' -> "float";
            case 'K' -> "struct(int, int)";
            case 'P' -> "struct(double, double)";
            case 'N' -> "struct(long long, long long)";
            case 'V' -> "struct(long long, long long, long long)";
            case 'R' -> "struct(" + type('P') + ", " + type('P') + ")";
            default -> throw new IllegalArgumentException();
        };
    }
    /// Canonically sorted signature table.
    private static String entries(Collection<String> codes) {
        return codes.stream().distinct().sorted().map(code -> {
            var args = code.substring(1).chars().mapToObj(c -> "\"" + type((char)c) + "\"")
                    .collect(Collectors.joining(", "));
            return "      {\"returnType\": \"" + type(code.charAt(0)) + "\", \"parameterTypes\": [" + args + "]}";
        }).collect(Collectors.joining(",\n"));
    }
    /// All ABI descriptors used by the module.
    public static String metadata() {
        var down = new ArrayList<>(FUNCTIONS.values());
        MESSAGES.forEach(code -> down.add(full(code)));
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + entries(down)
                + "\n    ],\n    \"upcalls\": [\n" + entries(CALLBACKS) + "\n    ]\n  }\n}\n";
    }
    /// Checks the process main thread before loading any AppKit framework.
    public static boolean mainThread() {
        var linker = Linker.nativeLinker();
        var guard = linker.downcallHandle(linker.defaultLookup().find("pthread_main_np").orElseThrow(), descriptor("i"));
        try { return (int)guard.invokeExact() != 0; }
        catch (Throwable failure) { throw new IllegalStateException("Cannot verify the AppKit thread", failure); }
    }
    /// Process lifetime matches runtime-registered classes.
    @NotNullByDefault
    private static final class Native {
        /// Fixed downcalls.
        static final Map<String, MethodHandle> HANDLES = new HashMap<>();
        /// Selector table.
        static final Map<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();
        /// Loaded system exports.
        static final SymbolLookup SYMBOLS;
        /// Exact handles for fixed message overloads.
        static final java.util.Map<String, java.lang.invoke.MethodHandle> EXACT = new java.util.HashMap<>();
        static {
            var linker = Linker.nativeLinker();
            var symbols = linker.defaultLookup().or(SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global()));
            for (var name : List.of("Foundation","CoreGraphics","CoreFoundation","QuartzCore","AppKit","Carbon","IOKit"))
                symbols = symbols.or(SymbolLookup.libraryLookup("/System/Library/Frameworks/" + name
                        + ".framework/" + name, Arena.global()));
            try {
                symbols = symbols.or(SymbolLookup.libraryLookup(
                        "/System/Library/Frameworks/GameController.framework/GameController", Arena.global()));
            } catch (IllegalArgumentException ignored) {
                // Desktop services remain available without game controllers.
            }
            SYMBOLS = symbols;
            FUNCTIONS.forEach((name, code) -> {
                if (name.startsWith("IOPMAssertion") || name.equals("CGAssociateMouseAndMouseCursorPosition")
                        || name.equals("CGDisplayCreateImage") || name.equals("CGWindowListCreateImage")
                        || name.equals("CGPreflightScreenCaptureAccess")) {
                    SYMBOLS.find(name).ifPresent(address -> HANDLES.put(name, linker.downcallHandle(address, descriptor(code))));
                } else HANDLES.put(name, linker.downcallHandle(symbol(name), descriptor(code)));
            });
            boolean intel = Set.of("amd64","x86_64").contains(System.getProperty("os.arch"));
            for (var code : MESSAGES) {
                var fd = descriptor(full(code));
                boolean stret = intel && fd.returnLayout().orElse(ADDRESS).byteSize() > 16;
                var address = symbol(stret ? "objc_msgSend_stret" : "objc_msgSend");
                HANDLES.put(code, linker.downcallHandle(address, fd));
            }
            EXACT.putAll(HANDLES);
            HANDLES.replaceAll((key, handle) -> adapt(handle));
        }
    }
    /// Tests for an optional native entry point.
    public static boolean available(String name) { return Native.HANDLES.containsKey(name); }
    /// Required native symbol.
    public static MemorySegment symbol(String name) { return Native.SYMBOLS.find(name).orElseThrow(); }
    /// Dispatches a prelinked fixed signature.
    public static Object call(String name, Object... args) {
        try {
            var method = Objects.requireNonNull(Native.HANDLES.get(name), name);
            return Objects.requireNonNullElse((Object) method.invokeExact(args), NULL);
        } catch (Throwable failure) { throw new IllegalStateException("AppKit call failed: " + name, failure); }
    }
    /// Looks up a class, protocol or selector.
    public static MemorySegment lookup(String function, String name) {
        try (var a = Arena.ofConfined()) { return (MemorySegment) call(function, a.allocateFrom(name)); }
    }
    /// Objective-C class.
    public static MemorySegment cls(String name) { return lookup("objc_getClass", name); }
    /// Interned selector.
    public static MemorySegment sel(String name) {
        return Native.SELECTORS.computeIfAbsent(name, n -> lookup("sel_registerName", n));
    }
    /// Tests an optional selector without sending messages to a missing receiver.
    public static boolean responds(MemorySegment receiver, String selectorName) {
        return receiver.address() != 0 && (byte) msg("bp", receiver, "respondsToSelector:", sel(selectorName)) != 0;
    }
    /// Dispatches a typed message including optional aggregate result storage.
    public static Object msg(String code, MemorySegment receiver, String name, Object... args) {
        int n = code.startsWith("R") || code.startsWith("P") || code.startsWith("V") ? 1 : 0;
        var values = new Object[args.length + 2];
        if (n == 1) values[0] = args[0];
        values[n] = receiver;
        values[n+1] = sel(name);
        System.arraycopy(args,n,values,n+2,args.length-n);
        return call(code, values);
    }
    /// Pointer-only arguments and pointer result.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment... args) {
        return (MemorySegment) msg("p".repeat(args.length+1), receiver, name, (Object[])args);
    }
    /// Pointer-only arguments without result.
    public static void send(MemorySegment receiver, String name, MemorySegment... args) {
        msg("v"+"p".repeat(args.length), receiver, name, (Object[])args);
    }
    /// Temporary NSString.
    public static MemorySegment str(String text) {
        try (var a = Arena.ofConfined()) { return ptr(cls("NSString"),"stringWithUTF8String:",a.allocateFrom(text)); }
    }
    /// Copies a borrowed NSString.
    public static String text(MemorySegment value) {
        if (value.address() == 0) return "";
        long bytes = (long) msg("ll",value,"lengthOfBytesUsingEncoding:",4L);
        return ptr(value,"UTF8String").reinterpret(bytes+1).getString(0);
    }
    /// Opens a thread-local autorelease scope.
    public static Pool pool() { return new Pool((MemorySegment)call("objc_autoreleasePoolPush")); }
    /// Drains on the creating thread.
    @NotNullByDefault
    public record Pool(MemorySegment token) implements AutoCloseable {
        /// Ends this scope.
        @Override public void close() { call("objc_autoreleasePoolPop", token); }
    }
    /// Callback body with native carrier arguments.
    @FunctionalInterface @NotNullByDefault
    public interface Callback {
        /// Returns the expected carrier or NULL for void.
        Object run(Object[] args);
    }
    /// Allocates an ABI-exact process-lifetime stub with a catch barrier.
    public static MemorySegment stub(String signature, Callback callback) {
        if (!CALLBACKS.contains(signature)) throw new IllegalArgumentException(signature);
        var fd = descriptor(signature);
        try {
            var handle = MethodHandles.lookup().findVirtual(Callback.class,"run",
                    MethodType.methodType(Object.class,Object[].class)).bindTo(callback)
                    .asCollector(Object[].class, signature.length()-1).asType(fd.toMethodType());
            return Linker.nativeLinker().upcallStub(handle,fd,Arena.global());
        } catch (NoSuchMethodException | IllegalAccessException e) { throw new AssertionError(e); }
    }

    /// Reads the framework's exported NSString rather than assuming its value matches the symbol.
    public static MemorySegment notificationName(String name) {
        return Native.SYMBOLS.find(name).map(address -> address.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0))
                .orElseGet(() -> str(name));
    }

    /// Single-precision Objective-C property.
    public static float floatVal(MemorySegment receiver, String selector) {
        return (float) msg("f", receiver, selector);
    }

    /// Adapts heterogeneous ABI signatures once during symbol resolution.
    private static java.lang.invoke.MethodHandle adapt(java.lang.invoke.MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(java.lang.invoke.MethodType.methodType(Object.class, Object[].class));
    }

    /// Direct Objective-C message with ABI p.
    public static MemorySegment ptr(MemorySegment receiver, String name) {
        try {
            return (MemorySegment) Native.EXACT.get("p").invokeExact(receiver, sel(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pp.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0) {
        try {
            return (MemorySegment) Native.EXACT.get("pp").invokeExact(receiver, sel(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI ppp.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1) {
        try {
            return (MemorySegment) Native.EXACT.get("ppp").invokeExact(receiver, sel(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pppp.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            return (MemorySegment) Native.EXACT.get("pppp").invokeExact(receiver, sel(name), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI v.
    public static void send(MemorySegment receiver, String name) {
        try {
            Native.EXACT.get("v").invokeExact(receiver, sel(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vp.
    public static void send(MemorySegment receiver, String name, MemorySegment a0) {
        try {
            Native.EXACT.get("vp").invokeExact(receiver, sel(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vpp.
    public static void send(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1) {
        try {
            Native.EXACT.get("vpp").invokeExact(receiver, sel(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI l.
    public static long number(MemorySegment receiver, String name) {
        try {
            return (long) Native.EXACT.get("l").invokeExact(receiver, sel(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI b.
    public static boolean flag(MemorySegment receiver, String name) {
        try {
            return (byte) Native.EXACT.get("b").invokeExact(receiver, sel(name)) != 0;
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vb.
    public static void set(MemorySegment receiver, String name, boolean a0) {
        try {
            Native.EXACT.get("vb").invokeExact(receiver, sel(name), (byte) (a0 ? 1 : 0));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }
}
