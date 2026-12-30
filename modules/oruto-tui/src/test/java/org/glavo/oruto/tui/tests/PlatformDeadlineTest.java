package org.glavo.oruto.tui.tests;

import org.glavo.oruto.tui.InMemoryTerminalTransport;
import org.glavo.oruto.tui.TUIPlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// One-shot delivery and cancellation without a frame producer.
@NotNullByDefault
final class PlatformDeadlineTest {
    /// An earlier cancelled alarm cannot mask the next live wakeup.
    @Test @Timeout(10)
    void oneShot() {
        try (var host = new TUIPlatformHost(new InMemoryTerminalTransport(80, 24))) {
            var loop = host.eventLoop();
            var calls = new ArrayList<Long>();
            long now = host.nanoTime();
            long due = now + 20_000_000;
            loop.scheduleAt(due, () -> {
                calls.add(host.nanoTime());
                loop.requestExit();
            });
            var cancel = loop.scheduleAt(now + 1_000_000, () -> calls.add(-1L));
            cancel.run();
            cancel.run();
            loop.scheduleAt(now, () -> calls.add(-2L)).run();
            assertEquals(List.of(), calls);
            loop.runLoop();
            assertEquals(1, calls.size());
            assertTrue(calls.getFirst() >= due);
        }
    }
}
