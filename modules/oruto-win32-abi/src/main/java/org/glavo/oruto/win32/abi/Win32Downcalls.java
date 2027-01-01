package org.glavo.oruto.win32.abi;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_CHAR;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Shared compact-signature cache of FFM downcall handles honoring {@link WindowsABI#options()}.
///
/// Signature letters: {@code v} (void), {@code c} (byte), {@code h} (char/UTF-16),
/// {@code i} (int), {@code l} (long), {@code f} (float), {@code d} (double), {@code p} (pointer).
/// The first letter specifies the return type and remaining letters specify parameter types.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class Win32Downcalls {
    /// Platform native linker.
    private static final Linker LINKER = Linker.nativeLinker();
    /// Cached exact downcall handles keyed by normalized lowercase signature.
    private static final ConcurrentHashMap<String, MethodHandle> CACHE = new ConcurrentHashMap<>();

    /// Static cache only.
    private Win32Downcalls() {}

    /// Resolves a required exported native symbol or throws {@link UnsatisfiedLinkError}.
    public static MemorySegment symbol(SymbolLookup library, String name) {
        Objects.requireNonNull(library, "library");
        Objects.requireNonNull(name, "name");
        return library.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name));
    }

    /// Reads a function pointer from a COM object's vtable.
    public static MemorySegment slot(MemorySegment comObject, int index) {
        return Win32COM.slot(comObject, index);
    }

    /// Builds the {@link FunctionDescriptor} corresponding to compact {@code signature}.
    public static FunctionDescriptor descriptor(String signature) {
        Objects.requireNonNull(signature, "signature");
        if (signature.isEmpty()) {
            throw new IllegalArgumentException("Empty downcall signature");
        }
        String sig = signature;
        MemoryLayout[] params = new MemoryLayout[sig.length() - 1];
        for (int i = 1; i < sig.length(); i++) {
            params[i - 1] = layout(sig.charAt(i));
        }
        char ret = sig.charAt(0);
        return (ret == 'v' || ret == 'V')
                ? FunctionDescriptor.ofVoid(params)
                : FunctionDescriptor.of(layout(ret), params);
    }

    /// Returns a cached exact downcall handle for {@code signature}.
    public static MethodHandle handle(String signature) {
        String key = Objects.requireNonNull(signature, "signature").toLowerCase(java.util.Locale.ROOT);
        return CACHE.computeIfAbsent(key, s -> LINKER.downcallHandle(descriptor(s), WindowsABI.options()));
    }

    /// Maps one compact signature character to its {@link MemoryLayout}.
    private static MemoryLayout layout(char code) {
        return switch (Character.toLowerCase(code)) {
            case 'c' -> JAVA_BYTE;
            case 'h' -> JAVA_CHAR;
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            case 'f' -> JAVA_FLOAT;
            case 'd' -> JAVA_DOUBLE;
            case 'p' -> ADDRESS;
            default -> throw new IllegalArgumentException("Unsupported signature character: " + code);
        };
    }

    /// Invokes a cached downcall handle returning an {@code int} for {@code int()}.
    public static int callI(MemorySegment fn) {
        try {
            return (int) handle("i").invokeExact(fn);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call I failed", ex);
        }
    }

    /// Invokes {@code int(int)}.
    public static int callII(MemorySegment fn, int a0) {
        try {
            return (int) handle("ii").invokeExact(fn, a0);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call II failed", ex);
        }
    }

    /// Invokes {@code int(int, int)}.
    public static int callIII(MemorySegment fn, int a0, int a1) {
        try {
            return (int) handle("iii").invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call III failed", ex);
        }
    }

    /// Invokes {@code int(void*)}.
    public static int callIP(MemorySegment fn, MemorySegment a0) {
        try {
            return (int) handle("ip").invokeExact(fn, a0);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IP failed", ex);
        }
    }

    /// Invokes {@code int(void*, byte)}.
    public static int callIPC(MemorySegment fn, MemorySegment a0, byte a1) {
        try {
            return (int) handle("ipc").invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPC failed", ex);
        }
    }

    /// Invokes {@code int(void*, int)}.
    public static int callIPI(MemorySegment fn, MemorySegment a0, int a1) {
        try {
            return (int) handle("ipi").invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPI failed", ex);
        }
    }

    /// Invokes {@code int(void*, int, int)}.
    public static int callIPII(MemorySegment fn, MemorySegment a0, int a1, int a2) {
        try {
            return (int) handle("ipii").invokeExact(fn, a0, a1, a2);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPII failed", ex);
        }
    }

    /// Invokes {@code int(void*, int, long, int, void*)}.
    public static int callIPILIP(MemorySegment fn, MemorySegment a0, int a1, long a2, int a3, MemorySegment a4) {
        try {
            return (int) handle("ipilip").invokeExact(fn, a0, a1, a2, a3, a4);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPILIP failed", ex);
        }
    }

    /// Invokes {@code int(void*, int, void*)}.
    public static int callIPIP(MemorySegment fn, MemorySegment a0, int a1, MemorySegment a2) {
        try {
            return (int) handle("ipip").invokeExact(fn, a0, a1, a2);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPIP failed", ex);
        }
    }

    /// Invokes {@code int(void*, long)}.
    public static int callIPL(MemorySegment fn, MemorySegment a0, long a1) {
        try {
            return (int) handle("ipl").invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPL failed", ex);
        }
    }

    /// Invokes {@code int(void*, void*)}.
    public static int callIPP(MemorySegment fn, MemorySegment a0, MemorySegment a1) {
        try {
            return (int) handle("ipp").invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPP failed", ex);
        }
    }

    /// Invokes {@code int(void*, void*, int)}.
    public static int callIPPI(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2) {
        try {
            return (int) handle("ippi").invokeExact(fn, a0, a1, a2);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPI failed", ex);
        }
    }

    /// Invokes {@code int(void*, void*, void*)}.
    public static int callIPPP(MemorySegment fn, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            return (int) handle("ippp").invokeExact(fn, a0, a1, a2);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPP failed", ex);
        }
    }

    /// Invokes {@code int(void*, void*, int, void*, void*)}.
    public static int callIPPIPP(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2,
                                 MemorySegment a3, MemorySegment a4) {
        try {
            return (int) handle("ippipp").invokeExact(fn, a0, a1, a2, a3, a4);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPIPP failed", ex);
        }
    }

    /// Invokes {@code int(void*, void*, void*, void*)}.
    public static int callIPPPP(MemorySegment fn, MemorySegment a0, MemorySegment a1,
                                MemorySegment a2, MemorySegment a3) {
        try {
            return (int) handle("ipppp").invokeExact(fn, a0, a1, a2, a3);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPPP failed", ex);
        }
    }

    /// Invokes {@code int(void*, void*, void*, int, int)}.
    public static int callIPPPII(MemorySegment fn, MemorySegment a0, MemorySegment a1,
                                 MemorySegment a2, int a3, int a4) {
        try {
            return (int) handle("ipppii").invokeExact(fn, a0, a1, a2, a3, a4);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPPII failed", ex);
        }
    }

    /// Invokes {@code int(void*, void*, int, int, int, void*)}.
    public static int callIPPIIIP(MemorySegment fn, MemorySegment a0, MemorySegment a1,
                                  int a2, int a3, int a4, MemorySegment a5) {
        try {
            return (int) handle("ippiiip").invokeExact(fn, a0, a1, a2, a3, a4, a5);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPIIIP failed", ex);
        }
    }

    /// Invokes {@code void()}.
    public static void callV(MemorySegment fn) {
        try {
            handle("v").invokeExact(fn);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call V failed", ex);
        }
    }

    /// Invokes {@code void(void*)}.
    public static void callVP(MemorySegment fn, MemorySegment a0) {
        try {
            handle("vp").invokeExact(fn, a0);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call VP failed", ex);
        }
    }

    /// Invokes {@code void(void*, void*)}.
    public static void callVPP(MemorySegment fn, MemorySegment a0, MemorySegment a1) {
        try {
            handle("vpp").invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call VPP failed", ex);
        }
    }

    /// Invokes {@code void(void*, void*, int)}.
    public static void callVPPI(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2) {
        try {
            handle("vppi").invokeExact(fn, a0, a1, a2);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call VPPI failed", ex);
        }
    }

    /// Invokes {@code void(void*, void*, void*)}.
    public static void callVPPP(MemorySegment fn, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            handle("vppp").invokeExact(fn, a0, a1, a2);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call VPPP failed", ex);
        }
    }

    /// Invokes {@code double(void*)}.
    public static double callDP(MemorySegment fn, MemorySegment a0) {
        try {
            return (double) handle("dp").invokeExact(fn, a0);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call DP failed", ex);
        }
    }
}
