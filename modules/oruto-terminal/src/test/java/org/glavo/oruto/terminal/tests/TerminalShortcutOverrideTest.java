package org.glavo.oruto.terminal.tests;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.terminal.TerminalSession;
import org.glavo.oruto.terminal.TerminalWidget;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link TerminalWidget} preempts window accelerators for shell control chords (`Ctrl+C`, `Ctrl+Z`, etc.).
@NotNullByDefault
final class TerminalShortcutOverrideTest {
    /// Captures written bytes without spawning a reader thread.
    @NotNullByDefault
    private static final class RecordingTransport implements TerminalTransport {
        /// Bytes forwarded to the guest PTY.
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        /// Whether close was called.
        volatile boolean closed;

        @Override public int read(byte[] buffer, int offset, int length) { return -1; }

        @Override public void write(byte[] data, int offset, int length) {
            synchronized (written) {
                written.write(data, offset, length);
            }
        }

        @Override public void resize(int columns, int rows) {}
        @Override public boolean isAlive() { return !closed; }
        @Override public OptionalInt exitCode() { return closed ? OptionalInt.of(0) : OptionalInt.empty(); }
        @Override public boolean startPush(Consumer<byte[]> output, Runnable eof) { return true; }
        @Override public void close() { closed = true; }

        /// Returns all captured bytes as a copy.
        byte[] bytes() {
            synchronized (written) {
                return written.toByteArray();
            }
        }
    }

    /// Focused TerminalWidget intercepts Ctrl+C and Ctrl+Z ahead of window accelerators and sends control bytes.
    @Test void terminalPreemptsGlobalCopyAndUndo() throws IOException {
        var copyHits = new AtomicInteger();
        var undoHits = new AtomicInteger();
        var transport = new RecordingTransport();
        try (var session = new TerminalSession(transport, 80, 24, 100);
             var ui = new UIRuntime()) {
            var terminal = TerminalWidget.of(session);
            var root = BoxWidget.create().child(terminal);
            root.fixedSize(400, 300);
            root.accelerator(KeyboardAccelerator.primary(PhysicalKey.C), () -> true, copyHits::incrementAndGet);
            root.accelerator(KeyboardAccelerator.primary(PhysicalKey.Z), () -> true, undoHits::incrementAndGet);

            var env = Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL);
            ui.configureViewport(new Size(400, 300), 1f, Color.BLACK);
            ui.mount(new EnvironmentProvider(env, root));
            ui.commitFrame(0L);

            ui.focusManager().requestFocus(new FocusTarget(terminal, null), false);

            ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.C, null, null, false, null, KeyEvent.CTRL, 0L));
            ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.Z, null, null, false, null, KeyEvent.CTRL, 0L));

            assertEquals(0, copyHits.get(), "Window Ctrl+C accelerator must not steal terminal interrupt");
            assertEquals(0, undoHits.get(), "Window Ctrl+Z accelerator must not steal terminal suspend");
            assertArrayEquals(new byte[]{0x03, 0x1A}, transport.bytes());
        }
    }
}
