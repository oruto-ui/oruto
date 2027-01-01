package org.glavo.oruto.tui.nativeio;

import org.glavo.oruto.win32.abi.WindowsABI;
import org.glavo.oruto.tui.spi.TerminalColorProfile;
import org.glavo.oruto.tui.spi.TerminalSize;
import org.glavo.oruto.tui.spi.TerminalTransport;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure Java 25 FFM Windows Console VT transport using {@code WaitForMultipleObjects} for zero-spin wakeups.
@NotNullByDefault
final class Win32TerminalTransport implements TerminalTransport {
    /// Win32 standard handle selectors.
    private static final int STD_INPUT_HANDLE = -10;
    private static final int STD_OUTPUT_HANDLE = -11;
    /// Win32 console mode flags.
    private static final int ENABLE_PROCESSED_INPUT = 0x0001;
    private static final int ENABLE_LINE_INPUT = 0x0002;
    private static final int ENABLE_ECHO_INPUT = 0x0004;
    private static final int ENABLE_WINDOW_INPUT = 0x0008;
    private static final int ENABLE_VIRTUAL_TERMINAL_INPUT = 0x0200;
    /// Windows requires processed output for VT interpretation.
    private static final int ENABLE_PROCESSED_OUTPUT = 0x0001;
    /// Enables VT escape processing.
    private static final int ENABLE_VIRTUAL_TERMINAL_PROCESSING = 0x0004;
    private static final int DISABLE_NEWLINE_AUTO_RETURN = 0x0008;
    /// Wait return codes.
    private static final int WAIT_OBJECT_0 = 0;
    private static final int WAIT_TIMEOUT = 258;
    private static final int INFINITE = -1;
    /// Invalid handle sentinel.
    private static final long INVALID_HANDLE_VALUE = ValueLayout.ADDRESS.byteSize() == 4 ? 0xFFFF_FFFFL : -1L;

