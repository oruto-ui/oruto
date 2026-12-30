package org.glavo.oruto.terminal.pty.tests;

import org.glavo.oruto.terminal.TerminalSession;
import org.glavo.oruto.terminal.pty.NativeTerminalPTYProvider;
import org.glavo.oruto.terminal.spi.TerminalPTYConfig;
import org.glavo.oruto.terminal.spi.TerminalPTYProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.ServiceLoader;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Uses real operating-system consoles and the session's background parser.
@NotNullByDefault
@Timeout(15)
final class NativeTerminalPTYTest {
    /// Platform-specific test commands.
    private static final String OS = System.getProperty("os.name");
    /// Selects the Windows command interpreter.
    private static final boolean WINDOWS = OS.startsWith("Windows");
    /// Interactive shell with no per-user startup commands.
    private static final @Unmodifiable List<String> SHELL = WINDOWS ? List.of("cmd.exe", "/d") : List.of("/bin/sh");

    /// The named module advertises itself even on systems without pseudo terminal support.
    @Test void discovery() {
        var provider = ServiceLoader.load(TerminalPTYProvider.class).stream()
                .filter(service -> service.type() == NativeTerminalPTYProvider.class)
                .findFirst().orElseThrow().get();
        assertEquals("native-pty", provider.id());
        assertEquals(100, provider.priority());
        if (WINDOWS && Double.parseDouble(System.getProperty("os.version")) < 10) {
            assertFalse(provider.isAvailable());
        } else if (WINDOWS || OS.equals("Linux") || OS.equals("Mac OS X") || OS.equals("FreeBSD")) {
            assertTrue(provider.isAvailable());
        }
    }

    /// Avoids fixed sleeps when the parser is waiting for a native read to complete.
    private static void await(BooleanSupplier ready, TerminalSession session) throws InterruptedException {
        long end = System.nanoTime() + 6_000_000_000L;
        while (!ready.getAsBoolean() && System.nanoTime() < end) Thread.sleep(10);
        assertTrue(ready.getAsBoolean(), () -> "Unexpected PTY state: " + session.snapshot().text());
    }

    /// The last screen and exit status survive EOF and explicit repeated close.
    @Test void roundTrip() throws Exception {
        assumeTrue(new NativeTerminalPTYProvider().isAvailable());
        var command = WINDOWS ? List.of("cmd.exe", "/d", "/c", "echo", "ORUTO_PTY_OK")
                : List.of("/bin/sh", "-c", "printf 'ORUTO_PTY_OK\\n'; stty size");
        var config = new TerminalPTYConfig(command, null, Map.of(), 100, 35, true);
        var session = TerminalSession.spawnPTY(config);
        try (session) {
            await(() -> session.transport().exitCode().isPresent() && session.snapshot().text().contains("ORUTO_PTY_OK"),
                    session);
            if (!WINDOWS) await(() -> session.snapshot().text().contains("35 100"), session);
        }
        assertEquals(OptionalInt.of(0), session.transport().exitCode());
        assertEquals(OptionalInt.of(0), session.exitCode().peek());
        assertTimeoutPreemptively(Duration.ofSeconds(2), session::close);
    }

    /// Live resize is observable by the foreground command and environment values survive spaces.
    @Test void interactiveInput() throws Exception {
        assumeTrue(new NativeTerminalPTYProvider().isAvailable());
        var config = new TerminalPTYConfig(SHELL, null, Map.of("ORUTO_TEST", "terminal value"), 80, 24, true);
        try (var session = TerminalSession.spawnPTY(config)) {
            session.resize(100, 35);
            session.sendInput(WINDOWS ? "echo RESULT-%ORUTO_TEST%\r" : "echo RESULT-\"$ORUTO_TEST\"; stty size\r");
            await(() -> session.snapshot().text().contains("RESULT-terminal value"), session);
            if (!WINDOWS) await(() -> session.snapshot().text().contains("35 100"), session);
            session.sendInput("exit 0\r");
            await(() -> session.transport().exitCode().isPresent(), session);
            assertEquals(OptionalInt.of(0), session.transport().exitCode());
        }
    }

    /// Closing a running, idle shell must unblock the terminal reader and reap the child.
    @Test void interrupt() throws Exception {
        assumeTrue(new NativeTerminalPTYProvider().isAvailable());
        var session = TerminalSession.spawnPTY(new TerminalPTYConfig(SHELL));
        assertTrue(session.transport().isAlive());
        assertTimeoutPreemptively(Duration.ofSeconds(2), session::close);
        assertFalse(session.transport().isAlive());
        assertTrue(session.transport().exitCode().isPresent());
    }

    /// A failed executable cannot leave a live pseudo console or process behind.
    @Test void missingExecutable() {
        var provider = new NativeTerminalPTYProvider();
        assumeTrue(provider.isAvailable() && !OS.equals("FreeBSD"));
        var config = new TerminalPTYConfig(List.of("oruto-nonexistent-pty-executable-09a5d8"));
        assertThrows(IOException.class, () -> provider.spawn(config));
    }
}
