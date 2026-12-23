package cloud.oruto.platform.win32.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Win64 calling conventions. Descriptors are portable to build hosts without Windows libraries.
@NotNullByDefault
enum Call {
    /// Retrieves the current executable module.
    GetModuleHandleW(ADDRESS, ADDRESS),
    /// Enables per-monitor DPI awareness.
    SetProcessDpiAwarenessContext(JAVA_INT, ADDRESS),
    /// Reads the window's current DPI.
    GetDpiForWindow(JAVA_INT, ADDRESS),
    /// Reads the default display DPI.
    GetDpiForSystem(JAVA_INT),
    /// Converts client area dimensions to outer dimensions.
    AdjustWindowRectExForDpi(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Loads a shared system cursor.
    LoadCursorW(ADDRESS, ADDRESS, ADDRESS),
    /// Registers the callback and class name.
    RegisterClassExW(JAVA_SHORT, ADDRESS),
    /// Retires the class after window destruction.
    UnregisterClassW(JAVA_INT, ADDRESS, ADDRESS),
    /// Creates an initially hidden window.
    CreateWindowExW(ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// Destroys a window on its owner thread.
    DestroyWindow(JAVA_INT, ADDRESS),
    /// Implements default system message behavior.
    DefWindowProcW(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG),
    /// Blocks waiting for a thread message.
    GetMessageW(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    /// Removes a queued message without blocking.
    PeekMessageW(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Generates character messages.
    TranslateMessage(JAVA_INT, ADDRESS),
    /// Routes a message to the native callback.
    DispatchMessageW(JAVA_LONG, ADDRESS),
    /// Queues a message without waiting.
    PostMessageW(JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG),
    /// Terminates the current message pump.
    PostQuitMessage(null, JAVA_INT),
    /// Sets a window's visual state.
    ShowWindow(JAVA_INT, ADDRESS, JAVA_INT),
    /// Tests the visibility of the owner window.
    IsWindowVisible(JAVA_INT, ADDRESS),
    /// Updates the frame caption.
    SetWindowTextW(JAVA_INT, ADDRESS, ADDRESS),
    /// Applies physical outer bounds.
    SetWindowPos(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Measures the current client area.
    GetClientRect(JAVA_INT, ADDRESS, ADDRESS),
    /// Projects client coordinates onto the desktop.
    ClientToScreen(JAVA_INT, ADDRESS, ADDRESS),
    /// Converts wheel coordinates to the client area.
    ScreenToClient(JAVA_INT, ADDRESS, ADDRESS),
    /// Selects a window's nearest monitor.
    MonitorFromWindow(ADDRESS, ADDRESS, JAVA_INT),
    /// Reads the physical monitor work area.
    GetMonitorInfoW(JAVA_INT, ADDRESS, ADDRESS),
    /// Starts a paint and validates its update region.
    BeginPaint(ADDRESS, ADDRESS, ADDRESS),
    /// Completes a paint.
    EndPaint(JAVA_INT, ADDRESS, ADDRESS),
    /// Borrows a window DC.
    GetDC(ADDRESS, ADDRESS),
    /// Returns a window DC.
    ReleaseDC(JAVA_INT, ADDRESS, ADDRESS),
    /// Requests a leave notification.
    TrackMouseEvent(JAVA_INT, ADDRESS),
    /// Captures a mouse drag.
    SetCapture(ADDRESS, ADDRESS),
    /// Ends mouse capture.
    ReleaseCapture(JAVA_INT),
    /// Returns the current mouse capture owner.
    GetCapture(ADDRESS),
    /// Reads modifier key state.
    GetKeyState(JAVA_SHORT, JAVA_INT),
    /// Creates a memory DC.
    CreateCompatibleDC(ADDRESS, ADDRESS),
    /// Destroys a memory DC.
    DeleteDC(JAVA_INT, ADDRESS),
    /// Allocates a writable bitmap.
    CreateDIBSection(ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT),
    /// Selects a bitmap into a DC.
    SelectObject(ADDRESS, ADDRESS, ADDRESS),
    /// Frees a detached bitmap.
    DeleteObject(JAVA_INT, ADDRESS),
    /// Copies the DIB to a client area.
    BitBlt(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Drains outstanding GDI writes.
    GdiFlush(JAVA_INT),
    /// Distinguishes an empty paint region from a failed copy.
    GetClipBox(JAVA_INT, ADDRESS, ADDRESS),
    /// Schedules a deferred capped frame request.
    SetTimer(JAVA_LONG, ADDRESS, JAVA_LONG, JAVA_INT, ADDRESS),
    /// Retires a window-local timer.
    KillTimer(JAVA_INT, ADDRESS, JAVA_LONG);

    /// Win64 WNDPROC signature with pointer-sized message parameters.
    static final FunctionDescriptor PROCEDURE = FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG);

    /// Exact layout shared by the native linker and AOT metadata.
    private final FunctionDescriptor descriptor;

    /// Declares a system call.
    Call(@Nullable MemoryLayout result, MemoryLayout... arguments) {
        descriptor = result == null ? FunctionDescriptor.ofVoid(arguments) : FunctionDescriptor.of(result, arguments);
    }

    /// Loads the process-wide system libraries only for native calls.
    @NotNullByDefault
    private static final class Libraries {
        /// Downcalls in declaration order.
        private static final MethodHandle @Unmodifiable [] HANDLES = load();

        /// Binds all functions before any window or callback is created.
        @SuppressWarnings("restricted")
        private static MethodHandle @Unmodifiable [] load() {
            var linker = Linker.nativeLinker();
            var symbols = SymbolLookup.libraryLookup("user32.dll", Arena.global())
                    .or(SymbolLookup.libraryLookup("gdi32.dll", Arena.global()))
                    .or(SymbolLookup.libraryLookup("kernel32.dll", Arena.global()));
            var calls = values();
            var handles = new MethodHandle[calls.length];
            for (var call : calls) {
                handles[call.ordinal()] = linker.downcallHandle(symbols.find(call.name()).orElseThrow(), call.descriptor);
            }
            return handles;
        }
    }

    /// Calls a bound system function, preserving native runtime failures.
    private @Nullable Object invoke(Object[] arguments) {
        try {
            return Libraries.HANDLES[ordinal()].invokeWithArguments(arguments);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Invokes a function returning a pointer or handle.
    MemorySegment pointer(Object... arguments) {
        return (MemorySegment) invoke(arguments);
    }

    /// Invokes a function returning a BOOL, short or int.
    int number(Object... arguments) {
        return ((Number) invoke(arguments)).intValue();
    }

    /// Invokes a function returning a pointer-sized integer.
    long result(Object... arguments) {
        return (long) invoke(arguments);
    }

    /// Requires a nonzero Win32 success code.
    void check(Object... arguments) {
        if (number(arguments) == 0) throw new IllegalStateException(name() + " failed");
    }

    /// Posts WM_QUIT without a return value.
    static void quit() {
        PostQuitMessage.invoke(new Object[]{0});
    }

    /// Requires a valid returned handle.
    MemorySegment handle(Object... arguments) {
        var value = pointer(arguments);
        if (value.address() == 0) throw new IllegalStateException(name() + " failed");
        return value;
    }

    /// Produces the canonical GraalVM metadata from the actual FFM contracts.
    static String metadata() {
        var downcalls = new LinkedHashSet<String>();
        for (var call : values()) downcalls.add(entry(call.descriptor));
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", downcalls)
                + "\n    ],\n    \"upcalls\": [\n" + entry(PROCEDURE) + "\n    ]\n  }\n}\n";
    }

    /// A single distinct C signature.
    private static String entry(FunctionDescriptor signature) {
        var result = signature.returnLayout().map(Call::type).orElse("\"void\"");
        return "      {\"returnType\": " + result + ", \"parameterTypes\": ["
                + signature.argumentLayouts().stream().map(Call::type).collect(Collectors.joining(", ")) + "]}";
    }

    /// Maps exact Java layouts to canonical C names on Windows.
    private static String type(MemoryLayout layout) {
        if (layout.equals(ADDRESS)) return "\"void*\"";
        if (layout.equals(JAVA_INT)) return "\"int\"";
        if (layout.equals(JAVA_LONG)) return "\"long long\"";
        if (layout.equals(JAVA_SHORT)) return "\"short\"";
        throw new IllegalArgumentException(layout.toString());
    }
}
