package org.glavo.oruto.terminal.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.terminal.*;
import org.glavo.oruto.terminal.spi.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/// Protocol tests exercise the public session boundary with deterministic byte fragmentation.
@NotNullByDefault
final class VtParserProtocolTest {
    /// Duplex event endpoint capturing all replies.
    @NotNullByDefault
    private static final class Wire implements TerminalTransport {
        /// Creates a disconnected guest.
        private Wire() {}
        /// Current reader.
        private Consumer<byte[]> sink = bytes -> {};
        /// Received responses.
        final StringBuilder replies = new StringBuilder();

        /// Delivers an entire sequence a byte at a time.
        void send(String text) {
            for (byte b : text.getBytes(UTF_8)) sink.accept(new byte[]{b});
        }

        /// Attaches the parser.
        @Override public boolean startPush(Consumer<byte[]> output, Runnable eof) { sink = output; return true; }
        /// Blocking reads are never needed.
        @Override public int read(byte[] bytes, int offset, int length) { throw new AssertionError(); }
        /// Captures replies as UTF-8.
        @Override public void write(byte[] bytes, int offset, int length) {
            replies.append(new String(bytes, offset, length, UTF_8));
        }
        /// Fixed guest.
        @Override public void resize(int columns, int rows) {}
        /// Open until teardown.
        @Override public boolean isAlive() { return true; }
        /// No process status.
        @Override public OptionalInt exitCode() { return OptionalInt.empty(); }
        /// Detaches the parser.
        @Override public void close() { sink = bytes -> {}; }
    }

    /// UTF-8, wide pairs, combining marks and emoji remain intact across soft-wrap reflow.
    @Test void scalarAndReflow() {
        var w = new Wire();
        try (var session = new TerminalSession(w, 6, 3, 12)) {
            String line = "A\u754c" + "e\u0301" + "\ud83d\udc69\u200d\ud83d\udcbb" + "xy";
            w.send(line);
            var initial = session.snapshot();
            assertEquals(-1, initial.codepoint(2, 0));
            assertEquals("e\u0301", initial.grapheme(3, 0));
            assertEquals(-1, initial.codepoint(5, 0));
            assertTrue(initial.softWrapped(0));
            assertTrue(initial.dirty(0));
            assertFalse(session.snapshot().dirty(0));
            session.resize(4, 3);
            assertEquals(line, session.selectedText(0, 0, 1, 3, false));
            session.resize(12, 3);
            assertEquals(line, session.snapshot().text().stripTrailing());
            w.sink.accept(new byte[]{(byte) 0xc2, 'Y'});
            assertTrue(session.snapshot().text().contains("\ufffdY"));
            assertEquals(line, initial.text().stripTrailing());
        }
    }

    /// Regional indicators pair and variation selectors widen a preceding text-style emoji.
    @Test void graphemeBoundaries() {
        var w = new Wire();
        try (var session = new TerminalSession(w, 10, 2, 0)) {
            String flag = "\ud83c\uddef\ud83c\uddf5";
            w.send(flag + "\u2764\ufe0fX");
            var screen = session.snapshot();
            assertEquals(flag, screen.grapheme(0, 0));
            assertEquals(-1, screen.codepoint(1, 0));
            assertEquals("\u2764\ufe0f", screen.grapheme(2, 0));
            assertEquals(-1, screen.codepoint(3, 0));
            assertEquals('X', screen.codepoint(4, 0));
        }
    }

    /// Regions and the two screens maintain independent cursor state and keyboard stacks.
    @Test void screens() {
        var w = new Wire();
        try (var session = new TerminalSession(w, 8, 4, 4)) {
            w.send("top\r\nmid\r\nend\r\nlast\033[2;3r\033[3;1H\nnew");
            assertEquals("top\nend\nnew\nlast", session.snapshot().text());
            w.send("\033[>3u\033[31m\033[?1049h\033[>9uALT\033[?u");
            assertEquals("ALT", session.snapshot().text().trim());
            assertEquals("\033[?9u", w.replies.toString());
            w.send("\033[?1049l!\033[?u");
            var snap = session.snapshot();
            assertFalse(snap.alternate());
            assertEquals(3, snap.kittyFlags());
            assertEquals("top\nend\nnew!\nlast", snap.text());
            assertEquals(TerminalColorScheme.DARK.ansi16()[1], snap.foreground(3, 2, TerminalColorScheme.DARK));
            w.send("\033[1;2H\033[@x\033[P\033[1;2H\033[X");
            assertTrue(session.snapshot().text().startsWith("t "));
        }
    }

    /// The three tagged color channels and underline variants are independent.
    @Test void rendition() {
        var w = new Wire();
        try (var session = new TerminalSession(w)) {
            w.send("\033[1;2;3;4:3;7;8;9;38:2::12:34:56;48;5;196;58:5:21mX\033[0mY");
            var snap = session.snapshot();
            var scheme = TerminalColorScheme.DARK;
            assertTrue(snap.bold(0, 0) && snap.dim(0, 0) && snap.italic(0, 0));
            assertTrue(snap.inverse(0, 0) && snap.hidden(0, 0) && snap.strikethrough(0, 0));
            assertEquals(TerminalUnderlineStyle.CURLY, snap.underline(0, 0));
            assertEquals(Color.srgb8(12, 34, 56, 255), snap.foreground(0, 0, scheme));
            assertEquals(Color.argb8(0xffff0000), snap.background(0, 0, scheme));
            assertEquals(Color.argb8(0xff0000ff), snap.underlineColor(0, 0, scheme));
            assertTrue(snap.defaultBackground(1, 0));
            assertEquals(TerminalUnderlineStyle.NONE, snap.underline(1, 0));
        }
    }

