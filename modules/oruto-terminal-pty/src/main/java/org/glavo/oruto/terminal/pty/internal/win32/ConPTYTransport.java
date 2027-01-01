package org.glavo.oruto.terminal.pty.internal.win32;

import org.glavo.oruto.terminal.spi.TerminalPTYConfig;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.glavo.oruto.win32.abi.WindowsABI;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.locks.ReentrantLock;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// One ConPTY console and process. The child owns no inherited parent pipe handles.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class ConPTYTransport implements TerminalTransport {
    /// Kernel entry points are linked once, only when this backend is selected.
    private static final SymbolLookup KERNEL = SymbolLookup.libraryLookup(
            org.glavo.oruto.win32.abi.Win32Libraries.system32Dll("kernel32.dll"), Arena.global());
    /// Windows passes COORD by value on both pointer widths.
    private static final StructLayout COORD = MemoryLayout.structLayout(JAVA_SHORT.withName("X"), JAVA_SHORT.withName("Y"));
    /// Native pointer width in bytes.
    private static final int POINTER = (int) ADDRESS.byteSize();
    /// Unsigned pointer-sized integer arguments in the process attribute API.
    private static final ValueLayout SIZE_T = POINTER == 8 ? JAVA_LONG : JAVA_INT;
    /// Immediate Win32 error storage.
    private static final StructLayout ERRORS = Linker.Option.captureStateLayout();
    /// Offset in the captured state shared by process creation and I/O.
    private static final long LAST_ERROR = ERRORS.byteOffset(MemoryLayout.PathElement.groupElement("GetLastError"));
    /// Cached CreatePipe entry point.
    private static final MethodHandle CREATE_PIPE = bind("CreatePipe",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
    /// Cached SetHandleInformation entry point.
    private static final MethodHandle SET_HANDLE_INFORMATION = bind("SetHandleInformation",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
    /// Cached ReadFile entry point.
    private static final MethodHandle READ_FILE = captured("ReadFile",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
    /// Cached WriteFile entry point.
    private static final MethodHandle WRITE_FILE = captured("WriteFile",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
    /// Cached CloseHandle entry point.
    private static final MethodHandle CLOSE_HANDLE = bind("CloseHandle",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    /// Cached WaitForSingleObject entry point.
    private static final MethodHandle WAIT_FOR_SINGLE_OBJECT = bind("WaitForSingleObject",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
    /// Cached GetExitCodeProcess entry point.
    private static final MethodHandle GET_EXIT_CODE_PROCESS = bind("GetExitCodeProcess",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
    /// Cached TerminateProcess entry point.
    private static final MethodHandle TERMINATE_PROCESS = bind("TerminateProcess",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
    /// Cached CreatePseudoConsole entry point.
    private static final MethodHandle CREATE_PSEUDO_CONSOLE = bind("CreatePseudoConsole",
            FunctionDescriptor.of(JAVA_INT, COORD, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
    /// Cached ResizePseudoConsole entry point.
    private static final MethodHandle RESIZE_PSEUDO_CONSOLE = bind("ResizePseudoConsole",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, COORD));
    /// Cached ClosePseudoConsole entry point.
    private static final MethodHandle CLOSE_PSEUDO_CONSOLE = bind("ClosePseudoConsole",
            FunctionDescriptor.ofVoid(ADDRESS));
    /// Cached InitializeProcThreadAttributeList entry point.
    private static final MethodHandle INITIALIZE_PROC_THREAD_ATTRIBUTE_LIST = bind("InitializeProcThreadAttributeList",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
    /// Cached UpdateProcThreadAttribute entry point.
    private static final MethodHandle UPDATE_PROC_THREAD_ATTRIBUTE = bind("UpdateProcThreadAttribute",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, SIZE_T, ADDRESS, SIZE_T, ADDRESS, ADDRESS));
    /// Cached DeleteProcThreadAttributeList entry point.
    private static final MethodHandle DELETE_PROC_THREAD_ATTRIBUTE_LIST = bind("DeleteProcThreadAttributeList",
            FunctionDescriptor.ofVoid(ADDRESS));
    /// Cached CreateProcessW entry point.
    private static final MethodHandle CREATE_PROCESS_W = captured("CreateProcessW",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS,
                    JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS));

    /// Uses the Win32 calling convention, including x86 stdcall where available.
    private static MethodHandle bind(String symbol, FunctionDescriptor type) {
        return Linker.nativeLinker().downcallHandle(KERNEL.find(symbol).orElseThrow(), type, WindowsABI.options());
    }

    /// Captures the calling thread's error before Java or the runtime can overwrite it.
    private static MethodHandle captured(String symbol, FunctionDescriptor type) {
        var abi = WindowsABI.options();
        var options = Arrays.copyOf(abi, abi.length + 1);
        options[abi.length] = Linker.Option.captureCallState("GetLastError");
        return Linker.nativeLinker().downcallHandle(KERNEL.find(symbol).orElseThrow(), type, options);
    }

    /// All required symbols have been linked if initialization succeeded.
    public static boolean available() {
        return CREATE_PSEUDO_CONSOLE != null && RESIZE_PSEUDO_CONSOLE != null && CLOSE_PSEUDO_CONSOLE != null;
    }

    /// Validates a positive signed COORD and stores it for a by-value call.
    private static MemorySegment size(Arena arena, int columns, int rows) {
        if (columns < 1 || columns > Short.MAX_VALUE || rows < 1 || rows > Short.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid ConPTY dimensions");
        }
        var value = arena.allocate(COORD);
        value.set(JAVA_SHORT, 0, (short) columns);
        value.set(JAVA_SHORT, 2, (short) rows);
        return value;
    }

    /// Converts checked native invocation failures into transport errors.
    private static IOException failure(Throwable cause) {
        if (cause instanceof Error error) throw error;
        if (cause instanceof RuntimeException runtime) throw runtime;
        return cause instanceof IOException io ? io : new IOException(cause);
    }

    /// Closes a successfully created handle.
    private static void release(MemorySegment handle) throws Throwable {
        if (handle.address() != 0) {
            int ignored = (int) CLOSE_HANDLE.invokeExact(handle);
        }
    }

    /// Starts a child and transfers only the host halves of the pipes and the two lifetime handles.
    public static ConPTYTransport spawn(TerminalPTYConfig config) throws IOException {
        try (var arena = Arena.ofConfined()) {
            var pipeIn = arena.allocate(ADDRESS);
            var writer = arena.allocate(ADDRESS);
            var reader = arena.allocate(ADDRESS);
            var pipeOut = arena.allocate(ADDRESS);
            var console = arena.allocate(ADDRESS);
            MemorySegment process = NULL;
            boolean started = false;
            try {
                try {
                    if ((int) CREATE_PIPE.invokeExact(pipeIn, writer, NULL, 0) == 0
                            || (int) CREATE_PIPE.invokeExact(reader, pipeOut, NULL, 0) == 0
                            || (int) SET_HANDLE_INFORMATION.invokeExact(writer.get(ADDRESS, 0), 1, 0) == 0
                            || (int) SET_HANDLE_INFORMATION.invokeExact(reader.get(ADDRESS, 0), 1, 0) == 0) {
                        throw new IOException("Cannot create ConPTY pipes");
                    }
                    var dimensions = size(arena, config.columns(), config.rows());
                    int hr = (int) CREATE_PSEUDO_CONSOLE.invokeExact(dimensions,
                            pipeIn.get(ADDRESS, 0), pipeOut.get(ADDRESS, 0), 0, console);
                    if (hr < 0) throw new IOException("CreatePseudoConsole failed: " + Integer.toHexString(hr));
                } finally {
                    release(pipeIn.get(ADDRESS, 0));
                    release(pipeOut.get(ADDRESS, 0));
                }
                var pc = console.get(ADDRESS, 0);
                process = launch(arena, pc, config);
                var result = new ConPTYTransport(pc, process, reader.get(ADDRESS, 0), writer.get(ADDRESS, 0));
                started = true;
                return result;
            } finally {
                if (!started) {
                    release(writer.get(ADDRESS, 0));
                    var pc = console.get(ADDRESS, 0);
                    if (pc.address() != 0) CLOSE_PSEUDO_CONSOLE.invokeExact(pc);
                    release(reader.get(ADDRESS, 0));
                    release(process);
                }
            }
        } catch (Throwable ex) {
            throw failure(ex);
        }
    }

    /// Quotes arguments with the Windows C runtime's backslash and double-quote rules.
    private static String commandLine(TerminalPTYConfig config) {
        var command = new StringBuilder();
        for (String argument : config.command()) {
            if (!command.isEmpty()) command.append(' ');
            if (!argument.isEmpty() && argument.chars().noneMatch(ch -> ch == ' ' || ch == '\t' || ch == '"')) {
                command.append(argument);
                continue;
            }
            command.append('"');
            int backslashes = 0;
            for (int i = 0; i < argument.length(); i++) {
                char ch = argument.charAt(i);
                if (ch == '\\') {
                    backslashes++;
                } else {
                    command.append("\\".repeat(ch == '"' ? 2 * backslashes + 1 : backslashes)).append(ch);
                    backslashes = 0;
                }
            }
            command.append("\\".repeat(2 * backslashes)).append('"');
        }
        return command.toString();
    }

    /// Attaches the pseudo console to STARTUPINFOEXW and returns the process handle.
    private static MemorySegment launch(Arena arena, MemorySegment pc, TerminalPTYConfig config) throws Throwable {
        var bytes = arena.allocate(SIZE_T);
        int probe = (int) INITIALIZE_PROC_THREAD_ATTRIBUTE_LIST.invokeExact(NULL, 1, 0, bytes);
        long length = POINTER == 8 ? bytes.get(JAVA_LONG, 0) : Integer.toUnsignedLong(bytes.get(JAVA_INT, 0));
        if (probe != 0 || length == 0) throw new IOException("Cannot size process attribute list");
        var attrs = arena.allocate(length, POINTER);
        if ((int) INITIALIZE_PROC_THREAD_ATTRIBUTE_LIST.invokeExact(attrs, 1, 0, bytes) == 0) {
            throw new IOException("Cannot create process attribute list");
        }
        try {
            int ok = POINTER == 8
                    ? (int) UPDATE_PROC_THREAD_ATTRIBUTE.invokeExact(attrs, 0, 0x20016L, pc, 8L, NULL, NULL)
                    : (int) UPDATE_PROC_THREAD_ATTRIBUTE.invokeExact(attrs, 0, 0x20016, pc, 4, NULL, NULL);
            if (ok == 0) throw new IOException("Cannot attach ConPTY to process");
            int base = POINTER == 8 ? 104 : 68;
            var startup = arena.allocate(base + POINTER, POINTER);
            startup.set(JAVA_INT, 0, base + POINTER);
            // STARTF_USESTDHANDLES with zero handles prevents a redirected JVM's pipes leaking into the guest.
            startup.set(JAVA_INT, POINTER == 8 ? 60 : 44, 0x100);
            startup.set(ADDRESS, base, attrs);
            var info = arena.allocate(2L * POINTER + 8, POINTER);
            var env = new StringBuilder();
            config.environment().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                    .forEach(e -> env.append(e.getKey()).append('=').append(e.getValue()).append('\0'));
            var wide = StandardCharsets.UTF_16LE;
            var block = arena.allocateFrom(env.toString(), wide);
            var command = arena.allocateFrom(commandLine(config), wide);
            var cwd = config.workingDirectory() == null ? NULL : arena.allocateFrom(config.workingDirectory().toString(), wide);
            var state = arena.allocate(ERRORS);
            if ((int) CREATE_PROCESS_W.invokeExact(state, NULL, command, NULL, NULL, 0, 0x80400,
                    block, cwd, startup, info) == 0) {
                throw new IOException("CreateProcessW failed: " + state.get(JAVA_INT, LAST_ERROR));
            }
            release(info.get(ADDRESS, POINTER));
            return info.get(ADDRESS, 0);
        } finally {
            DELETE_PROC_THREAD_ATTRIBUTE_LIST.invokeExact(attrs);
        }
    }

    /// Console token, retired on process exit so blocked readers see end of stream.
    private final MemorySegment console;
    /// Child process handle.
    private final MemorySegment process;
    /// Parent end of the output pipe.
    private final MemorySegment reader;
    /// Parent end of the input pipe.
    private final MemorySegment writer;
    /// Serializes console resize and release independently of blocking pipe reads.
    private final Object consoleLock = new Object();
    /// Serializes writes while allowing teardown to detect a blocked writer.
    private final ReentrantLock writeLock = new ReentrantLock();
    /// Only one native reader may use the output handle at a time.
    private final Object readLock = new Object();
    /// Blocks on process completion without periodic polls.
    private final Thread waiter;
    /// Exit status remains available after handle retirement.
    private volatile OptionalInt status = OptionalInt.empty();
    /// Prevents new operations during teardown.
    private volatile boolean closed;
    /// Prevents repeated native console release.
    private boolean retired;
    /// Signals that no more bytes can be read.
    private volatile boolean eof;

    /// Starts the process waiter before exposing the pipes.
    private ConPTYTransport(MemorySegment console, MemorySegment process, MemorySegment reader, MemorySegment writer) {
        this.console = console;
        this.process = process;
        this.reader = reader;
        this.writer = writer;
        waiter = Thread.ofPlatform().daemon().name("Oruto-ConPTY-Wait").start(this::awaitExit);
    }

    /// Closes the console on natural exit so ReadFile can drain the final output and see EOF.
    private void awaitExit() {
        try (var arena = Arena.ofConfined()) {
            if ((int) WAIT_FOR_SINGLE_OBJECT.invokeExact(process, -1) != 0) return;
            var code = arena.allocate(JAVA_INT);
            if ((int) GET_EXIT_CODE_PROCESS.invokeExact(process, code) != 0) {
                status = OptionalInt.of(code.get(JAVA_INT, 0));
            }
            releaseConsole();
        } catch (Throwable ex) {
            throw new IllegalStateException("Cannot observe ConPTY exit", ex);
        }
    }

    /// Exactly one closer owns the native console, even when the child exits during a resize.
    private void releaseConsole() throws Throwable {
        synchronized (consoleLock) {
            if (!retired) {
                retired = true;
                CLOSE_PSEUDO_CONSOLE.invokeExact(console);
            }
        }
    }

    /// Reads available UTF-8 output without waiting for a full buffer.
    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0) return 0;
        synchronized (readLock) {
            if (closed || eof) return -1;
            try (var arena = Arena.ofConfined()) {
                var block = arena.allocate(Math.min(length, 65536));
                int result = receive(block, arena.allocate(JAVA_INT), arena.allocate(ERRORS));
                if (result > 0) MemorySegment.copy(block, 0, MemorySegment.ofArray(buffer), offset, result);
                return result;
            } catch (Throwable ex) {
                throw failure(ex);
            }
        }
    }

    /// Distinguishes an orderly pipe disconnect from an I/O error.
    private int receive(MemorySegment block, MemorySegment count, MemorySegment state) throws Throwable {
        int ok = (int) READ_FILE.invokeExact(state, reader, block, (int) block.byteSize(), count, NULL);
        if (ok == 0 && state.get(JAVA_INT, LAST_ERROR) != 109 && !closed) {
            throw new IOException("ConPTY read failed: " + state.get(JAVA_INT, LAST_ERROR));
        }
        int n = count.get(JAVA_INT, 0);
        if (ok != 0 && n > 0) return n;
        eof = true;
        return -1;
    }

    /// Writes one input frame completely before admitting another writer.
    @Override public void write(byte[] data, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, data.length);
        writeLock.lock();
        try (var arena = Arena.ofConfined()) {
            var block = arena.allocate(Math.min(length, 65536));
            var count = arena.allocate(JAVA_INT);
            var state = arena.allocate(ERRORS);
            while (length > 0) {
                if (closed || status.isPresent()) throw new IOException("ConPTY closed");
                int chunk = Math.min(length, (int) block.byteSize());
                MemorySegment.copy(MemorySegment.ofArray(data), offset, block, 0, chunk);
                int ok = (int) WRITE_FILE.invokeExact(state, writer, block, chunk, count, NULL);
                int n = count.get(JAVA_INT, 0);
                if (ok == 0 || n <= 0) throw new IOException("ConPTY write failed: " + state.get(JAVA_INT, LAST_ERROR));
                length -= n;
                offset += n;
            }
        } catch (Throwable ex) {
            throw failure(ex);
        } finally {
            writeLock.unlock();
        }
    }

    /// Resizes the physical pseudo console while the process remains attached.
    @Override public void resize(int columns, int rows) throws IOException {
        synchronized (consoleLock) {
            if (closed || retired) return;
            try (var arena = Arena.ofConfined()) {
                int hr = (int) RESIZE_PSEUDO_CONSOLE.invokeExact(console, size(arena, columns, rows));
                if (hr < 0) throw new IOException("ResizePseudoConsole failed: " + Integer.toHexString(hr));
            } catch (Throwable ex) {
                throw failure(ex);
            }
        }
    }

    /// Whether the process is still attached.
    @Override public boolean isAlive() { return !closed && status.isEmpty(); }

    /// The process's original Windows exit status, when known.
    @Override public OptionalInt exitCode() { return status; }

    /// Keeps the output pipe readable while ClosePseudoConsole flushes any remaining console output.
    private void drain() {
        synchronized (readLock) {
            try (var arena = Arena.ofConfined()) {
                var block = arena.allocate(65536);
                var count = arena.allocate(JAVA_INT);
                var state = arena.allocate(ERRORS);
                while (!eof && receive(block, count, state) >= 0) {
                    // The caller has abandoned all unread output.
                }
            } catch (Throwable ex) {
                throw new IllegalStateException("Cannot drain ConPTY output", ex);
            }
        }
    }

    /// Teardown must finish before returning native handles to the OS, even after interruption.
    private static void finish(Thread thread) {
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    /// Retires the console before the output pipe or process handle, then stops any surviving child.
    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            boolean canCloseInput = writeLock.tryLock();
            if (canCloseInput) {
                try {
                    release(writer);
                } finally {
                    writeLock.unlock();
                }
            }
            // A caller may have stopped reading. Allow the final console flush to run concurrently.
            @Nullable var sink = eof ? null : Thread.ofPlatform().daemon().name("Oruto-ConPTY-Drain").start(this::drain);
            releaseConsole();
            if ((int) WAIT_FOR_SINGLE_OBJECT.invokeExact(process, 250) == 258) {
                int terminated = (int) TERMINATE_PROCESS.invokeExact(process, 1);
                if (terminated == 0 && (int) WAIT_FOR_SINGLE_OBJECT.invokeExact(process, 250) != 0) {
                    throw new IOException("Cannot terminate ConPTY process");
                }
            }
            finish(waiter);
            if (!canCloseInput) {
                writeLock.lock();
                try {
                    release(writer);
                } finally {
                    writeLock.unlock();
                }
            }
            if (sink != null) finish(sink);
            release(reader);
            release(process);
        } catch (Throwable ex) {
            throw failure(ex);
        }
    }
}
