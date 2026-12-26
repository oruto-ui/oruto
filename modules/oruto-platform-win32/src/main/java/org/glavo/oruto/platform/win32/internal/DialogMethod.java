package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.win32.abi.WindowsAbi;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// COM slots for IFileDialog, IFileOpenDialog, IShellItem and IShellItemArray.
@NotNullByDefault
enum DialogMethod {
    RELEASE(2),
    SHOW(3, ADDRESS),
    SET_TYPES(4, JAVA_INT, ADDRESS),
    SET_OPTIONS(9, JAVA_INT),
    GET_OPTIONS(10, ADDRESS),
    SET_FOLDER(12, ADDRESS),
    SET_NAME(15, ADDRESS),
    SET_TITLE(17, ADDRESS),
    GET_RESULT(20, ADDRESS),
    SET_EXTENSION(22, ADDRESS),
    GET_RESULTS(27, ADDRESS),
    GET_COUNT(7, ADDRESS),
    GET_ITEM(8, JAVA_INT, ADDRESS),
    DISPLAY_NAME(5, JAVA_INT, ADDRESS);

    /// Vtable index including IUnknown.
    private final int slot;
    /// Foreign signature used by native-image and the linker.
    final FunctionDescriptor signature;

    /// Prepends the interface pointer to the method parameters.
    DialogMethod(int slot, MemoryLayout... parameters) {
        this.slot = slot;
        var args = new MemoryLayout[parameters.length + 1];
        args[0] = ADDRESS;
        System.arraycopy(parameters, 0, args, 1, parameters.length);
        signature = FunctionDescriptor.of(JAVA_INT, args);
    }

    /// Resolves the requested dialog slot.
    @SuppressWarnings("restricted")
    private static MemorySegment entry(MemorySegment self, int slot) {
        var table = self.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
        return table.reinterpret(ADDRESS.byteSize() * (slot + 1)).getAtIndex(ADDRESS, slot);
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7)) check(result);
        return result;
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self, int a0) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7)) check(result);
        return result;
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self, MemorySegment a0) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7)) check(result);
        return result;
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self, int a0, MemorySegment a1) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0, a1);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7)) check(result);
        return result;
    }

    /// Rejects failed COM operations before consuming any out parameters.
    static void check(int hr) {
        if (hr < 0) throw new IllegalStateException("Shell HRESULT 0x" + Integer.toHexString(hr));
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
