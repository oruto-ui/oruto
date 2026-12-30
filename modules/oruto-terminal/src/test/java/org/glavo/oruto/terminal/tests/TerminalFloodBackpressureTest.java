package org.glavo.oruto.terminal.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.terminal.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/// Real blocking pipe and virtual reader under a deliberately stalled UI.
@NotNullByDefault
final class TerminalFloodBackpressureTest {
    /// More than five MiB of short writes fit in a fixed 32-line history and a single queued notification.
    @Test @Timeout(30) void boundedFlood() throws Exception {
        var pair = InMemoryTerminalPipe.pair();
        var queue = new ConcurrentLinkedQueue<Runnable>();
        var wakes = new AtomicInteger();
        try (var ui = new UIRuntime(); var session = new TerminalSession(pair.host(), 80, 8, 32)) {
            session.attach(ui, queue::add, wakes::incrementAndGet);
            queue.remove().run();
            session.snapshot();
            byte[] line = "\033[32m1234567890123456789012345678901234567890\033[m\r\n".getBytes(UTF_8);
            for (int i = 0; i < 5 * 1024 * 1024 / line.length + 1; i++) pair.guest().write(line, 0, line.length);
            byte[] tail = "Final row!".getBytes(UTF_8);
            pair.guest().write(tail, 0, tail.length);
            pair.guest().close();
            while (session.isAlive()) Thread.sleep(1);
            assertEquals(1, queue.size());
            queue.remove().run();
            var snapshot = session.snapshot();
            assertEquals(2, wakes.get());
            assertEquals(32, snapshot.scrollbackSize());
            assertTrue(snapshot.originRow() > 10000);
            assertTrue(snapshot.text().endsWith("Final row!"));
            assertFalse(session.running().peek());
            assertNull(session.failure());
        }
    }

    /// Closing an idle guest must unblock its only outstanding read.
    @Test @Timeout(3) void closeBlockedRead() {
        var pair = InMemoryTerminalPipe.pair();
        var session = new TerminalSession(pair.host());
        session.close();
        assertFalse(pair.guest().isAlive());
        assertFalse(session.isAlive());
    }
}
