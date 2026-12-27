package org.glavo.oruto.tui.nativeio;

import org.glavo.oruto.win32.abi.WindowsAbi;
import org.glavo.oruto.tui.spi.TerminalTransport;
import org.glavo.oruto.tui.spi.TerminalTransportProvider;
import java.io.IOException;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

/// Service provider supplying a native Windows Console or POSIX termios {@link TerminalTransport}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class NativeTerminalTransportProvider implements TerminalTransportProvider {
    /// Whether the host runs Windows.
    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).startsWith("win");
    /// Whether the host runs macOS.
    private static final boolean MACOS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).contains("mac");

    /// Public no-arg constructor required for {@link java.util.ServiceLoader} and AOT discovery.
    public NativeTerminalTransportProvider() {}

    /// Selects the system console driver explicitly.
    @Override public String id() { return "native"; }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public boolean isSupported() {
        try {
            return WINDOWS ? WindowsAbi.isSupported() && Win32TerminalTransport.isInteractive() : PosixTerminalTransport.isInteractive(MACOS);
        } catch (UnsatisfiedLinkError | RuntimeException ex) {
            return false;
        }
    }

    @Override
    public TerminalTransport open() throws IOException {
        if (WINDOWS && !WindowsAbi.isSupported()) throw new IOException("Windows stdcall is unavailable");
        return WINDOWS ? Win32TerminalTransport.open() : PosixTerminalTransport.open(MACOS);
    }
}
