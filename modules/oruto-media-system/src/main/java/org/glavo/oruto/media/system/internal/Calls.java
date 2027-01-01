package org.glavo.oruto.media.system.internal;

import org.glavo.oruto.win32.abi.Win32Downcalls;
import org.glavo.oruto.win32.abi.WindowsABI;
import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import static java.lang.foreign.ValueLayout.*;

/// Exact, cached native calls. Signature letters denote pointer, int, long, float, double, char, CMTime or void.
///
/// Overlapping Win32 signatures delegate to {@link Win32Downcalls} honoring {@link WindowsABI#options()}.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class Calls {
    /// CoreMedia rational time, including flags and epoch.
    public static final StructLayout TIME = MemoryLayout.structLayout(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG);
    /// Platform ABI.
    private static final Linker LINKER = Linker.nativeLinker();
    /// Platform calling-convention options (empty except 32-bit Windows stdcall).
    private static final Linker.Option[] OPTIONS = WindowsABI.options();
    /// Shared compact-signature cache from {@code oruto-win32-abi}.
    private static final Win32Downcalls DOWNCALLS = new Win32Downcalls(Calls::bind);

    /// Binds one descriptor with active {@link WindowsABI#options()}.
    private static MethodHandle bind(FunctionDescriptor descriptor) {
        return LINKER.downcallHandle(descriptor, OPTIONS);
    }

    /// Static dispatch.
    private Calls() {}

    /// Reads a function pointer from a COM interface via {@link org.glavo.oruto.win32.abi.Win32COM#slot}.
    public static MemorySegment slot(MemorySegment object, int index) {
        return org.glavo.oruto.win32.abi.Win32COM.slot(object, index, MemorySegment::reinterpret);
    }

    /// Resolves a required native function via {@link org.glavo.oruto.win32.abi.Win32Downcalls#symbol}.
    public static MemorySegment symbol(SymbolLookup library, String name) {
        return org.glavo.oruto.win32.abi.Win32Downcalls.symbol(library, name);
    }

    /// Cached CPPT downcall.
    private static final MethodHandle CPPT = bind(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, TIME));

    /// Invokes a function with signature CPPT.
    public static byte callCPPT(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            return (byte) CPPT.invokeExact(function, a0, a1, a2);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call CPPT failed", error);
        }
    }

    /// Invokes a function with signature DP.
    public static double callDP(MemorySegment function, MemorySegment a0) {
        return DOWNCALLS.callDP(function, a0);
    }

    /// Invokes a function with signature I.
    public static int callI(MemorySegment function) {
        return DOWNCALLS.callI(function);
    }

    /// Invokes a function with signature III.
    public static int callIII(MemorySegment function, int a0, int a1) {
        return DOWNCALLS.callIII(function, a0, a1);
    }

    /// Invokes a function with signature IP.
    public static int callIP(MemorySegment function, MemorySegment a0) {
        return DOWNCALLS.callIP(function, a0);
    }

    /// Cached IPD downcall.
    private static final MethodHandle IPD = bind(FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_DOUBLE));

    /// Invokes a function with signature IPD.
    public static int callIPD(MemorySegment function, MemorySegment a0, double a1) {
        try {
            return (int) IPD.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call IPD failed", error);
        }
    }

    /// Cached IPDIIILIL downcall.
    private static final MethodHandle IPDIIILIL = bind(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_DOUBLE, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_INT,
                JAVA_LONG));

    /// Invokes a function with signature IPDIIILIL.
    public static int callIPDIIILIL(MemorySegment function, MemorySegment a0, double a1, int a2, int a3, int a4, long a5,
                int a6, long a7) {
        try {
            return (int) IPDIIILIL.invokeExact(function, a0, a1, a2, a3, a4, a5, a6, a7);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call IPDIIILIL failed", error);
        }
    }

    /// Invokes a function with signature IPI.
    public static int callIPI(MemorySegment function, MemorySegment a0, int a1) {
        return DOWNCALLS.callIPI(function, a0, a1);
    }

    /// Invokes a function with signature IPIP.
    public static int callIPIP(MemorySegment function, MemorySegment a0, int a1, MemorySegment a2) {
        return DOWNCALLS.callIPIP(function, a0, a1, a2);
    }

    /// Cached IPIPIPIIPPP downcall.
    private static final MethodHandle IPIPIPIIPPP = bind(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS,
                ADDRESS, ADDRESS));

    /// Invokes a function with signature IPIPIPIIPPP.
    public static int callIPIPIPIIPPP(MemorySegment function, MemorySegment a0, int a1, MemorySegment a2, int a3,
                MemorySegment a4, int a5, int a6, MemorySegment a7, MemorySegment a8, MemorySegment a9) {
        try {
            return (int) IPIPIPIIPPP.invokeExact(function, a0, a1, a2, a3, a4, a5, a6, a7, a8, a9);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call IPIPIPIIPPP failed", error);
        }
    }

    /// Cached IPIPP downcall.
    private static final MethodHandle IPIPP = bind(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));

    /// Invokes a function with signature IPIPP.
    public static int callIPIPP(MemorySegment function, MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) {
        try {
            return (int) IPIPP.invokeExact(function, a0, a1, a2, a3);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call IPIPP failed", error);
        }
    }

    /// Invokes a function with signature IPL.
    public static int callIPL(MemorySegment function, MemorySegment a0, long a1) {
        return DOWNCALLS.callIPL(function, a0, a1);
    }

    /// Invokes a function with signature IPP.
    public static int callIPP(MemorySegment function, MemorySegment a0, MemorySegment a1) {
        return DOWNCALLS.callIPP(function, a0, a1);
    }

    /// Invokes a function with signature IPPI.
    public static int callIPPI(MemorySegment function, MemorySegment a0, MemorySegment a1, int a2) {
        return DOWNCALLS.callIPPI(function, a0, a1, a2);
    }

    /// Invokes a function with signature IPPIIIP.
    public static int callIPPIIIP(MemorySegment function, MemorySegment a0, MemorySegment a1, int a2, int a3, int a4,
                MemorySegment a5) {
        return DOWNCALLS.callIPPIIIP(function, a0, a1, a2, a3, a4, a5);
    }

    /// Invokes a function with signature IPPIPP.
    public static int callIPPIPP(MemorySegment function, MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3,
                MemorySegment a4) {
        return DOWNCALLS.callIPPIPP(function, a0, a1, a2, a3, a4);
    }

    /// Invokes a function with signature IPPP.
    public static int callIPPP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        return DOWNCALLS.callIPPP(function, a0, a1, a2);
    }

    /// Invokes a function with signature IPPPP.
    public static int callIPPPP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2,
                MemorySegment a3) {
        return DOWNCALLS.callIPPPP(function, a0, a1, a2, a3);
    }

    /// Cached IPPPPP downcall.
    private static final MethodHandle IPPPPP = bind(
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));

    /// Invokes a function with signature IPPPPP.
    public static int callIPPPPP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2,
                MemorySegment a3, MemorySegment a4) {
        try {
            return (int) IPPPPP.invokeExact(function, a0, a1, a2, a3, a4);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call IPPPPP failed", error);
        }
    }

    /// Cached L downcall.
    private static final MethodHandle L = bind(FunctionDescriptor.of(JAVA_LONG));

    /// Invokes a function with signature L.
    public static long callL(MemorySegment function) {
        try {
            return (long) L.invokeExact(function);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call L failed", error);
        }
    }

    /// Cached LP downcall.
    private static final MethodHandle LP = bind(FunctionDescriptor.of(JAVA_LONG, ADDRESS));

    /// Invokes a function with signature LP.
    public static long callLP(MemorySegment function, MemorySegment a0) {
        try {
            return (long) LP.invokeExact(function, a0);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call LP failed", error);
        }
    }

    /// Cached LPP downcall.
    private static final MethodHandle LPP = bind(FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS));

    /// Invokes a function with signature LPP.
    public static long callLPP(MemorySegment function, MemorySegment a0, MemorySegment a1) {
        try {
            return (long) LPP.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call LPP failed", error);
        }
    }

    /// Cached LPPPPPI downcall.
    private static final MethodHandle LPPPPPI = bind(
            FunctionDescriptor.of(JAVA_LONG, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT));

    /// Invokes a function with signature LPPPPPI.
    public static long callLPPPPPI(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2,
                MemorySegment a3, MemorySegment a4, int a5) {
        try {
            return (long) LPPPPPI.invokeExact(function, a0, a1, a2, a3, a4, a5);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call LPPPPPI failed", error);
        }
    }

    /// Cached PP downcall.
    private static final MethodHandle PP = bind(FunctionDescriptor.of(ADDRESS, ADDRESS));

    /// Invokes a function with signature PP.
    public static MemorySegment callPP(MemorySegment function, MemorySegment a0) {
        try {
            return (MemorySegment) PP.invokeExact(function, a0);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PP failed", error);
        }
    }

    /// Cached PPI downcall.
    private static final MethodHandle PPI = bind(FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT));

    /// Invokes a function with signature PPI.
    public static MemorySegment callPPI(MemorySegment function, MemorySegment a0, int a1) {
        try {
            return (MemorySegment) PPI.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPI failed", error);
        }
    }

    /// Cached PPL downcall.
    private static final MethodHandle PPL = bind(FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG));

    /// Invokes a function with signature PPL.
    public static MemorySegment callPPL(MemorySegment function, MemorySegment a0, long a1) {
        try {
            return (MemorySegment) PPL.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPL failed", error);
        }
    }

    /// Cached PPP downcall.
    private static final MethodHandle PPP = bind(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));

    /// Invokes a function with signature PPP.
    public static MemorySegment callPPP(MemorySegment function, MemorySegment a0, MemorySegment a1) {
        try {
            return (MemorySegment) PPP.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPP failed", error);
        }
    }

    /// Cached PPPI downcall.
    private static final MethodHandle PPPI = bind(
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT));

    /// Invokes a function with signature PPPI.
    public static MemorySegment callPPPI(MemorySegment function, MemorySegment a0, MemorySegment a1, int a2) {
        try {
            return (MemorySegment) PPPI.invokeExact(function, a0, a1, a2);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPPI failed", error);
        }
    }

    /// Cached PPPL downcall.
    private static final MethodHandle PPPL = bind(
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG));

    /// Invokes a function with signature PPPL.
    public static MemorySegment callPPPL(MemorySegment function, MemorySegment a0, MemorySegment a1, long a2) {
        try {
            return (MemorySegment) PPPL.invokeExact(function, a0, a1, a2);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPPL failed", error);
        }
    }

    /// Cached PPPP downcall.
    private static final MethodHandle PPPP = bind(
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));

    /// Invokes a function with signature PPPP.
    public static MemorySegment callPPPP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            return (MemorySegment) PPPP.invokeExact(function, a0, a1, a2);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPPP failed", error);
        }
    }

    /// Cached PPPPP downcall.
    private static final MethodHandle PPPPP = bind(
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));

    /// Invokes a function with signature PPPPP.
    public static MemorySegment callPPPPP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2,
                MemorySegment a3) {
        try {
            return (MemorySegment) PPPPP.invokeExact(function, a0, a1, a2, a3);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPPPP failed", error);
        }
    }

    /// Cached PPPTP downcall.
    private static final MethodHandle PPPTP = bind(
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, TIME, ADDRESS));

    /// Invokes a function with signature PPPTP.
    public static MemorySegment callPPPTP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2,
                MemorySegment a3) {
        try {
            return (MemorySegment) PPPTP.invokeExact(function, a0, a1, a2, a3);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call PPPTP failed", error);
        }
    }

    /// Cached TDI downcall.
    private static final MethodHandle TDI = bind(FunctionDescriptor.of(TIME, JAVA_DOUBLE, JAVA_INT));

    /// Invokes a function with signature TDI.
    public static MemorySegment callTDI(MemorySegment function, SegmentAllocator allocator, double a0, int a1) {
        try {
            return (MemorySegment) TDI.invokeExact(function, allocator, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call TDI failed", error);
        }
    }

    /// Cached TPP downcall.
    private static final MethodHandle TPP = bind(FunctionDescriptor.of(TIME, ADDRESS, ADDRESS));

    /// Invokes a function with signature TPP.
    public static MemorySegment callTPP(MemorySegment function, SegmentAllocator allocator, MemorySegment a0,
                MemorySegment a1) {
        try {
            return (MemorySegment) TPP.invokeExact(function, allocator, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call TPP failed", error);
        }
    }

    /// Invokes a function with signature V.
    public static void callV(MemorySegment function) {
        DOWNCALLS.callV(function);
    }

    /// Invokes a function with signature VP.
    public static void callVP(MemorySegment function, MemorySegment a0) {
        DOWNCALLS.callVP(function, a0);
    }

    /// Cached VPD downcall.
    private static final MethodHandle VPD = bind(FunctionDescriptor.ofVoid(ADDRESS, JAVA_DOUBLE));

    /// Invokes a function with signature VPD.
    public static void callVPD(MemorySegment function, MemorySegment a0, double a1) {
        try {
            VPD.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPD failed", error);
        }
    }

    /// Cached VPI downcall.
    private static final MethodHandle VPI = bind(FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));

    /// Invokes a function with signature VPI.
    public static void callVPI(MemorySegment function, MemorySegment a0, int a1) {
        try {
            VPI.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPI failed", error);
        }
    }

    /// Cached VPL downcall.
    private static final MethodHandle VPL = bind(FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG));

    /// Invokes a function with signature VPL.
    public static void callVPL(MemorySegment function, MemorySegment a0, long a1) {
        try {
            VPL.invokeExact(function, a0, a1);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPL failed", error);
        }
    }

    /// Invokes a function with signature VPP.
    public static void callVPP(MemorySegment function, MemorySegment a0, MemorySegment a1) {
        DOWNCALLS.callVPP(function, a0, a1);
    }

    /// Cached VPPC downcall.
    private static final MethodHandle VPPC = bind(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_BYTE));

    /// Invokes a function with signature VPPC.
    public static void callVPPC(MemorySegment function, MemorySegment a0, MemorySegment a1, byte a2) {
        try {
            VPPC.invokeExact(function, a0, a1, a2);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPPC failed", error);
        }
    }

    /// Cached VPPF downcall.
    private static final MethodHandle VPPF = bind(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_FLOAT));

    /// Invokes a function with signature VPPF.
    public static void callVPPF(MemorySegment function, MemorySegment a0, MemorySegment a1, float a2) {
        try {
            VPPF.invokeExact(function, a0, a1, a2);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPPF failed", error);
        }
    }

    /// Invokes a function with signature VPPI.
    public static void callVPPI(MemorySegment function, MemorySegment a0, MemorySegment a1, int a2) {
        DOWNCALLS.callVPPI(function, a0, a1, a2);
    }

    /// Cached VPPL downcall.
    private static final MethodHandle VPPL = bind(FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_LONG));

    /// Invokes a function with signature VPPL.
    public static void callVPPL(MemorySegment function, MemorySegment a0, MemorySegment a1, long a2) {
        try {
            VPPL.invokeExact(function, a0, a1, a2);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPPL failed", error);
        }
    }

    /// Invokes a function with signature VPPP.
    public static void callVPPP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        DOWNCALLS.callVPPP(function, a0, a1, a2);
    }

    /// Cached VPPPP downcall.
    private static final MethodHandle VPPPP = bind(
            FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS));

    /// Invokes a function with signature VPPPP.
    public static void callVPPPP(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2,
                MemorySegment a3) {
        try {
            VPPPP.invokeExact(function, a0, a1, a2, a3);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPPPP failed", error);
        }
    }

    /// Cached VPPTTT downcall.
    private static final MethodHandle VPPTTT = bind(
            FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, TIME, TIME, TIME));

    /// Invokes a function with signature VPPTTT.
    public static void callVPPTTT(MemorySegment function, MemorySegment a0, MemorySegment a1, MemorySegment a2,
                MemorySegment a3, MemorySegment a4) {
        try {
            VPPTTT.invokeExact(function, a0, a1, a2, a3, a4);
        } catch (Throwable error) {
            throw new IllegalStateException("Native call VPPTTT failed", error);
        }
    }
}
