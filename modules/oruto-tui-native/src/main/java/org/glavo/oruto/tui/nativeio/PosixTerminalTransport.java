package org.glavo.oruto.tui.nativeio;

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
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure Java 25 FFM POSIX termios transport using {@code poll()} and a self-pipe for zero-spin wakeups.
@NotNullByDefault
final class PosixTerminalTransport implements TerminalTransport {
    /// Standard POSIX file descriptors.
    private static final int STDIN_FD = 0;
    private static final int STDOUT_FD = 1;
    /// `poll()` readable flag.
    private static final short POLLIN = 0x0001;
    /// `tcsetattr()` immediate apply flag.
    private static final int TCSANOW = 0;

    /// True on Linux hosts where `nfds_t` is 64-bit `unsigned long`.
    private static final boolean LINUX = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).startsWith("linux");
    /// Downcall handles bound once against the default C library lookup.
    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup LIBC = LINKER.defaultLookup();
    private static final MethodHandle ISATTY = bind("isatty",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
    private static final MethodHandle TCGETATTR = bind("tcgetattr",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle TCSETATTR = bind("tcsetattr",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle IOCTL = bind("ioctl",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
            Linker.Option.firstVariadicArg(2));
    private static final MethodHandle PIPE = bind("pipe",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    private static final MethodHandle POLL = bind("poll",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
                    LINUX ? ValueLayout.JAVA_LONG : ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
    private static final MethodHandle READ = bind("read",
            FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
    private static final MethodHandle WRITE = bind("write",
            FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
    private static final MethodHandle CLOSE = bind("close",
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));

    /// Platform-specific `termios` layout flag.
    private final boolean macos;
    /// Wakeup self-pipe read descriptor.
    private final int wakeReadFd;
    /// Wakeup self-pipe write descriptor.
    private final int wakeWriteFd;
    /// Detected color fidelity.
    private final TerminalColorProfile colorProfile;
    /// Shared native scratch arena owned by this transport.
    private final Arena arena = Arena.ofShared();
    /// Saved original `termios` struct restored on exit.
    private final MemorySegment savedTermios;
    /// Mutable working copy of `termios`.
    private final MemorySegment rawTermios;
    /// Preallocated 8-byte `struct winsize` buffer.
    private final MemorySegment winsize;
    /// Preallocated two-entry `struct pollfd[2]` array.
    private final MemorySegment pollFds;
    /// Preallocated 1-byte wakeup token.
    private final MemorySegment wakeByte;
    /// Preallocated I/O scratch buffer.
    private final MemorySegment ioBuffer;
    /// Last observed viewport size.
    private volatile TerminalSize lastSize;
    /// Optional resize callback.
    private volatile @Nullable Consumer<TerminalSize> resizeListener;
    /// Tracks raw mode state idempotently.
    private final AtomicBoolean rawMode = new AtomicBoolean();
    /// Tracks close idempotency.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// Creates a POSIX termios transport with the given wakeup pipe.
    private PosixTerminalTransport(boolean macos, int wakeReadFd, int wakeWriteFd) throws IOException {
        this.macos = macos;
        this.wakeReadFd = wakeReadFd;
        this.wakeWriteFd = wakeWriteFd;
        this.colorProfile = TerminalColorProfile.detectFromEnvironment();
        int termiosSize = macos ? 72 : 60;
        this.savedTermios = arena.allocate(termiosSize);
        this.rawTermios = arena.allocate(termiosSize);
        this.winsize = arena.allocate(8);
        this.pollFds = arena.allocate(16); // two struct pollfd (8 bytes each)
        this.pollFds.set(ValueLayout.JAVA_INT_UNALIGNED, 0, STDIN_FD);
        this.pollFds.set(ValueLayout.JAVA_SHORT_UNALIGNED, 4, POLLIN);
        this.pollFds.set(ValueLayout.JAVA_INT_UNALIGNED, 8, wakeReadFd);
        this.pollFds.set(ValueLayout.JAVA_SHORT_UNALIGNED, 12, POLLIN);
        this.wakeByte = arena.allocate(1);
        this.wakeByte.set(ValueLayout.JAVA_BYTE, 0, (byte) 1);
        this.ioBuffer = arena.allocate(4096);
        try {
            if (((int) TCGETATTR.invokeExact(STDIN_FD, savedTermios)) != 0) {
                throw new IOException("tcgetattr(stdin) failed");
            }
        } catch (IOException ex) {
            closePipeAndArena();
            throw ex;
        } catch (Throwable ex) {
            closePipeAndArena();
            throw new IOException("Failed to read termios", ex);
        }
        this.lastSize = querySize();
    }

    /// Probes whether stdin and stdout refer to an interactive TTY.
    static boolean isInteractive(boolean macos) {
        try {
            return ((int) ISATTY.invokeExact(STDIN_FD)) != 0 && ((int) ISATTY.invokeExact(STDOUT_FD)) != 0;
        } catch (Throwable ex) {
            return false;
        }
    }

    /// Opens the active POSIX TTY session.
    static PosixTerminalTransport open(boolean macos) throws IOException {
        try (var scratch = Arena.ofConfined()) {
            MemorySegment fds = scratch.allocate(ValueLayout.JAVA_INT, 2);
            if (((int) PIPE.invokeExact(fds)) != 0) {
                throw new IOException("pipe() failed");
            }
            int readFd = fds.getAtIndex(ValueLayout.JAVA_INT, 0);
            int writeFd = fds.getAtIndex(ValueLayout.JAVA_INT, 1);
            return new PosixTerminalTransport(macos, readFd, writeFd);
        } catch (IOException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IOException("Failed to open POSIX TTY transport", ex);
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
        MemorySegment.copy(savedTermios, 0, rawTermios, 0, savedTermios.byteSize());
        if (macos) {
            long iflag = rawTermios.get(ValueLayout.JAVA_LONG_UNALIGNED, 0);
            long oflag = rawTermios.get(ValueLayout.JAVA_LONG_UNALIGNED, 8);
            long cflag = rawTermios.get(ValueLayout.JAVA_LONG_UNALIGNED, 16);
            long lflag = rawTermios.get(ValueLayout.JAVA_LONG_UNALIGNED, 24);
            iflag &= ~(0x0002L | 0x0100L | 0x0010L | 0x0020L | 0x0200L);
            oflag &= ~0x0001L;
            cflag |= 0x0300L;
            lflag &= ~(0x0008L | 0x0100L | 0x0400L | 0x0080L);
            rawTermios.set(ValueLayout.JAVA_LONG_UNALIGNED, 0, iflag);
            rawTermios.set(ValueLayout.JAVA_LONG_UNALIGNED, 8, oflag);
            rawTermios.set(ValueLayout.JAVA_LONG_UNALIGNED, 16, cflag);
            rawTermios.set(ValueLayout.JAVA_LONG_UNALIGNED, 24, lflag);
            rawTermios.set(ValueLayout.JAVA_BYTE, 32 + 16, (byte) 1); // VMIN
            rawTermios.set(ValueLayout.JAVA_BYTE, 32 + 17, (byte) 0); // VTIME
        } else {
            int iflag = rawTermios.get(ValueLayout.JAVA_INT_UNALIGNED, 0);
            int oflag = rawTermios.get(ValueLayout.JAVA_INT_UNALIGNED, 4);
            int cflag = rawTermios.get(ValueLayout.JAVA_INT_UNALIGNED, 8);
            int lflag = rawTermios.get(ValueLayout.JAVA_INT_UNALIGNED, 12);
            iflag &= ~(0x0002 | 0x0100 | 0x0010 | 0x0020 | 0x0400);
            oflag &= ~0x0001;
            cflag |= 0x0030;
            lflag &= ~(0x0008 | 0x0002 | 0x8000 | 0x0001);
            rawTermios.set(ValueLayout.JAVA_INT_UNALIGNED, 0, iflag);
            rawTermios.set(ValueLayout.JAVA_INT_UNALIGNED, 4, oflag);
            rawTermios.set(ValueLayout.JAVA_INT_UNALIGNED, 8, cflag);
            rawTermios.set(ValueLayout.JAVA_INT_UNALIGNED, 12, lflag);
            rawTermios.set(ValueLayout.JAVA_BYTE, 17 + 6, (byte) 1); // VMIN
            rawTermios.set(ValueLayout.JAVA_BYTE, 17 + 5, (byte) 0); // VTIME
        }
        try {
            if (((int) TCSETATTR.invokeExact(STDIN_FD, TCSANOW, rawTermios)) != 0) {
                throw new IOException("tcsetattr(raw) failed");
            }
        } catch (IOException ex) {
            rawMode.set(false);
            throw ex;
        } catch (Throwable ex) {
            rawMode.set(false);
            throw new IOException("Failed to enter POSIX raw mode", ex);
        }
    }

    @Override
    public void exitRawMode() {
        if (!rawMode.compareAndSet(true, false)) return;
        try {
            int ignored = (int) TCSETATTR.invokeExact(STDIN_FD, TCSANOW, savedTermios);
        } catch (Throwable ignored) {
            // Best-effort restore during teardown.
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int length, int timeoutMillis) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0 || closed.get()) return 0;
        try {
            pollFds.set(ValueLayout.JAVA_SHORT_UNALIGNED, 6, (short) 0);
            pollFds.set(ValueLayout.JAVA_SHORT_UNALIGNED, 14, (short) 0);
            int ready = LINUX
                    ? (int) POLL.invokeExact(pollFds, 2L, timeoutMillis)
                    : (int) POLL.invokeExact(pollFds, 2, timeoutMillis);
            checkResize();
            if (ready <= 0) {
                return 0;
            }
            short wakeEvents = pollFds.get(ValueLayout.JAVA_SHORT_UNALIGNED, 14);
            if ((wakeEvents & POLLIN) != 0) {
                long drained = (long) READ.invokeExact(wakeReadFd, ioBuffer, ioBuffer.byteSize());
                if (drained < 0) return 0;
            }
            short stdinEvents = pollFds.get(ValueLayout.JAVA_SHORT_UNALIGNED, 6);
            if ((stdinEvents & POLLIN) == 0) {
                return 0;
            }
            long chunk = Math.min(length, ioBuffer.byteSize());
            long n = (long) READ.invokeExact(STDIN_FD, ioBuffer, chunk);
            if (n <= 0) {
                return -1;
            }
            MemorySegment.copy(ioBuffer, ValueLayout.JAVA_BYTE, 0, buffer, offset, (int) n);
            return (int) n;
        } catch (Throwable ex) {
            throw new IOException("POSIX terminal read failed", ex);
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
                long written = (long) WRITE.invokeExact(STDOUT_FD, ioBuffer, (long) chunk);
                if (written <= 0) {
                    throw new IOException("write(stdout) failed");
                }
                pos += (int) written;
                remaining -= (int) written;
            }
        } catch (IOException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IOException("POSIX terminal write failed", ex);
        }
    }

    @Override
    public void wakeup() {
        if (closed.get()) return;
        try {
            long ignored = (long) WRITE.invokeExact(wakeWriteFd, wakeByte, 1L);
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
        closePipeAndArena();
    }

    /// Queries terminal grid dimensions via `ioctl(STDOUT_FILENO, TIOCGWINSZ, ...)`.
    private TerminalSize querySize() {
        if (closed.get()) return lastSize;
        long request = macos ? 0x40087468L : 0x5413L;
        try {
            if (((int) IOCTL.invokeExact(STDOUT_FD, request, winsize)) == 0) {
                int rows = winsize.get(ValueLayout.JAVA_SHORT_UNALIGNED, 0) & 0xFFFF;
                int cols = winsize.get(ValueLayout.JAVA_SHORT_UNALIGNED, 2) & 0xFFFF;
                if (cols > 0 && rows > 0) {
                    return new TerminalSize(cols, rows);
                }
            }
        } catch (Throwable ignored) {
            // Retain previous size if ioctl fails.
        }
        return lastSize == null ? new TerminalSize(80, 24) : lastSize;
    }

    /// Fires {@link #resizeListener} when dimensions change.
    private void checkResize() {
        TerminalSize current = querySize();
        if (!current.equals(lastSize)) {
            lastSize = current;
            @Nullable var listener = resizeListener;
            if (listener != null) listener.accept(current);
        }
    }

    /// Closes wakeup pipe descriptors and releases the shared native arena.
    private void closePipeAndArena() {
        try {
            int ignoredR = (int) CLOSE.invokeExact(wakeReadFd);
            int ignoredW = (int) CLOSE.invokeExact(wakeWriteFd);
        } catch (Throwable ignored) {
            // Best-effort cleanup.
        }
        if (arena.scope().isAlive()) {
            arena.close();
        }
    }

    /// Resolves and binds one libc entry point once.
    private static MethodHandle bind(String name, FunctionDescriptor descriptor, Linker.Option... options) {
        MemorySegment addr = LIBC.find(name)
                .orElseThrow(() -> new UnsatisfiedLinkError("Missing libc symbol: " + name));
        return LINKER.downcallHandle(addr, descriptor, options);
    }
}