    /// OSC metadata, clipboard authorization and semantic markers are guest-controlled data.
    @Test void metadata() {
        var w = new Wire();
        var clip = new AtomicReference<>("");
        try (var session = new TerminalSession(w)) {
            session.clipboard(clip::set, clip::get);
            w.send("\033]0;Title\007\033]7;file:///tmp\033\\\033]9;4;2;75\007\033]8;id=1;https://example.org\033\\");
            w.send("X\033]8;;\007Y\033]52;c;YWJj\007\033]52;c;?\007");
            for (var step : List.of("A", "B", "C", "D;17")) w.send("\033]133;" + step + "\007");
            assertEquals("Title", session.title().peek());
            assertEquals("file:///tmp", session.workingDirectory().peek());
            assertEquals(new TerminalProgress(TerminalProgress.State.ERROR, 75), session.progress().peek());
            assertEquals("https://example.org", Objects.requireNonNull(session.snapshot().hyperlink(0, 0)).uri());
            assertNull(session.snapshot().hyperlink(1, 0));
            assertEquals(4, session.commandMarkers().peek().size());
            assertEquals(17, session.commandMarkers().peek().getLast().exitCode());
            assertEquals("abc", clip.get());
            assertTrue(w.replies.isEmpty());
            session.clipboardPolicy(TerminalClipboardPolicy.READ_WRITE);
            w.send("\033]52;c;?\007");
            assertEquals("\033]52;c;YWJj\033\\", w.replies.toString());
            session.clipboardPolicy(TerminalClipboardPolicy.DISABLED);
            w.send("\033]52;c;ZGVm\007");
            assertEquals("abc", clip.get());
        }
    }

    /// Device, keyboard, mouse and paste replies go to the originating endpoint.
    @Test void input() {
        var w = new Wire();
        try (var session = new TerminalSession(w)) {
            w.send("\033[5n\033[6n\033[?996n\033[?2031h\033[?1;1004;1006;1002;2004h\033[6 q");
            session.colorScheme(TerminalColorScheme.LIGHT);
            session.sendKey(new KeyEvent(KeyAction.DOWN, PhysicalKey.LEFT, null, null, false, null, 0, 0));
            session.sendFocus(true);
            session.sendMouse(0, 4, 3, true, KeyEvent.CTRL);
            session.pasteText("text");
            w.send("\033[>3u\033[>7u\033[<u");
            session.sendKey(new KeyEvent(KeyAction.UP, PhysicalKey.A, null, null, false, null, KeyEvent.CTRL, 0));
            assertEquals("\033[0n\033[1;1R\033[?997;1n\033[?997;2n\033OD\033[I\033[<16;5;4m"
                    + "\033[200~text\033[201~\033[97;5:3u", w.replies.toString());
            assertEquals(TerminalCursorStyle.STEADY_BAR, session.snapshot().cursorStyle());
            assertTrue(session.snapshot().sgrMouse() && session.snapshot().mouseDrag());
        }
    }

    /// A partial synchronized burst has one monotonic fuse and does not publish intermediate metadata.
    @Test void synchronize() {
        var log = new AnsiLogTransport();
        try (var ui = new UIRuntime(); var session = new TerminalSession(log)) {
            var now = new AtomicLong(7);
            ui.setMonotonicClock(now::get);
            var wakes = new AtomicInteger();
            session.attach(ui, Runnable::run, wakes::incrementAndGet);
            session.snapshot();
            log.append("\033[?2026h\033]2;pending\007");
            log.append("output");
            assertEquals("", session.title().peek());
            assertEquals(1, wakes.get());
            assertEquals(100_000_007, ui.nextDeadlineNanos());
            now.addAndGet(100_000_000);
            ui.dispatchDueDeadlines(now.get());
            assertEquals(2, wakes.get());
            assertEquals("pending", session.title().peek());
            session.snapshot();
            log.append("\033[?2026h");
            log.append("x\033[?2026l");
            assertEquals(3, wakes.get());
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A final title update between notification and paint must not be lost when the guest goes idle.
    @Test void lateMetadata() {
        var log = new AnsiLogTransport();
        try (var ui = new UIRuntime(); var session = new TerminalSession(log)) {
            var queue = new ArrayDeque<Runnable>();
            session.attach(ui, queue::add, () -> {});
            session.snapshot();
            log.append("hello");
            assertEquals(1, queue.size());
            queue.remove().run();
            log.append("\033]2;done\007");
            assertTrue(queue.isEmpty());
            session.snapshot();
            queue.remove().run();
            assertEquals("done", session.title().peek());
            session.snapshot();
            assertTrue(queue.isEmpty());
        }
    }

    /// Unknown strings, invalid CSI and oversized payloads never escape into text.
    @Test void extensions() {
        var log = new AnsiLogTransport();
        var received = new ArrayList<String>();
        try (var session = new TerminalSession(log)) {
            session.extensionHandler(new TerminalExtensionHandler() {
                /// Captures an unknown OSC.
                @Override public boolean onOsc(int code, String payload) {
                    return received.add(code + payload);
                }
                /// Captures a device string.
                @Override public boolean onDcs(String header, byte[] payload) {
                    return received.add(header + new String(payload, UTF_8));
                }
                /// Captures an application payload.
                @Override public boolean onApc(byte[] payload) {
                    return received.add(new String(payload, UTF_8));
                }
            });
            log.append("A\033]777;a\007\033P1;2qb\033\\\033_c\033\\\033[1?2m");
            log.append("\033]2;" + "x".repeat(65537) + "\007B");
            assertEquals("AB", session.snapshot().text().trim());
            assertEquals(List.of("777a", "1;2qb", "c"), received);
        }
    }
}
