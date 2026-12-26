package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.win32.abi.WindowsAbi;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// Native Win32 COM slot signatures, shared by providers and local callers.
@NotNullByDefault
@SuppressWarnings("restricted")
public enum UiaMethod {
    /// query.
    QUERY(ADDRESS, ADDRESS, ADDRESS),
    /// add.
    ADD(ADDRESS),
    /// release.
    RELEASE(ADDRESS),
    /// options.
    OPTIONS(ADDRESS, ADDRESS),
    /// pattern.
    PATTERN(ADDRESS, JAVA_INT, ADDRESS),
    /// property.
    PROPERTY(ADDRESS, JAVA_INT, ADDRESS),
    /// host.
    HOST(ADDRESS, ADDRESS),
    /// navigate.
    NAVIGATE(ADDRESS, JAVA_INT, ADDRESS),
    /// runtime id.
    RUNTIME_ID(ADDRESS, ADDRESS),
    /// bounds.
    BOUNDS(ADDRESS, ADDRESS),
    /// embedded.
    EMBEDDED(ADDRESS, ADDRESS),
    /// focus.
    FOCUS(ADDRESS),
    /// root.
    ROOT(ADDRESS, ADDRESS),
    /// from point.
    FROM_POINT(ADDRESS, JAVA_DOUBLE, JAVA_DOUBLE, ADDRESS),
    /// get focus.
    GET_FOCUS(ADDRESS, ADDRESS),
    /// invoke.
    INVOKE(ADDRESS),
    /// set text.
    SET_TEXT(ADDRESS, ADDRESS),
    /// text.
    TEXT(ADDRESS, ADDRESS),
    /// read only.
    READ_ONLY(ADDRESS, ADDRESS),
    /// set number.
    SET_NUMBER(ADDRESS, JAVA_DOUBLE),
    /// number.
    NUMBER(ADDRESS, ADDRESS),
    /// maximum.
    MAXIMUM(ADDRESS, ADDRESS),
    /// minimum.
    MINIMUM(ADDRESS, ADDRESS),
    /// large change.
    LARGE_CHANGE(ADDRESS, ADDRESS),
    /// small change.
    SMALL_CHANGE(ADDRESS, ADDRESS),
    /// find.
    FIND(ADDRESS, ADDRESS, JAVA_INT, variant(ADDRESS.byteSize()), ADDRESS),
    /// realize.
    REALIZE(ADDRESS);

    /// Win64 passes a 24-byte VARIANT indirectly, x86 passes 16 bytes on the stack.
    private static MemoryLayout variant(long width) {
        return width == 8 ? ADDRESS : MemoryLayout.structLayout(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT);
    }

    /// Describes FindItemByProperty for either Native Image target.
    static FunctionDescriptor findSignature(int width) {
        return FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, variant(width), ADDRESS);
    }

    /// The slot's native calling convention.
    final FunctionDescriptor signature;

    /// All provider slots return HRESULT or ULONG.
    UiaMethod(MemoryLayout... args) {
        signature = FunctionDescriptor.of(JAVA_INT, args);
    }

    /// Creates a stateless trampoline shared by every provider of this interface.
    MemorySegment stub() {
        try {
            var target = MethodHandles.lookup().findVirtual(UiaMethod.class, "dispatch",
                    MethodType.methodType(int.class, Object[].class)).bindTo(this);
            return Linker.nativeLinker().upcallStub(target.asCollector(Object[].class, signature.argumentLayouts().size())
                    .asType(signature.toMethodType()), signature, Arena.global(), WindowsAbi.options());
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /// No Java failure may cross the COM ABI.
    private int dispatch(Object[] args) {
        try {
            return Win32Uia.dispatch(this, args);
        } catch (Throwable failure) {
            return this == ADD || this == RELEASE ? 0 : 0x80004005;
        }
    }

    /// Reads one method pointer from the provider vtable.
    private static MemorySegment entry(MemorySegment self, int slot) {
        var table = self.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
        return table.reinterpret(ADDRESS.byteSize() * (slot + 1)).getAtIndex(ADDRESS, slot);
    }

    /// Invokes a prelinked automation method.
    public int call(MemorySegment self, int slot) throws Throwable {
        return (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self);
    }

    /// Invokes a prelinked automation method.
    public int call(MemorySegment self, int slot, MemorySegment a0) throws Throwable {
        return (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0);
    }

    /// Invokes a prelinked automation method.
    public int call(MemorySegment self, int slot, MemorySegment a0, MemorySegment a1) throws Throwable {
        return (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0, a1);
    }

    /// Invokes a prelinked automation method.
    public int call(MemorySegment self, int slot, int a0, MemorySegment a1) throws Throwable {
        return (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0, a1);
    }

    /// Invokes a prelinked automation method.
    public int call(MemorySegment self, int slot, double a0, double a1, MemorySegment a2) throws Throwable {
        return (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0, a1, a2);
    }

    /// Invokes a prelinked automation method.
    public int call(MemorySegment self, int slot, double a0) throws Throwable {
        return (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0);
    }

    /// Invokes a prelinked automation method.
    public int call(MemorySegment self, int slot, MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) throws Throwable {
        return (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0, a1, a2, a3);
    }

    /// Consumes a BSTR returned by an automation property.
    public static String consumeString(MemorySegment value) {
        if (value.address() == 0) return "";
        try {
            return value.reinterpret(Integer.MAX_VALUE).getString(0, StandardCharsets.UTF_16LE);
        } finally {
            Call.SysFreeString.invoke(value);
        }
    }

    /// Delays linkage until the first COM call.
    @org.jetbrains.annotations.NotNullByDefault
    private static final class Native {
        /// Unbound vtable methods with explicit receiver.
        static final java.lang.invoke.MethodHandle[] METHODS = java.util.Arrays.stream(values())
                .map(method -> Linker.nativeLinker().downcallHandle(method.signature, WindowsAbi.options()))
                .toArray(java.lang.invoke.MethodHandle[]::new);
    }
}