    /// Downcall handles bound once against {@code kernel32.dll}.
    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup KERNEL32 = SymbolLookup.libraryLookup(
            org.glavo.oruto.win32.abi.Win32Libraries.system32Dll("kernel32.dll"), Arena.global());
    private static final MethodHandle GET_STD_HANDLE = bind("GetStdHandle",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle GET_CONSOLE_MODE = bind("GetConsoleMode",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle SET_CONSOLE_MODE = bind("SetConsoleMode",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    private static final MethodHandle GET_CONSOLE_SCREEN_BUFFER_INFO = bind("GetConsoleScreenBufferInfo",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle CREATE_EVENT_W = bind("CreateEventW",
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle SET_EVENT = bind("SetEvent",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle RESET_EVENT = bind("ResetEvent",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle CLOSE_HANDLE = bind("CloseHandle",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle WAIT_FOR_MULTIPLE_OBJECTS = bind("WaitForMultipleObjects",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
    private static final MethodHandle READ_FILE = bind("ReadFile",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    private static final MethodHandle WRITE_FILE = bind("WriteFile",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));

    /// Console input handle.
    private final MemorySegment hIn;
    /// Console output handle.
    private final MemorySegment hOut;
    /// Manual-reset event handle interrupting blocking waits immediately.
    private final MemorySegment hWakeup;
    /// Original console input mode restored on exit.
    private final int originalInMode;
    /// Original console output mode restored on exit.
    private final int originalOutMode;
    /// Detected color capability.
    private final TerminalColorProfile colorProfile;
    /// Confined scratch arena owned by the transport.
    private final Arena arena = Arena.ofShared();
    /// Preallocated two-handle wait array `[hIn, hWakeup]`.
    private final MemorySegment waitHandles;
    /// Preallocated 22-byte `CONSOLE_SCREEN_BUFFER_INFO` buffer.
    private final MemorySegment csbi;
    /// Preallocated 4-byte transfer count output cell.
    private final MemorySegment bytesCount;
    /// Preallocated I/O scratch buffer.
    private final MemorySegment ioBuffer;
    /// Last known terminal grid size.
    private volatile TerminalSize lastSize;
    /// Optional resize callback.
    private volatile @Nullable Consumer<TerminalSize> resizeListener;
    /// Tracks raw mode state idempotently.
    private final AtomicBoolean rawMode = new AtomicBoolean();
    /// Guards close idempotency.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// Creates a Windows Console VT transport over the given handles.
    private Win32TerminalTransport(MemorySegment hIn, MemorySegment hOut, MemorySegment hWakeup,
                                   int originalInMode, int originalOutMode) {
        this.hIn = hIn;
        this.hOut = hOut;
        this.hWakeup = hWakeup;
        this.originalInMode = originalInMode;
        this.originalOutMode = originalOutMode;
        this.colorProfile = TerminalColorProfile.detectFromEnvironment();
        this.waitHandles = arena.allocate(ValueLayout.ADDRESS, 2);
        this.waitHandles.setAtIndex(ValueLayout.ADDRESS, 0, hIn);
        this.waitHandles.setAtIndex(ValueLayout.ADDRESS, 1, hWakeup);
        this.csbi = arena.allocate(24);
        this.bytesCount = arena.allocate(ValueLayout.JAVA_INT);
        this.ioBuffer = arena.allocate(4096);
        this.lastSize = querySize();
    }

    /// Probes whether stdin and stdout are attached to an interactive Windows console.
    static boolean isInteractive() {
        try (var scratch = Arena.ofConfined()) {
            MemorySegment mode = scratch.allocate(ValueLayout.JAVA_INT);
            MemorySegment hIn = (MemorySegment) GET_STD_HANDLE.invokeExact(STD_INPUT_HANDLE);
            MemorySegment hOut = (MemorySegment) GET_STD_HANDLE.invokeExact(STD_OUTPUT_HANDLE);
            if (isInvalid(hIn) || isInvalid(hOut)) return false;
            if ((int) GET_CONSOLE_MODE.invokeExact(hIn, mode) == 0) return false;
            int input = mode.get(ValueLayout.JAVA_INT, 0);
            if ((int) GET_CONSOLE_MODE.invokeExact(hOut, mode) == 0) return false;
            return supportsVT(hIn, input, hOut, mode.get(ValueLayout.JAVA_INT, 0));
        } catch (Throwable ex) {
            return false;
        }
    }

    /// Probes both VT directions without leaving the console in raw mode.
    private static boolean supportsVT(MemorySegment input, int inMode, MemorySegment output, int outMode)
            throws Throwable {
        int flags = outMode | ENABLE_PROCESSED_OUTPUT | ENABLE_VIRTUAL_TERMINAL_PROCESSING;
        if ((int) SET_CONSOLE_MODE.invokeExact(output, flags) == 0) return false;
        try {
            if ((int) SET_CONSOLE_MODE.invokeExact(input, inMode | ENABLE_VIRTUAL_TERMINAL_INPUT) == 0)
                return false;
            return (int) SET_CONSOLE_MODE.invokeExact(input, inMode) != 0;
        } finally {
            int ignored = (int) SET_CONSOLE_MODE.invokeExact(output, outMode);
        }
    }

    /// Opens the active Windows console session.
    static Win32TerminalTransport open() throws IOException {
        try (var scratch = Arena.ofConfined()) {
            MemorySegment mode = scratch.allocate(ValueLayout.JAVA_INT);
            MemorySegment hIn = (MemorySegment) GET_STD_HANDLE.invokeExact(STD_INPUT_HANDLE);
            MemorySegment hOut = (MemorySegment) GET_STD_HANDLE.invokeExact(STD_OUTPUT_HANDLE);
            if (isInvalid(hIn) || isInvalid(hOut)) {
                throw new IOException("Standard handles are not attached to a console");
            }
            if (((int) GET_CONSOLE_MODE.invokeExact(hIn, mode)) == 0) {
                throw new IOException("GetConsoleMode(stdin) failed");
            }
            int inMode = mode.get(ValueLayout.JAVA_INT, 0);
            if (((int) GET_CONSOLE_MODE.invokeExact(hOut, mode)) == 0) {
                throw new IOException("GetConsoleMode(stdout) failed");
            }
            int outMode = mode.get(ValueLayout.JAVA_INT, 0);
            if (!supportsVT(hIn, inMode, hOut, outMode))
                throw new IOException("This Windows console does not support virtual terminal input and output");
            MemorySegment hWakeup = (MemorySegment) CREATE_EVENT_W.invokeExact(
                    MemorySegment.NULL, 1, 0, MemorySegment.NULL);
            if (hWakeup.address() == 0L) {
                throw new IOException("CreateEventW failed");
            }
            return new Win32TerminalTransport(hIn, hOut, hWakeup, inMode, outMode);
        } catch (IOException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IOException("Failed to open Win32 console transport", ex);
        }
    }

    @Override
    public TerminalSize size() {
        return querySize();
    }

    @Override
    public TerminalColorProfile colorProfile() {
        return colorProfile;
    }

    @Override
    public boolean isInteractiveTty() {
        return true;
    }

    @Override
    public void enterRawMode() throws IOException {
        if (!rawMode.compareAndSet(false, true)) return;
        int nextIn = (originalInMode & ~(ENABLE_ECHO_INPUT | ENABLE_LINE_INPUT | ENABLE_PROCESSED_INPUT))
                | ENABLE_VIRTUAL_TERMINAL_INPUT | ENABLE_WINDOW_INPUT;
        int nextOut = originalOutMode | ENABLE_PROCESSED_OUTPUT | ENABLE_VIRTUAL_TERMINAL_PROCESSING;
        try {
            if ((int) SET_CONSOLE_MODE.invokeExact(hOut, nextOut | DISABLE_NEWLINE_AUTO_RETURN) == 0
                    && (int) SET_CONSOLE_MODE.invokeExact(hOut, nextOut) == 0)
                throw new IOException("This Windows console rejected virtual terminal output");
            if ((int) SET_CONSOLE_MODE.invokeExact(hIn, nextIn) == 0)
                throw new IOException("This Windows console rejected virtual terminal input");
        } catch (IOException ex) {
            exitRawMode();
            throw ex;
        } catch (Throwable ex) {
            exitRawMode();
            throw new IOException("Failed to enter Win32 raw mode", ex);
        }
    }

    @Override
    public void exitRawMode() {
        if (!rawMode.compareAndSet(true, false)) return;
        try {
            try {
                int ignoredIn = (int) SET_CONSOLE_MODE.invokeExact(hIn, originalInMode);
            } finally {
                int ignoredOut = (int) SET_CONSOLE_MODE.invokeExact(hOut, originalOutMode);
            }
        } catch (Throwable ignored) {
            // Best-effort console restore during teardown.
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int length, int timeoutMillis) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0 || closed.get()) return 0;
        int waitMs = timeoutMillis < 0 ? INFINITE : timeoutMillis;
        try {
            int result = (int) WAIT_FOR_MULTIPLE_OBJECTS.invokeExact(2, waitHandles, 0, waitMs);
            if (result == WAIT_OBJECT_0 + 1) {
                int ignored = (int) RESET_EVENT.invokeExact(hWakeup);
                checkResize();
                return 0;
            }
            if (result == WAIT_TIMEOUT) {
                checkResize();
                return 0;
            }
            if (result != WAIT_OBJECT_0) {
                return -1;
            }
            int chunk = (int) Math.min(length, ioBuffer.byteSize());
            bytesCount.set(ValueLayout.JAVA_INT, 0, 0);
            int ok = (int) READ_FILE.invokeExact(hIn, ioBuffer, chunk, bytesCount, MemorySegment.NULL);
            checkResize();
            if (ok == 0) {
                return -1;
            }
            int n = bytesCount.get(ValueLayout.JAVA_INT, 0);
            if (n > 0) {
                MemorySegment.copy(ioBuffer, ValueLayout.JAVA_BYTE, 0, buffer, offset, n);
            }
            return n;
        } catch (Throwable ex) {
            throw new IOException("Win32 console read failed", ex);
        }
    }

    @Override
    public void write(byte[] utf8Bytes, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, utf8Bytes.length);
        if (length == 0 || closed.get()) return;
        int pos = offset;
        int remaining = length;
        try {
            while (remaining > 0) {
                int chunk = (int) Math.min(remaining, ioBuffer.byteSize());
                MemorySegment.copy(utf8Bytes, pos, ioBuffer, ValueLayout.JAVA_BYTE, 0, chunk);
                bytesCount.set(ValueLayout.JAVA_INT, 0, 0);
                int ok = (int) WRITE_FILE.invokeExact(hOut, ioBuffer, chunk, bytesCount, MemorySegment.NULL);
                if (ok == 0) {
                    throw new IOException("WriteFile(stdout) failed");
                }
                int written = bytesCount.get(ValueLayout.JAVA_INT, 0);
                if (written <= 0) break;
                pos += written;
                remaining -= written;
            }
        } catch (IOException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IOException("Win32 console write failed", ex);
        }
    }

    @Override
    public void wakeup() {
        if (closed.get()) return;
        try {
            int ignored = (int) SET_EVENT.invokeExact(hWakeup);
        } catch (Throwable ignored) {
            // Transport closing.
        }
    }

    @Override
    public void onResize(@Nullable Consumer<TerminalSize> listener) {
        resizeListener = listener;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        exitRawMode();
        try {
            int ignored = (int) CLOSE_HANDLE.invokeExact(hWakeup);
        } catch (Throwable ignored) {
            // Best-effort event cleanup.
        }
        if (arena.scope().isAlive()) {
            arena.close();
        }
    }

    /// Reads the visible window size via {@code GetConsoleScreenBufferInfo}.
    private TerminalSize querySize() {
        if (closed.get()) return lastSize;
        try {
            if (((int) GET_CONSOLE_SCREEN_BUFFER_INFO.invokeExact(hOut, csbi)) != 0) {
                short left = csbi.get(ValueLayout.JAVA_SHORT_UNALIGNED, 10);
                short top = csbi.get(ValueLayout.JAVA_SHORT_UNALIGNED, 12);
                short right = csbi.get(ValueLayout.JAVA_SHORT_UNALIGNED, 14);
                short bottom = csbi.get(ValueLayout.JAVA_SHORT_UNALIGNED, 16);
                int cols = Math.max(1, right - left + 1);
                int rows = Math.max(1, bottom - top + 1);
                return new TerminalSize(cols, rows);
            }
        } catch (Throwable ignored) {
            // Retain previous size if query fails.
        }
        return lastSize == null ? new TerminalSize(80, 24) : lastSize;
    }

    /// Fires {@link #resizeListener} whenever visible console dimensions change.
    private void checkResize() {
        TerminalSize current = querySize();
        if (!current.equals(lastSize)) {
            lastSize = current;
            @Nullable var listener = resizeListener;
            if (listener != null) listener.accept(current);
        }
    }

    /// Checks for NULL or {@code INVALID_HANDLE_VALUE}.
    private static boolean isInvalid(MemorySegment handle) {
        long addr = handle.address();
        return addr == 0L || addr == INVALID_HANDLE_VALUE;
    }

    /// Resolves and binds one {@code kernel32.dll} entry point once.
    private static MethodHandle bind(String name, FunctionDescriptor descriptor) {
        MemorySegment addr = KERNEL32.find(name)
                .orElseThrow(() -> new UnsatisfiedLinkError("Missing kernel32 symbol: " + name));
        return LINKER.downcallHandle(addr, descriptor, WindowsABI.options());
    }
}
