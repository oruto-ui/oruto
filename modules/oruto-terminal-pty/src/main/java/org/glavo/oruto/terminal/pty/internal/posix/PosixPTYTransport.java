package org.glavo.oruto.terminal.pty.internal.posix;

import org.glavo.oruto.terminal.spi.TerminalPTYConfig;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.locks.LockSupport;

import static java.lang.foreign.ValueLayout.*;

/// POSIX pseudo terminal launched through libc's spawn API. A separate pipe cancels blocked I/O.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class PosixPTYTransport implements TerminalTransport {
    /// Linux libc uses an unsigned long for nfds_t.
    private static final boolean LINUX = System.getProperty("os.name").equals("Linux");
    /// FreeBSD lacks POSIX_SPAWN_SETSID. The system script utility acquires the controlling terminal.
    private static final boolean FREEBSD = System.getProperty("os.name").equals("FreeBSD");
    /// Open the master without changing the JVM's controlling terminal.
    private static final int NO_CTTY = LINUX ? 0x100 : FREEBSD ? 0x8000 : 0x20000;
    /// Atomic close-on-exec where accepted by posix_openpt.
    private static final int CLOEXEC = LINUX ? 0x80000 : FREEBSD ? 0x100000 : 0x1000000;
    /// Nonblocking I/O avoids an uninterruptible write after a partial poll wakeup.
    private static final int NON_BLOCK = LINUX ? 0x800 : 4;
    /// ioctl request with a pointer to four unsigned shorts.
    private static final long TIOCSWINSZ = LINUX ? 0x5414L : 0x80087467L;
    /// Process-wide libc symbols.
    private static final SymbolLookup LIBC = Linker.nativeLinker().defaultLookup();
    /// Thread-local errno captured at each fallible I/O call.
    private static final StructLayout ERRORS = org.glavo.oruto.nativeabi.PosixCalls.errnoLayout();
    /// Offset of the libc error number.
    private static final long ERRNO = org.glavo.oruto.nativeabi.PosixCalls.errnoOffset();
    /// Cached posix_openpt entry point.
    private static final MethodHandle POSIX_OPENPT = captured("posix_openpt",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT));
    /// Cached grantpt entry point.
    private static final MethodHandle GRANTPT = captured("grantpt",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT));
    /// Cached unlockpt entry point.
    private static final MethodHandle UNLOCKPT = captured("unlockpt",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT));
    /// Cached ptsname_r entry point.
    private static final @Nullable MethodHandle PTSNAME_R = optional("ptsname_r",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG));
    /// Cached ptsname entry point.
    private static final MethodHandle PTSNAME = bind("ptsname",
            FunctionDescriptor.of(ADDRESS, JAVA_INT));
    /// Cached ioctl entry point.
    private static final MethodHandle IOCTL = org.glavo.oruto.nativeabi.PosixCalls.bindIoctl(
            LIBC, false, Linker.nativeLinker()::downcallHandle);
    /// Cached fcntl entry point.
    private static final MethodHandle FCNTL = variadic("fcntl",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    /// Cached posix_spawn_file_actions_init entry point.
    private static final MethodHandle ACTIONS_INIT = bind("posix_spawn_file_actions_init",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    /// Cached posix_spawn_file_actions_destroy entry point.
    private static final MethodHandle ACTIONS_DESTROY = bind("posix_spawn_file_actions_destroy",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    /// Cached posix_spawn_file_actions_addopen entry point.
    private static final MethodHandle ACTIONS_ADDOPEN = bind("posix_spawn_file_actions_addopen",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, LINUX ? JAVA_INT : JAVA_SHORT));
    /// Cached posix_spawn_file_actions_adddup2 entry point.
    private static final MethodHandle ACTIONS_ADDDUP2 = bind("posix_spawn_file_actions_adddup2",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT));
    /// Cached posix_spawn_file_actions_addclose entry point.
    private static final MethodHandle ACTIONS_ADDCLOSE = bind("posix_spawn_file_actions_addclose",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
    /// Cached posix_spawn_file_actions_addchdir_np entry point.
    private static final @Nullable MethodHandle ACTIONS_ADDCHDIR_NP = optional("posix_spawn_file_actions_addchdir_np",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
    /// Cached posix_spawnattr_init entry point.
    private static final MethodHandle ATTR_INIT = bind("posix_spawnattr_init",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    /// Cached posix_spawnattr_destroy entry point.
    private static final MethodHandle ATTR_DESTROY = bind("posix_spawnattr_destroy",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    /// Cached posix_spawnattr_setflags entry point.
    private static final MethodHandle ATTR_SETFLAGS = bind("posix_spawnattr_setflags",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_SHORT));
    /// Cached posix_spawnp entry point.
    private static final MethodHandle POSIX_SPAWNP = bind("posix_spawnp",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
    /// Cached read entry point.
    private static final MethodHandle READ = captured("read",
            FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG));
    /// Cached write entry point.
    private static final MethodHandle WRITE = captured("write",
            FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG));
    /// Cached close entry point.
    private static final MethodHandle CLOSE = bind("close",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT));
    /// Cached kill entry point.
    private static final MethodHandle KILL = bind("kill",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT));
    /// Cached waitpid entry point.
    private static final MethodHandle WAITPID = captured("waitpid",
            FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
    /// Cached pipe entry point.
    private static final MethodHandle PIPE = captured("pipe",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    /// Cached poll entry point.
    private static final MethodHandle POLL = org.glavo.oruto.nativeabi.PosixCalls.bindPoll(
            LIBC, true, Linker.nativeLinker()::downcallHandle);
    /// Cached posix_spawn_file_actions_addchdir entry point.
    private static final @Nullable MethodHandle ACTIONS_ADDCHDIR = optional("posix_spawn_file_actions_addchdir",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));

    /// Resolves a required libc symbol.
    private static MethodHandle bind(String name, FunctionDescriptor type) {
        return Linker.nativeLinker().downcallHandle(LIBC.find(name).orElseThrow(), type);
    }

    /// Resolves an API present only in newer libc versions.
    private static @Nullable MethodHandle optional(String name, FunctionDescriptor type) {
        return LIBC.find(name).map(fn -> Linker.nativeLinker().downcallHandle(fn, type)).orElse(null);
    }

    /// Captures errno before it can be changed by Java runtime work.
    private static MethodHandle captured(String name, FunctionDescriptor type) {
        return Linker.nativeLinker().downcallHandle(LIBC.find(name).orElseThrow(), type,
                Linker.Option.captureCallState("errno"));
    }

    /// Marks the third argument as variadic for platforms with a distinct variadic ABI.
    private static MethodHandle variadic(String name, FunctionDescriptor type) {
        return Linker.nativeLinker().downcallHandle(LIBC.find(name).orElseThrow(), type,
                Linker.Option.firstVariadicArg(2));
    }

    /// All required symbols are linked during initialization.
    public static boolean available() {
        return !FREEBSD || Files.isExecutable(Path.of("/usr/bin/script"));
    }

    /// Converts checked downcall failures to transport errors.
    private static IOException failure(Throwable cause) {
        if (cause instanceof Error error) throw error;
        if (cause instanceof RuntimeException runtime) throw runtime;
        return cause instanceof IOException io ? io : new IOException(cause);
    }

    /// Checks the errno value returned directly by POSIX spawn functions.
    private static void check(int code, String operation) throws IOException {
        if (code != 0) throw new IOException(operation + " failed: errno " + code);
    }

    /// Releases an owned file descriptor exactly once, including interrupted closes.
    private static void release(int fd) throws Throwable {
        if (fd >= 0) {
            int ignored = (int) CLOSE.invokeExact(fd);
        }
    }

    /// Prevents the child and later execs from retaining private descriptors.
    private static void privateFd(int fd) throws Throwable {
        if ((int) FCNTL.invokeExact(fd, 2, 1) < 0) throw new IOException("Cannot set FD_CLOEXEC");
    }

    /// Opens a new master, installs initial dimensions and starts a child with all standard streams on the slave.
    public static PosixPTYTransport spawn(TerminalPTYConfig config) throws IOException {
        try (var arena = Arena.ofConfined()) {
            var state = arena.allocate(ERRORS);
            int master = (int) POSIX_OPENPT.invokeExact(state, 2 | NO_CTTY | CLOEXEC);
            if (master < 0 && state.get(JAVA_INT, ERRNO) == 22) {
                master = (int) POSIX_OPENPT.invokeExact(state, 2 | NO_CTTY);
            }
            if (master < 0) throw new IOException("posix_openpt failed: errno " + state.get(JAVA_INT, ERRNO));
            int wake = -1, cancel = -1;
            boolean started = false;
            try {
                privateFd(master);
                if ((int) GRANTPT.invokeExact(state, master) < 0 || (int) UNLOCKPT.invokeExact(state, master) < 0) {
                    throw new IOException("Cannot unlock PTY: errno " + state.get(JAVA_INT, ERRNO));
                }
                var slave = slavePath(master, arena);
                dimensions(master, config.columns(), config.rows(), arena);
                var pipe = arena.allocate(JAVA_INT, 2);
                if ((int) PIPE.invokeExact(state, pipe) < 0) throw new IOException("Cannot create PTY wake pipe");
                wake = pipe.get(JAVA_INT, 0);
                cancel = pipe.get(JAVA_INT, 4);
                privateFd(wake);
                privateFd(cancel);
                int flags = (int) FCNTL.invokeExact(master, 3, 0);
                if (flags < 0 || (int) FCNTL.invokeExact(master, 4, flags | NON_BLOCK) < 0) {
                    throw new IOException("Cannot configure nonblocking PTY");
                }
                int pid = launch(master, slave, config, arena);
                var result = new PosixPTYTransport(master, pid, wake, cancel);
                started = true;
                return result;
            } finally {
                if (!started) {
                    release(master);
                    release(wake);
                    release(cancel);
                }
            }
        } catch (Throwable ex) {
            throw failure(ex);
        }
    }

    /// Copies libc's shared pathname immediately when ptsname_r is unavailable.
    private static synchronized MemorySegment slavePath(int master, Arena arena) throws Throwable {
        if (PTSNAME_R != null) {
            var path = arena.allocate(1024);
            check((int) PTSNAME_R.invokeExact(master, path, path.byteSize()), "ptsname_r");
            return path;
        }
        var path = (MemorySegment) PTSNAME.invokeExact(master);
        if (path.address() == 0) throw new IOException("Cannot resolve PTY slave");
        return arena.allocateFrom(path.reinterpret(1024).getString(0));
    }

    /// Builds a null-terminated array of UTF-8 strings with the same lifetime as the spawn call.
    private static MemorySegment vector(Collection<String> values, Arena arena) {
        var table = arena.allocate(ADDRESS, values.size() + 1L);
        int i = 0;
        for (String value : values) table.setAtIndex(ADDRESS, i++, arena.allocateFrom(value));
        return table;
    }

    /// Sets up process-local actions. No signal disposition, working directory or stdio is changed in the JVM.
    private static int launch(int master, MemorySegment slave, TerminalPTYConfig config, Arena arena) throws Throwable {
        // glibc uses inline structs, Darwin and FreeBSD store opaque pointers.
        var actions = arena.allocate(1024, 16);
        var attrs = arena.allocate(1024, 16);
        check((int) ACTIONS_INIT.invokeExact(actions), "file actions init");
        try {
            check((int) ATTR_INIT.invokeExact(attrs), "spawn attributes init");
            try {
                return run(master, slave, config, arena, actions, attrs);
            } finally {
                int ignored = (int) ATTR_DESTROY.invokeExact(attrs);
            }
        } finally {
            int ignored = (int) ACTIONS_DESTROY.invokeExact(actions);
        }
    }

    /// Starts a new session before opening descriptor zero, then duplicates it onto stdout and stderr.
    private static int run(int master, MemorySegment slave, TerminalPTYConfig config, Arena arena,
                           MemorySegment actions, MemorySegment attrs) throws Throwable {
        var command = new ArrayList<String>();
        // FreeBSD's flag 0x40 disables ASLR. Use SETPGROUP and let script acquire a controlling terminal.
        short flags = (short) (LINUX ? 0x80 : FREEBSD ? 0x02 : 0x0400);
        if (FREEBSD) command.addAll(List.of("/usr/bin/script", "-qw", "/dev/null"));
        command.addAll(config.command());
        check((int) ATTR_SETFLAGS.invokeExact(attrs, flags), "spawn flags");
        check((int) ACTIONS_ADDCLOSE.invokeExact(actions, master), "close master in child");
        if (config.workingDirectory() != null) {
            @Nullable var chdir = ACTIONS_ADDCHDIR_NP == null ? ACTIONS_ADDCHDIR : ACTIONS_ADDCHDIR_NP;
            if (chdir == null) throw new IOException("This libc cannot set a spawn working directory");
            var path = arena.allocateFrom(config.workingDirectory().toString());
            check((int) chdir.invokeExact(actions, path), "spawn chdir");
        }
        // mode_t is 16-bit on Darwin and FreeBSD.
        int opened = LINUX ? (int) ACTIONS_ADDOPEN.invokeExact(actions, 0, slave, 2, 0)
                : (int) ACTIONS_ADDOPEN.invokeExact(actions, 0, slave, 2, (short) 0);
        check(opened, "open slave");
        check((int) ACTIONS_ADDDUP2.invokeExact(actions, 0, 1), "dup stdout");
        check((int) ACTIONS_ADDDUP2.invokeExact(actions, 0, 2), "dup stderr");
        var env = new ArrayList<String>();
        config.environment().forEach((key, value) -> env.add(key + "=" + value));
        var argv = vector(command, arena);
        var envp = vector(env, arena);
        var pid = arena.allocate(JAVA_INT);
        check((int) POSIX_SPAWNP.invokeExact(pid, argv.get(ADDRESS, 0), actions, attrs, argv, envp), "posix_spawnp");
        return pid.get(JAVA_INT, 0);
    }

    /// Sends unsigned row and column counts in the kernel's winsize order.
    private static void dimensions(int fd, int columns, int rows, Arena arena) throws Throwable {
        if (columns < 1 || columns > 65535 || rows < 1 || rows > 65535) {
            throw new IllegalArgumentException("Invalid PTY dimensions");
        }
        var value = arena.allocate(JAVA_SHORT, 4);
        value.set(JAVA_SHORT, 0, (short) rows);
        value.set(JAVA_SHORT, 2, (short) columns);
        if ((int) IOCTL.invokeExact(fd, TIOCSWINSZ, value) < 0) throw new IOException("TIOCSWINSZ failed");
    }

    /// File descriptor shared by the read and write sides.
    private final int master;
    /// Session leader, or script process group leader on FreeBSD.
    private final int pid;
    /// Read end used to interrupt poll without racing descriptor reuse.
    private final int wake;
    /// Closing this end wakes all blocked polls at once.
    private final int cancel;
    /// Serializes reads until the native descriptor is no longer in use.
    private final Object readLock = new Object();
    /// Serializes writes independently of reads.
    private final Object writeLock = new Object();
    /// Prevents new work during shutdown.
    private volatile boolean closed;
    /// Reaping is serialized with child signalling to avoid races with PID reuse.
    private OptionalInt status = OptionalInt.empty();

    /// Owns the parent descriptors and child.
    private PosixPTYTransport(int master, int pid, int wake, int cancel) {
        this.master = master;
        this.pid = pid;
        this.wake = wake;
        this.cancel = cancel;
    }

    /// Blocks until the master or cancellation pipe becomes readable, or the master accepts output.
    private boolean ready(MemorySegment fds, MemorySegment state, boolean writing) throws Throwable {
        fds.set(JAVA_INT, 0, master);
        fds.set(JAVA_SHORT, 4, (short) (writing ? 4 : 1));
        fds.set(JAVA_INT, 8, wake);
        fds.set(JAVA_SHORT, 12, (short) 1);
        while (!closed) {
            int result = LINUX ? (int) POLL.invokeExact(state, fds, 2L, -1) : (int) POLL.invokeExact(state, fds, 2, -1);
            if (result >= 0) return !closed && fds.get(JAVA_SHORT, 14) == 0;
            if (state.get(JAVA_INT, ERRNO) != 4) throw new IOException("PTY poll failed: " + state.get(JAVA_INT, ERRNO));
        }
        return false;
    }

    /// Interrupted calls and transient lack of data can be retried after another readiness event.
    private static boolean retry(int error) {
        return error == 4 || error == (LINUX ? 11 : 35);
    }

    /// Reads one available output block. Linux reports EIO on a disconnected slave.
    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0) return 0;
        synchronized (readLock) {
            try (var arena = Arena.ofConfined()) {
                var state = arena.allocate(ERRORS);
                var fds = arena.allocate(16, 4);
                var block = arena.allocate(Math.min(length, 65536));
                while (ready(fds, state, false)) {
                    long n = (long) READ.invokeExact(state, master, block, block.byteSize());
                    if (n > 0) {
                        MemorySegment.copy(block, 0, MemorySegment.ofArray(buffer), offset, n);
                        return (int) n;
                    }
                    int error = state.get(JAVA_INT, ERRNO);
                    if (n == 0 || LINUX && error == 5) return -1;
                    if (!retry(error)) throw new IOException("PTY read failed: errno " + error);
                }
                return -1;
            } catch (Throwable ex) {
                throw failure(ex);
            }
        }
    }

    /// Sends an entire frame without interleaving concurrently written input.
    @Override public void write(byte[] data, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, data.length);
        synchronized (writeLock) {
            try (var arena = Arena.ofConfined()) {
                var state = arena.allocate(ERRORS);
                var fds = arena.allocate(16, 4);
                var block = arena.allocate(Math.min(length, 65536));
                while (length > 0) {
                    if (!ready(fds, state, true)) throw new IOException("PTY closed");
                    long count = Math.min(length, block.byteSize());
                    MemorySegment.copy(MemorySegment.ofArray(data), offset, block, 0, count);
                    long n = (long) WRITE.invokeExact(state, master, block, count);
                    if (n <= 0) {
                        int error = state.get(JAVA_INT, ERRNO);
                        if (n < 0 && retry(error)) continue;
                        throw new IOException("PTY write failed: errno " + error);
                    }
                    length -= (int) n;
                    offset += (int) n;
                }
            } catch (Throwable ex) {
                throw failure(ex);
            }
        }
    }

    /// Changes the window size and notifies the foreground process group.
    @Override public synchronized void resize(int columns, int rows) throws IOException {
        if (closed || status.isPresent()) return;
        try (var arena = Arena.ofConfined()) {
            dimensions(master, columns, rows, arena);
            if (FREEBSD) signal(pid, 28); // Forward SIGWINCH to the script relay.
        } catch (Throwable ex) {
            throw failure(ex);
        }
    }

    /// Reaps the child at most once and translates fatal signals into conventional shell exit codes.
    private boolean reap(boolean block) throws Throwable {
        if (status.isPresent()) return true;
        try (var arena = Arena.ofConfined()) {
            var word = arena.allocate(JAVA_INT);
            var state = arena.allocate(ERRORS);
            while (true) {
                int result = (int) WAITPID.invokeExact(state, pid, word, block ? 0 : 1);
                if (result == 0) return false;
                if (result == pid) {
                    int value = word.get(JAVA_INT, 0);
                    int signal = value & 127;
                    status = OptionalInt.of(signal == 0 ? (value >> 8) & 255 : 128 + signal);
                    return true;
                }
                int error = state.get(JAVA_INT, ERRNO);
                if (error == 10) {
                    // ECHILD means another process owner already reaped it. Never signal a recycled PID.
                    status = OptionalInt.of(1);
                    return true;
                }
                if (error != 4) throw new IOException("waitpid failed: errno " + error);
            }
        }
    }

    /// Checks child liveness without blocking the UI.
    @Override public synchronized boolean isAlive() {
        return !closed && exitCode().isEmpty();
    }

    /// Reports a completed process's cached status.
    @Override public synchronized OptionalInt exitCode() {
        try {
            reap(false);
            return status;
        } catch (Throwable ex) {
            throw new IllegalStateException("Cannot observe PTY process", ex);
        }
    }

    /// A signal can race natural process exit. The subsequent wait decides completion.
    private static void signal(int target, int number) throws Throwable {
        int ignored = (int) KILL.invokeExact(target, number);
    }

    /// Interrupts blocked I/O, disconnects the terminal and waits for the process to be reaped.
    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            release(cancel);
            synchronized (readLock) {
                synchronized (writeLock) {
                    release(wake);
                    release(master);
                }
            }
            if (reap(false)) return;
            signal(-pid, 1);
            signal(pid, 15);
            long deadline = System.nanoTime() + 250_000_000L;
            while (System.nanoTime() < deadline) {
                if (reap(false)) return;
                LockSupport.parkNanos(5_000_000L);
            }
            signal(pid, 9);
            reap(true);
        } catch (Throwable ex) {
            throw failure(ex);
        }
    }
}
