package org.glavo.oruto.audio.system.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import org.glavo.oruto.win32.abi.Win32Downcalls;
import org.glavo.oruto.win32.abi.WindowsABI;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// Cached exact FFM downcall handles shared across OS-native audio output backends.
///
/// Overlapping Win32 signatures delegate to {@link Win32Downcalls} honoring {@link WindowsABI#options()}.
/// Every descriptor matches `META-INF/native-image/org.glavo.oruto/oruto-audio-system/reachability-metadata.json`.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class AudioCalls {
    /// Platform native linker.
    private static final Linker LINKER = Linker.nativeLinker();
    /// Platform calling-convention options (empty except 32-bit Windows stdcall).
    private static final Linker.Option[] OPTIONS = WindowsABI.options();
    /// Shared compact-signature cache from {@code oruto-win32-abi}.
    private static final Win32Downcalls DOWNCALLS = new Win32Downcalls(fd -> LINKER.downcallHandle(fd, OPTIONS));

    /// Utility class.
    private AudioCalls() {}

    /// Reads a function pointer from a COM interface vtable via {@link org.glavo.oruto.win32.abi.Win32COM#slot}.
    public static MemorySegment vtableSlot(MemorySegment comObject, int index) {
        return org.glavo.oruto.win32.abi.Win32COM.slot(comObject, index, MemorySegment::reinterpret);
    }

    /// Resolves a required exported symbol via {@link org.glavo.oruto.win32.abi.Win32Downcalls#symbol}.
    public static MemorySegment symbol(SymbolLookup library, String name) {
        return org.glavo.oruto.win32.abi.Win32Downcalls.symbol(library, name);
    }

    /// Attempts to load a system shared library without throwing on absence.
    public static SymbolLookup tryLoad(String libraryName, java.lang.foreign.Arena arena) {
        return SymbolLookup.libraryLookup(libraryName, arena);
    }

    /// Invokes `int(void*)`.
    public static int callIP(MemorySegment fn, MemorySegment a0) {
        return DOWNCALLS.callIP(fn, a0);
    }

    /// Invokes `int(void*, char)`.
    public static int callIPC(MemorySegment fn, MemorySegment a0, byte a1) {
        return DOWNCALLS.callIPC(fn, a0, a1);
    }

    /// Invokes `int(void*, int)`.
    public static int callIPI(MemorySegment fn, MemorySegment a0, int a1) {
        return DOWNCALLS.callIPI(fn, a0, a1);
    }

    /// Invokes `int(void*, int, int)`.
    public static int callIPII(MemorySegment fn, MemorySegment a0, int a1, int a2) {
        return DOWNCALLS.callIPII(fn, a0, a1, a2);
    }

    private static final MethodHandle IPIILLPP = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG, ADDRESS, ADDRESS), OPTIONS);

    /// Invokes `int(void*, int, int, long long, long long, void*, void*)`.
    public static int callIPIILLPP(
            MemorySegment fn, MemorySegment a0, int a1, int a2, long a3, long a4, MemorySegment a5, MemorySegment a6) {
        try {
            return (int) IPIILLPP.invokeExact(fn, a0, a1, a2, a3, a4, a5, a6);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPIILLPP failed", ex);
        }
    }

    private static final MethodHandle IPIIP = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS), OPTIONS);

    /// Invokes `int(void*, int, int, void*)`.
    public static int callIPIIP(MemorySegment fn, MemorySegment a0, int a1, int a2, MemorySegment a3) {
        try {
            return (int) IPIIP.invokeExact(fn, a0, a1, a2, a3);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPIIP failed", ex);
        }
    }

    private static final MethodHandle IPIIPP = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS), OPTIONS);

    /// Invokes `int(void*, int, int, void*, void*)`.
    public static int callIPIIPP(MemorySegment fn, MemorySegment a0, int a1, int a2, MemorySegment a3, MemorySegment a4) {
        try {
            return (int) IPIIPP.invokeExact(fn, a0, a1, a2, a3, a4);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPIIPP failed", ex);
        }
    }

    /// Invokes `int(void*, int, void*)`.
    public static int callIPIP(MemorySegment fn, MemorySegment a0, int a1, MemorySegment a2) {
        return DOWNCALLS.callIPIP(fn, a0, a1, a2);
    }

    /// Invokes `int(void*, void*)`.
    public static int callIPP(MemorySegment fn, MemorySegment a0, MemorySegment a1) {
        return DOWNCALLS.callIPP(fn, a0, a1);
    }

    /// Invokes `int(void*, void*, int)`.
    public static int callIPPI(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2) {
        return DOWNCALLS.callIPPI(fn, a0, a1, a2);
    }

    private static final MethodHandle IPPII = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT), OPTIONS);

    /// Invokes `int(void*, void*, int, int)`.
    public static int callIPPII(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2, int a3) {
        try {
            return (int) IPPII.invokeExact(fn, a0, a1, a2, a3);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPII failed", ex);
        }
    }

    private static final MethodHandle IPPIL = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_LONG), OPTIONS);

    /// Invokes `int(void*, void*, int, long long)`.
    public static int callIPPIL(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2, long a3) {
        try {
            return (int) IPPIL.invokeExact(fn, a0, a1, a2, a3);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPIL failed", ex);
        }
    }

    private static final MethodHandle IPPIP = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS), OPTIONS);

    /// Invokes `int(void*, void*, int, void*)`.
    public static int callIPPIP(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3) {
        try {
            return (int) IPPIP.invokeExact(fn, a0, a1, a2, a3);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPIP failed", ex);
        }
    }

    /// Invokes `int(void*, void*, int, void*, void*)`.
    public static int callIPPIPP(MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, MemorySegment a4) {
        return DOWNCALLS.callIPPIPP(fn, a0, a1, a2, a3, a4);
    }

    private static final MethodHandle IPPLP = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS), OPTIONS);

    /// Invokes `int(void*, void*, long long, void*)`.
    public static int callIPPLP(MemorySegment fn, MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3) {
        try {
            return (int) IPPLP.invokeExact(fn, a0, a1, a2, a3);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPLP failed", ex);
        }
    }

    /// Invokes `int(void*, void*, void*)`.
    public static int callIPPP(MemorySegment fn, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        return DOWNCALLS.callIPPP(fn, a0, a1, a2);
    }

    /// Invokes `int(void*, void*, void*, void*)`.
    public static int callIPPPP(MemorySegment fn, MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3) {
        return DOWNCALLS.callIPPPP(fn, a0, a1, a2, a3);
    }

    private static final MethodHandle IPPPPPIP = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS), OPTIONS);

    /// Invokes `int(void*, void*, void*, void*, void*, int, void*)`.
    public static int callIPPPPPIP(
            MemorySegment fn, MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3,
            MemorySegment a4, int a5, MemorySegment a6) {
        try {
            return (int) IPPPPPIP.invokeExact(fn, a0, a1, a2, a3, a4, a5, a6);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPPPPIP failed", ex);
        }
    }

    private static final MethodHandle IPPPPPP = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS), OPTIONS);

    /// Invokes `int(void*, void*, void*, void*, void*, void*)`.
    public static int callIPPPPPP(
            MemorySegment fn, MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3, MemorySegment a4, MemorySegment a5) {
        try {
            return (int) IPPPPPP.invokeExact(fn, a0, a1, a2, a3, a4, a5);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call IPPPPPP failed", ex);
        }
    }

    private static final MethodHandle LPP = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS), OPTIONS);

    /// Invokes `long long(void*, void*)`.
    public static long callLPP(MemorySegment fn, MemorySegment a0, MemorySegment a1) {
        try {
            return (long) LPP.invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call LPP failed", ex);
        }
    }

    private static final MethodHandle LPPL = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS, JAVA_LONG), OPTIONS);

    /// Invokes `long long(void*, void*, long long)`.
    public static long callLPPL(MemorySegment fn, MemorySegment a0, MemorySegment a1, long a2) {
        try {
            return (long) LPPL.invokeExact(fn, a0, a1, a2);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call LPPL failed", ex);
        }
    }

    private static final MethodHandle PPIIP = LINKER.downcallHandle(
            FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS), OPTIONS);

    /// Invokes `void*(void*, int, int, void*)`.
    public static MemorySegment callPPIIP(MemorySegment fn, MemorySegment a0, int a1, int a2, MemorySegment a3) {
        try {
            return (MemorySegment) PPIIP.invokeExact(fn, a0, a1, a2, a3);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call PPIIP failed", ex);
        }
    }

    private static final MethodHandle PPP = LINKER.downcallHandle(
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS), OPTIONS);

    /// Invokes `void*(void*, void*)`.
    public static MemorySegment callPPP(MemorySegment fn, MemorySegment a0, MemorySegment a1) {
        try {
            return (MemorySegment) PPP.invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call PPP failed", ex);
        }
    }

    private static final MethodHandle PPPIPPPPP = LINKER.downcallHandle(
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS), OPTIONS);

    /// Invokes `void*(void*, void*, int, void*, void*, void*, void*, void*, void*)`.
    public static MemorySegment callPPPIPPPPP(
            MemorySegment fn, MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3,
            MemorySegment a4, MemorySegment a5, MemorySegment a6, MemorySegment a7, MemorySegment a8) {
        try {
            return (MemorySegment) PPPIPPPPP.invokeExact(fn, a0, a1, a2, a3, a4, a5, a6, a7, a8);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call PPPIPPPPP failed", ex);
        }
    }

    /// Invokes `void()`.
    public static void callV(MemorySegment fn) {
        DOWNCALLS.callV(fn);
    }

    /// Invokes `void(void*)`.
    public static void callVP(MemorySegment fn, MemorySegment a0) {
        DOWNCALLS.callVP(fn, a0);
    }

    private static final MethodHandle VPI = LINKER.downcallHandle(FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT), OPTIONS);

    /// Invokes `void(void*, int)`.
    public static void callVPI(MemorySegment fn, MemorySegment a0, int a1) {
        try {
            VPI.invokeExact(fn, a0, a1);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native call VPI failed", ex);
        }
    }
}
