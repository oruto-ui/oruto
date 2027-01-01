package org.glavo.oruto.nativeabi;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Shared POSIX ABI descriptors and downcall binders for {@code ioctl}, {@code poll}, and {@code errno}
/// capture state.
///
/// This helper performs no restricted FFM calls; callers supply a {@link DowncallBinder} so
/// {@code org.glavo.oruto.nativeabi} requires no {@code --enable-native-access} grant.
@NotNullByDefault
public final class PosixCalls {
    /// Caller-supplied restricted downcall binder matching
    /// {@link Linker#downcallHandle(MemorySegment, FunctionDescriptor, Linker.Option...)}.
    @FunctionalInterface
    public interface DowncallBinder {
        /// Binds {@code symbol} with {@code descriptor} and {@code options}.
        MethodHandle bind(MemorySegment symbol, FunctionDescriptor descriptor, Linker.Option... options);
    }
    /// Whether the active runtime is Linux (determines {@code nfds_t} width in {@code poll}).
    private static final boolean LINUX = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("linux");

    /// Whether the active runtime is BSD (including FreeBSD/OpenBSD/NetBSD).
    private static final boolean BSD = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("bsd");

    /// Cached capture-state layout exposing {@code errno}.
    private static final StructLayout ERRNO_LAYOUT = Linker.Option.captureStateLayout();

    /// Byte offset of {@code errno} within {@link #ERRNO_LAYOUT}.
    private static final long ERRNO_OFFSET =
            ERRNO_LAYOUT.byteOffset(MemoryLayout.PathElement.groupElement("errno"));

    /// Shared {@code ioctl(int fd, unsigned long request, void* arg)} descriptor.
    private static final FunctionDescriptor IOCTL_DESC =
            FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG, ADDRESS);

    /// Shared {@code ioctl} linker option marking the third argument as variadic (required on ARM64 macOS).
    public static final Linker.Option IOCTL_VARIADIC_OPTION = Linker.Option.firstVariadicArg(2);

    /// Static helpers only.
    private PosixCalls() {}

    /// Returns whether the host OS is Linux.
    public static boolean isLinux() {
        return LINUX;
    }

    /// Returns whether the host OS is BSD.
    public static boolean isBsd() {
        return BSD;
    }

    /// Returns the shared {@code captureCallState("errno")} struct layout.
    public static StructLayout errnoLayout() {
        return ERRNO_LAYOUT;
    }

    /// Returns the byte offset of {@code errno} inside {@link #errnoLayout()}.
    public static long errnoOffset() {
        return ERRNO_OFFSET;
    }

    /// Reads the captured {@code errno} value from {@code captureState}.
    public static int readErrno(MemorySegment captureState) {
        return captureState.get(JAVA_INT, ERRNO_OFFSET);
    }

    /// Returns the {@code ioctl(int, unsigned long, void*)} function descriptor.
    public static FunctionDescriptor ioctlDescriptor() {
        return IOCTL_DESC;
    }

    /// Returns the {@code poll(struct pollfd*, nfds_t, int)} descriptor for the current OS.
    public static FunctionDescriptor pollDescriptor() {
        return pollDescriptor(LINUX);
    }

    /// Returns the {@code poll(struct pollfd*, nfds_t, int)} descriptor for Linux ({@code long nfds_t})
    /// or macOS/BSD ({@code int nfds_t}).
    public static FunctionDescriptor pollDescriptor(boolean linux) {
        return FunctionDescriptor.of(JAVA_INT, ADDRESS, linux ? JAVA_LONG : JAVA_INT, JAVA_INT);
    }

    /// Binds {@code ioctl} from {@code libc} with {@link #IOCTL_VARIADIC_OPTION} and optional {@code errno} capture.
    public static MethodHandle bindIoctl(SymbolLookup libc, boolean captureErrno, DowncallBinder binder) {
        Objects.requireNonNull(libc, "libc");
        Objects.requireNonNull(binder, "binder");
        var symbol = libc.find("ioctl").orElseThrow(() -> new UnsatisfiedLinkError("ioctl"));
        if (captureErrno) {
            return binder.bind(symbol, IOCTL_DESC,
                    IOCTL_VARIADIC_OPTION, Linker.Option.captureCallState("errno"));
        }
        return binder.bind(symbol, IOCTL_DESC, IOCTL_VARIADIC_OPTION);
    }

    /// Binds {@code poll} from {@code libc} with OS-accurate {@code nfds_t} and optional {@code errno} capture.
    public static MethodHandle bindPoll(SymbolLookup libc, boolean captureErrno, DowncallBinder binder) {
        Objects.requireNonNull(libc, "libc");
        Objects.requireNonNull(binder, "binder");
        var symbol = libc.find("poll").orElseThrow(() -> new UnsatisfiedLinkError("poll"));
        var desc = pollDescriptor();
        if (captureErrno) {
            return binder.bind(symbol, desc, Linker.Option.captureCallState("errno"));
        }
        return binder.bind(symbol, desc);
    }
}
