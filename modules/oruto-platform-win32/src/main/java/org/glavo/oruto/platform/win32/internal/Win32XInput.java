package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.win32.abi.WindowsAbi;
import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.List;
import static java.lang.foreign.ValueLayout.*;

/// Optional system XInput functions, loaded only for live subscribers.
@NotNullByDefault
final class Win32XInput {
    /// GetState and SetState share an ABI.
    static final FunctionDescriptor STATE = FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS);
    /// Optional wireless battery query.
    static final FunctionDescriptor BATTERY = FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_BYTE, ADDRESS);
    /// State reader.
    private final MethodHandle get;
    /// Motor writer.
    private final MethodHandle set;
    /// Missing on the legacy runtime.
    private final @Nullable MethodHandle battery;

    /// Resolves mandatory entry points as a pair.
    private Win32XInput(SymbolLookup library) {
        var linker = Linker.nativeLinker();
        get = linker.downcallHandle(library.find("XInputGetState").orElseThrow(), STATE, WindowsAbi.options());
        set = linker.downcallHandle(library.find("XInputSetState").orElseThrow(), STATE, WindowsAbi.options());
        battery = library.find("XInputGetBatteryInformation").map(fn -> linker.downcallHandle(fn, BATTERY, WindowsAbi.options())).orElse(null);
    }

    /// Avoids loading from the process working directory.
    static @Nullable Win32XInput load() {
        @Nullable String root = System.getenv("SystemRoot");
        if (root == null) return null;
        for (String dll : List.of("xinput1_4.dll", "xinput1_3.dll", "xinput9_1_0.dll")) {
            try {
                return new Win32XInput(SymbolLookup.libraryLookup(Path.of(root, "System32", dll), Arena.global()));
            } catch (IllegalArgumentException | java.util.NoSuchElementException | UnsatisfiedLinkError ignored) {
                // Try the next system runtime.
            }
        }
        return null;
    }

    /// Reads the current packet.
    boolean read(int slot, MemorySegment dst) {
        try { return (int) get.invokeExact(slot, dst) == 0; }
        catch (Throwable failure) { throw new IllegalStateException(failure); }
    }
    /// Updates vibration.
    boolean write(int slot, MemorySegment src) {
        try { return (int) set.invokeExact(slot, src) == 0; }
        catch (Throwable failure) { throw new IllegalStateException(failure); }
    }
    /// Queries gamepad battery data if available.
    boolean battery(int slot, MemorySegment dst) {
        try { return battery != null && (int) battery.invokeExact(slot, (byte) 0, dst) == 0; }
        catch (Throwable failure) { throw new IllegalStateException(failure); }
    }
}
