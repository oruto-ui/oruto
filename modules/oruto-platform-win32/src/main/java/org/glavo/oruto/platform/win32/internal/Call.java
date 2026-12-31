package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.win32.abi.WindowsABI;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import static org.glavo.oruto.platform.win32.internal.Win32ABI.*;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Windows calling conventions. Descriptors are portable to build hosts without Windows libraries.
@NotNullByDefault
enum Call {
    /// Locks the current window station's clipboard.
    OpenClipboard(JAVA_INT, ADDRESS),
    /// Releases the clipboard lock.
    CloseClipboard(JAVA_INT),
    /// Replaces the clipboard owner.
    EmptyClipboard(JAVA_INT),
    /// Checks the current clipboard owner.
    GetClipboardOwner(ADDRESS),
    /// Registers a clipboard update recipient.
    AddClipboardFormatListener(JAVA_INT, ADDRESS),
    /// Removes a clipboard update recipient.
    RemoveClipboardFormatListener(JAVA_INT, ADDRESS),
    /// Reads SYSTEM_POWER_STATUS.
    GetSystemPowerStatus(JAVA_INT, ADDRESS),
    /// Subscribes or unsubscribes HID usage pairs.
    RegisterRawInputDevices(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT),
    /// Enumerates device handles.
    GetRawInputDeviceList(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT),
    /// Reads device identity, path or preparsed descriptor.
    GetRawInputDeviceInfoW(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// Copies one native input packet.
    GetRawInputData(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT),
    /// HID collection capabilities.
    HidP_GetCaps(JAVA_INT, ADDRESS, ADDRESS),
    /// Digital report fields.
    HidP_GetButtonCaps(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// Analog report fields.
    HidP_GetValueCaps(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// Active usages on one button page.
    HidP_GetUsages(JAVA_INT, JAVA_INT, JAVA_SHORT, JAVA_SHORT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// Raw analog sample.
    HidP_GetUsageValue(JAVA_INT, JAVA_INT, JAVA_SHORT, JAVA_SHORT, JAVA_SHORT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// Requests a shell verb.
    ShellExecuteW(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    /// Allocates an absolute shell item identifier.
    ILCreateFromPathW(ADDRESS, ADDRESS),
    /// Selects an absolute item in Explorer.
    SHOpenFolderAndSelectItems(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT),
    /// Releases a shell item identifier.
    ILFree(null, ADDRESS),
    /// Reads conversion and sentence flags.
    ImmGetConversionStatus(JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// Applies conversion and sentence flags.
    ImmSetConversionStatus(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT),
    /// Publishes movable memory or a delayed promise.
    SetClipboardData(ADDRESS, JAVA_INT, ADDRESS),
    /// Requests a format from the current owner.
    GetClipboardData(ADDRESS, JAVA_INT),
    /// Tests availability without rendering data.
    IsClipboardFormatAvailable(JAVA_INT, JAVA_INT),
    /// Resolves a named format.
    RegisterClipboardFormatW(JAVA_INT, ADDRESS),
    /// Enumerates clipboard formats under the open lock.
    EnumClipboardFormats(JAVA_INT, JAVA_INT),
    /// Reads a registered format name.
    GetClipboardFormatNameW(JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT),
    /// Creates a movable memory object.
    GlobalAlloc(ADDRESS, JAVA_INT, PTR_INT),
    /// Pins a memory object.
    GlobalLock(ADDRESS, ADDRESS),
    /// Unpins a memory object.
    GlobalUnlock(JAVA_INT, ADDRESS),
    /// Measures an allocation in bytes.
    GlobalSize(PTR_INT, ADDRESS),
    /// Disposes memory before ownership transfer.
    GlobalFree(ADDRESS, ADDRESS),
    /// Returns the calling thread identifier.
    GetCurrentThreadId(JAVA_INT),
    /// Desktop associated with a thread.
    GetThreadDesktop(ADDRESS, JAVA_INT),
    /// Queries desktop visibility.
    GetUserObjectInformationW(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
    /// Creates an isolated clipboard namespace.
    CreateWindowStationW(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// Binds a process to its window station.
    SetProcessWindowStation(JAVA_INT, ADDRESS),
    /// Creates a desktop in the current window station.
    CreateDesktopW(ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// Binds the calling thread to a desktop before creating windows.
    SetThreadDesktop(JAVA_INT, ADDRESS),
    /// Publishes a UI Automation provider for WM_GETOBJECT.
    UiaReturnRawElementProvider(PTR_INT, ADDRESS, PTR_INT, PTR_INT, ADDRESS),
    /// Retrieves the default HWND provider.
    UiaHostProviderFromHwnd(JAVA_INT, ADDRESS, ADDRESS),
    /// Broadcasts a provider event.
    UiaRaiseAutomationEvent(JAVA_INT, ADDRESS, JAVA_INT),
    /// Detaches a provider from UI Automation.
    UiaDisconnectProvider(JAVA_INT, ADDRESS),
    /// Allocates a caller-owned automation string.
    SysAllocStringLen(ADDRESS, ADDRESS, JAVA_INT),
    /// Releases a caller-owned automation string.
    SysFreeString(null, ADDRESS),
    /// Creates a vector for a fragment runtime ID.
    SafeArrayCreateVector(ADDRESS, JAVA_SHORT, JAVA_INT, JAVA_INT),
    /// Writes an automation array element.
    SafeArrayPutElement(JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    /// Releases a failed array result.
    SafeArrayDestroy(JAVA_INT, ADDRESS),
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
    DefWindowProcW(PTR_INT, ADDRESS, JAVA_INT, PTR_INT, PTR_INT),
    /// Blocks waiting for a thread message.
    GetMessageW(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    /// Removes a queued message without blocking.
    PeekMessageW(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Generates character messages.
    TranslateMessage(JAVA_INT, ADDRESS),
    /// Routes a message to the native callback.
    DispatchMessageW(PTR_INT, ADDRESS),
    /// Queues a message without waiting.
    PostMessageW(JAVA_INT, ADDRESS, JAVA_INT, PTR_INT, PTR_INT),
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
    /// Delivers a synchronous message to a host window.
    SendMessageW(PTR_INT, ADDRESS, JAVA_INT, PTR_INT, PTR_INT),
    /// Borrows the current input method context.
    ImmGetContext(ADDRESS, ADDRESS),
    /// Returns a borrowed input method context.
    ImmReleaseContext(JAVA_INT, ADDRESS, ADDRESS),
    /// Reads UTF-16 text, attributes or a scalar position.
    ImmGetCompositionStringW(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT),
    /// Sets the candidate exclusion rectangle.
    ImmSetCandidateWindow(JAVA_INT, ADDRESS, ADDRESS),
    /// Positions composition at the caret.
    ImmSetCompositionWindow(JAVA_INT, ADDRESS, ADDRESS),
    /// Cancels composition at the input method.
    ImmNotifyIME(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Enables or removes the default input context.
    ImmAssociateContextEx(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT),
    /// Reads DWM material availability.
    DwmGetWindowAttribute(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT),
    /// Sets the DWM material or appearance.
    DwmSetWindowAttribute(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT),
    /// Extends the system frame into custom captions.
    DwmExtendFrameIntoClientArea(JAVA_INT, ADDRESS, ADDRESS),
    /// Reads window style bits.
    /// Allocates a child clipping region.
    CreateRectRgn(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Transfers a clipping region to the window manager.
    SetWindowRgn(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT),
    /// Transfers keyboard focus.
    SetFocus(ADDRESS, ADDRESS),
    /// Reads a window style.
    GetWindowLongW(JAVA_INT, ADDRESS, JAVA_INT),
    /// Changes extended style bits.
    SetWindowLongW(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT),
    /// Checks the maximized state.
    IsZoomed(JAVA_INT, ADDRESS),
    /// Reads per-monitor sizing and caption metrics.
    GetSystemMetricsForDpi(JAVA_INT, JAVA_INT, JAVA_INT),
    /// Measures the current client area.
    GetClientRect(JAVA_INT, ADDRESS, ADDRESS),
    /// Projects client coordinates onto the desktop.
    ClientToScreen(JAVA_INT, ADDRESS, ADDRESS),
    /// Converts wheel coordinates to the client area.
    ScreenToClient(JAVA_INT, ADDRESS, ADDRESS),
    /// Selects a window's nearest monitor.
    MonitorFromWindow(ADDRESS, ADDRESS, JAVA_INT),
    /// Selects the monitor containing a screen-space `POINT`.
    MonitorFromPoint(ADDRESS, POINT_LAYOUT, JAVA_INT),
    /// Retrieves a window with the specified relationship to a given window.
    GetWindow(ADDRESS, ADDRESS, JAVA_INT),
    /// Reads the physical monitor work area.
    GetMonitorInfoW(JAVA_INT, ADDRESS, ADDRESS),
    /// Enumerates attached monitors.
    EnumDisplayMonitors(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, PTR_INT),
    /// Reads current display mode frequency and orientation.
    EnumDisplaySettingsW(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
    /// Queries array sizes for active CCD display paths and modes.
    GetDisplayConfigBufferSizes(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS),
    /// Queries active CCD display configuration paths and modes.
    QueryDisplayConfig(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// Queries CCD device properties including advanced color and SDR white level.
    DisplayConfigGetDeviceInfo(JAVA_INT, ADDRESS),
    /// Effective monitor DPI.
    GetDpiForMonitor(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// Restored outer frame in workspace coordinates.
    GetWindowPlacement(JAVA_INT, ADDRESS, ADDRESS),
    /// Outer window coordinates.
    GetWindowRect(JAVA_INT, ADDRESS, ADDRESS),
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
    /// Maps a virtual key code to its unshifted character without mutating dead-key state.
    MapVirtualKeyW(JAVA_INT, JAVA_INT, JAVA_INT),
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
    SetTimer(PTR_INT, ADDRESS, PTR_INT, JAVA_INT, ADDRESS),
    /// Retires a window-local timer.
    KillTimer(JAVA_INT, ADDRESS, PTR_INT),
    /// Sets the cursor for the active input queue.
    SetCursor(ADDRESS, ADDRESS),
    /// Gets the mouse position on the desktop.
    GetCursorPos(JAVA_INT, ADDRESS),
    /// Global shortcut registration.
    RegisterHotKey(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Releases a shortcut.
    UnregisterHotKey(JAVA_INT, ADDRESS, JAVA_INT),
    /// Monochrome icon mask.
    CreateBitmap(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS),
    /// Copies icon bitmaps.
    CreateIconIndirect(ADDRESS, ADDRESS),
    /// Releases a private icon.
    DestroyIcon(JAVA_INT, ADDRESS),
    /// Shell notification area.
    Shell_NotifyIconW(JAVA_INT, JAVA_INT, ADDRESS),
    /// Native context menu.
    CreatePopupMenu(ADDRESS),
    /// Appends a command.
    AppendMenuW(JAVA_INT, ADDRESS, JAVA_INT, PTR_INT, ADDRESS),
    /// Activates the popup owner.
    SetForegroundWindow(JAVA_INT, ADDRESS),
    /// Enables or disables mouse and keyboard input for a native window.
    EnableWindow(JAVA_INT, ADDRESS, JAVA_INT),
    /// Returns the selected command.
    TrackPopupMenuEx(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS),
    /// Releases a popup menu.
    DestroyMenu(JAVA_INT, ADDRESS),
    /// Finds the topmost window under a Windows POINT.
    WindowFromPoint(ADDRESS, POINT_LAYOUT),
    /// Queries the type and bytes of a registry value.
    RegQueryValueExW(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// Opens the system font link registry key for enumeration.
    RegOpenKeyExW(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    /// Enumerates font link source families.
    RegEnumValueW(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// Releases an opened registry key.
    RegCloseKey(JAVA_INT, ADDRESS),
    /// Reads accessibility preferences.
    SystemParametersInfoW(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT),
    /// Enables shell file drops.
    DragAcceptFiles(null, ADDRESS, JAVA_INT),
    /// Reads a file count or path from an HDROP.
    DragQueryFileW(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT),
    /// Reads the drop point relative to the client area.
    DragQueryPoint(JAVA_INT, ADDRESS, ADDRESS),
    /// Releases a shell drop handle.
    DragFinish(null, ADDRESS),
    /// Initializes a COM apartment on the caller.
    CoInitializeEx(JAVA_INT, ADDRESS, JAVA_INT),
    /// Activates a COM class.
    CoCreateInstance(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    /// Releases shell-allocated strings.
    CoTaskMemFree(null, ADDRESS),
    /// Balances successful apartment initialization.
    CoUninitialize(null),
    /// Sets process-wide awareness on Vista through Windows 8.
    SetProcessDPIAware(JAVA_INT),
    /// Reads screen DPI from a GDI device context.
    GetDeviceCaps(JAVA_INT, ADDRESS, JAVA_INT),
    /// Calculates frame dimensions at the process DPI.
    AdjustWindowRectEx(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    /// Reads the current system double-click interval in milliseconds.
    GetDoubleClickTime(JAVA_INT),
    /// Reads the current caret blink interval in milliseconds, or -1 for no blinking.
    GetCaretBlinkTime(JAVA_INT),
    /// Queries metrics at the process DPI.
    GetSystemMetrics(JAVA_INT, JAVA_INT),
    /// Joins the legacy clipboard viewer chain.
    SetClipboardViewer(ADDRESS, ADDRESS),
    /// Removes the mailbox from the viewer chain.
    ChangeClipboardChain(JAVA_INT, ADDRESS, ADDRESS),
    /// Selects one or more existing files.
    GetOpenFileNameW(JAVA_INT, ADDRESS),
    /// Selects a destination file.
    GetSaveFileNameW(JAVA_INT, ADDRESS),
    /// Distinguishes cancellation from common dialog failures.
    CommDlgExtendedError(JAVA_INT),
    /// Selects a shell folder.
    SHBrowseForFolderW(ADDRESS, ADDRESS),
    /// Converts a filesystem PIDL to a path.
    SHGetPathFromIDListW(JAVA_INT, ADDRESS, ADDRESS),
    /// Resolves an initial directory as a shell item.
    SHCreateItemFromParsingName(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    /// SetThreadExecutionState.
    SetThreadExecutionState(JAVA_INT, JAVA_INT),
    /// FlashWindowEx.
    FlashWindowEx(JAVA_INT, ADDRESS),
    /// IsIconic.
    IsIconic(JAVA_INT, ADDRESS),
    /// SetWindowPlacement.
    SetWindowPlacement(JAVA_INT, ADDRESS, ADDRESS),
    /// ClipCursor.
    ClipCursor(JAVA_INT, ADDRESS),
    /// ShowCursor.
    ShowCursor(JAVA_INT, JAVA_INT),
    /// GetPointerType.
    GetPointerType(JAVA_INT, JAVA_INT, ADDRESS),
    /// GetPointerPenInfo.
    GetPointerPenInfo(JAVA_INT, JAVA_INT, ADDRESS),
    /// Current focus owner on this thread.
    GetFocus(ADDRESS);

    /// Windows MONITORENUMPROC callback signature.
    static final FunctionDescriptor MONITOR = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, PTR_INT);
    /// Window procedure.
    static final FunctionDescriptor PROCEDURE = FunctionDescriptor.of(PTR_INT, ADDRESS, JAVA_INT, PTR_INT, PTR_INT);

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
        private static final @Nullable MethodHandle @Unmodifiable [] EXACT = load();
        /// Pre-adapted fallback for uncommon signatures.
        private static final @Nullable MethodHandle @Unmodifiable [] HANDLES =
                java.util.Arrays.stream(EXACT).map(h -> h == null ? null : adapt(h)).toArray(MethodHandle[]::new);

        /// Binds all functions before any window or callback is created.
        @SuppressWarnings("restricted")
        private static @Nullable MethodHandle @Unmodifiable [] load() {
            var linker = Linker.nativeLinker();
            var symbols = SymbolLookup.libraryLookup("user32.dll", Arena.global())
                    .or(SymbolLookup.libraryLookup("gdi32.dll", Arena.global()))
                    .or(SymbolLookup.libraryLookup("imm32.dll", Arena.global()))
                    .or(SymbolLookup.libraryLookup("oleaut32.dll", Arena.global()))
                    .or(SymbolLookup.libraryLookup("shell32.dll", Arena.global()))
                    .or(SymbolLookup.libraryLookup("ole32.dll", Arena.global()))
                    .or(SymbolLookup.libraryLookup("advapi32.dll", Arena.global()))
                    .or(SymbolLookup.libraryLookup("kernel32.dll", Arena.global()));
            @Nullable String root = System.getenv("SystemRoot");
            var system = java.nio.file.Path.of(root == null || root.isBlank() ? "C:\\Windows" : root, "System32");
            for (var dll : java.util.List.of("dwmapi.dll", "uiautomationcore.dll", "shcore.dll", "hid.dll", "comdlg32.dll")) {
                try {
                    symbols = symbols.or(SymbolLookup.libraryLookup(system.resolve(dll), Arena.global()));
                } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) {
                    // Missing components disable only their own features.
                }
            }
            var calls = values();
            var handles = new MethodHandle[calls.length];
            for (var call : calls) {
                var address = symbols.find(call.name());
                if (address.isEmpty() && call.optional()) continue;
                var nativeCall = linker.downcallHandle(address.orElseThrow(), call.descriptor, WindowsABI.options());
                handles[call.ordinal()] = ADDRESS.byteSize() == 8 ? nativeCall
                        : MethodHandles.explicitCastArguments(nativeCall, signature(call.descriptor, JAVA_LONG).toMethodType());
            }
            return handles;
        }
    }

    /// Optional functions may be absent on XP or on reduced Windows installations.
    boolean optional() {
        return switch (this) {
            case GetPointerType, GetPointerPenInfo, SetProcessDpiAwarenessContext, SetProcessDPIAware, GetDpiForWindow, GetDpiForSystem,
                    AdjustWindowRectExForDpi, GetSystemMetricsForDpi, GetDpiForMonitor,
                    AddClipboardFormatListener, RemoveClipboardFormatListener,
                    DwmGetWindowAttribute, DwmSetWindowAttribute, DwmExtendFrameIntoClientArea,
                    SHCreateItemFromParsingName, ILCreateFromPathW, ILFree, SHOpenFolderAndSelectItems,
                    GetDisplayConfigBufferSizes, QueryDisplayConfig, DisplayConfigGetDeviceInfo,
                    UiaReturnRawElementProvider, UiaHostProviderFromHwnd, UiaRaiseAutomationEvent, UiaDisconnectProvider,
                    HidP_GetCaps, HidP_GetButtonCaps, HidP_GetValueCaps, HidP_GetUsages, HidP_GetUsageValue,
                    GetOpenFileNameW, GetSaveFileNameW, CommDlgExtendedError, SHBrowseForFolderW,
                    SHGetPathFromIDListW -> true;
            default -> false;
        };
    }

    /// Whether the optional entry point was resolved.
    boolean available() { return Libraries.HANDLES[ordinal()] != null; }

    /// Calls a bound system function, preserving native runtime failures.
    @Nullable Object invoke(Object... arguments) {
        try {
            var handle = Libraries.HANDLES[ordinal()];
            if (handle == null) throw new UnsupportedOperationException(name());
            return (Object) handle.invokeExact(arguments);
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
        long value = (long) invoke(arguments);
        return this == GlobalSize && ADDRESS.byteSize() == 4 ? Integer.toUnsignedLong((int) value) : value;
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

    /// Replaces only pointer-sized scalars. Native pointers keep their address carrier.
    private static FunctionDescriptor signature(FunctionDescriptor shape, MemoryLayout width) {
        var args = shape.argumentLayouts().stream().map(a -> a.equals(PTR_INT) ? width : a).toArray(MemoryLayout[]::new);
        var result = shape.returnLayout().orElse(null);
        return result == null ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(result.equals(PTR_INT) ? width : result, args);
    }

    /// Both data models share one architecture-independent Native Image manifest.
    private static void add(java.util.Set<String> entries, FunctionDescriptor shape) {
        entries.add(entry(signature(shape, JAVA_LONG)));
        entries.add(entry(signature(shape, JAVA_INT)));
    }

    /// Produces the canonical GraalVM metadata from the actual FFM contracts.
    static String metadata() {
        var downcalls = new LinkedHashSet<String>();
        for (var call : values()) add(downcalls, call.descriptor);
        downcalls.add(entry(Win32XInput.STATE));
        downcalls.add(entry(Win32XInput.BATTERY));
        for (var method : DialogMethod.values()) downcalls.add(entry(method.signature));
        var upcalls = new LinkedHashSet<String>();
        add(upcalls, PROCEDURE);
        add(upcalls, MONITOR);
        for (var method : UIAMethod.values()) {
            if (method == UIAMethod.FIND) {
                for (int width : new int[]{8, 4}) {
                    var find = entry(UIAMethod.findSignature(width));
                    upcalls.add(find);
                    downcalls.add(find);
                }
                continue;
            }
            upcalls.add(entry(method.signature));
            downcalls.add(entry(method.signature));
        }
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", downcalls)
                + "\n    ],\n    \"upcalls\": [\n" + String.join(",\n", upcalls) + "\n    ]\n  }\n}\n";
    }

    /// A single distinct C signature.
    private static String entry(FunctionDescriptor signature) {
        var result = signature.returnLayout().map(Call::type).orElse("\"void\"");
        return "      {\"returnType\": " + result + ", \"parameterTypes\": ["
                + signature.argumentLayouts().stream().map(Call::type).collect(Collectors.joining(", ")) + "]}";
    }

    /// Maps exact Java layouts to canonical C names on Windows.
    private static String type(MemoryLayout layout) {
        if (layout instanceof java.lang.foreign.StructLayout group) {
            return group.memberLayouts().stream().map(Call::type).map(t -> t.substring(1, t.length() - 1))
                    .collect(Collectors.joining(", ", "\"struct(", ")\""));
        }
        if (layout instanceof java.lang.foreign.ValueLayout.OfInt) return "\"int\"";
        if (layout.equals(ADDRESS)) return "\"void*\"";
        if (layout.equals(JAVA_BYTE)) return "\"char\"";
        if (layout.equals(JAVA_LONG)) return "\"long long\"";
        if (layout.equals(JAVA_SHORT)) return "\"short\"";
        if (layout.equals(JAVA_DOUBLE)) return "\"double\"";
        throw new IllegalArgumentException(layout.toString());
    }

    /// Adapts heterogeneous ABI signatures once during symbol resolution.
    private static java.lang.invoke.MethodHandle adapt(java.lang.invoke.MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(java.lang.invoke.MethodType.methodType(Object.class, Object[].class));
    }

    /// Fixed signature for `MonitorFromPoint(POINT, DWORD)`.
    MemorySegment exactPointer(MemorySegment a0, int a1) {
        try {
            return (MemorySegment) Libraries.EXACT[ordinal()].invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Fixed message-loop signature for TranslateMessage GetCursorPos.
    int exactInt(MemorySegment a0) {
        try {
            return (int) Libraries.EXACT[ordinal()].invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Requires nonzero success without boxing the result.
    void exactCheck(MemorySegment a0) {
        if (exactInt(a0) == 0) throw new IllegalStateException(name() + " failed");
    }

    /// Fixed message-loop signature for GetClientRect ScreenToClient.
    int exactInt(MemorySegment a0, MemorySegment a1) {
        try {
            return (int) Libraries.EXACT[ordinal()].invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Requires nonzero success without boxing the result.
    void exactCheck(MemorySegment a0, MemorySegment a1) {
        if (exactInt(a0, a1) == 0) throw new IllegalStateException(name() + " failed");
    }

    /// Fixed message-loop signature for GetMessageW.
    int exactInt(MemorySegment a0, MemorySegment a1, int a2, int a3) {
        try {
            return (int) Libraries.EXACT[ordinal()].invokeExact(a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Fixed message-loop signature for PeekMessageW.
    int exactInt(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4) {
        try {
            return (int) Libraries.EXACT[ordinal()].invokeExact(a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Fixed message-loop signature for DispatchMessageW.
    long exactLong(MemorySegment a0) {
        try {
            return (long) Libraries.EXACT[ordinal()].invokeExact(a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Fixed message-loop signature for DefWindowProcW.
    long exactLong(MemorySegment a0, int a1, long a2, long a3) {
        try {
            return (long) Libraries.EXACT[ordinal()].invokeExact(a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Fixed message-loop signature for PostMessageW.
    int exactInt(MemorySegment a0, int a1, long a2, long a3) {
        try {
            return (int) Libraries.EXACT[ordinal()].invokeExact(a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Requires nonzero success without boxing the result.
    void exactCheck(MemorySegment a0, int a1, long a2, long a3) {
        if (exactInt(a0, a1, a2, a3) == 0) throw new IllegalStateException(name() + " failed");
    }

    /// Fixed message-loop signature for SetTimer.
    long exactLong(MemorySegment a0, long a1, int a2, MemorySegment a3) {
        try {
            return (long) Libraries.EXACT[ordinal()].invokeExact(a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    /// Fixed message-loop signature for KillTimer.
    int exactInt(MemorySegment a0, long a1) {
        try {
            return (int) Libraries.EXACT[ordinal()].invokeExact(a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }
}
