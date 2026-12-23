package cloud.oruto.platform.win32.internal;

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

    /// Validates all HRESULTs except cancellation of Show.
    @SuppressWarnings("restricted")
    int call(MemorySegment self, Object... args) throws Throwable {
        var table = self.reinterpret(8).get(ADDRESS, 0);
        var fn = table.reinterpret((slot + 1L) * 8).getAtIndex(ADDRESS, slot);
        int result = (int) Linker.nativeLinker().downcallHandle(fn, signature).bindTo(self).invokeWithArguments(args);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7)) check(result);
        return result;
    }

    /// Rejects failed COM operations before consuming any out parameters.
    static void check(int hr) {
        if (hr < 0) throw new IllegalStateException("Shell HRESULT 0x" + Integer.toHexString(hr));
    }
}
