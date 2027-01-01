package org.glavo.oruto.spi.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.spi.host.PlatformAlarms;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises native event loop timers with a deterministic host clock.
@NotNullByDefault
final class PlatformAlarmsTest {
    /// Cancellation and heap compaction preserve insertion order among equal deadlines.
    @Test
    void ordersLiveTimersByDeadlineThenRegistration() {
        var alarms = new PlatformAlarms();
        var order = new ArrayList<Integer>();
        alarms.add(20, () -> order.add(3));
        var first = alarms.add(10, () -> order.add(1));
        for (int i = 0; i < 40; i++) {
            var cancel = alarms.add(10, () -> fail("Cancelled alarm fired"));
            cancel.run();
            cancel.run();
        }
        alarms.add(10, () -> order.add(2));
        assertNull(alarms.pollDue(9));
        alarms.pollDue(10).run();
        first.run();
        alarms.pollDue(20).run();
        alarms.pollDue(20).run();
        assertEquals(List.of(1, 2, 3), order);
        assertNull(alarms.pollDue(Long.MAX_VALUE));
    }

    /// Both native wait units ignore cancelled timers and saturate large delays.
    @Test
    void clipsNativeWaitsToTheNextLiveAlarm() {
        var alarms = new PlatformAlarms();
        var cancel = alarms.add(5, () -> fail("Cancelled alarm fired"));
        alarms.add(1_000_001, () -> {});
        cancel.run();
        assertEquals(1_000_001, alarms.waitNanos(0));
        assertEquals(2, alarms.limitTimeout(-1, 0));
        assertEquals(1, alarms.limitTimeout(1, 0));
        assertEquals(0, alarms.limitTimeout(-1, 1_000_001));
        assertEquals(Long.MAX_VALUE, alarms.waitNanos(Long.MIN_VALUE));
        assertEquals(Integer.MAX_VALUE, alarms.limitTimeout(-1, Long.MIN_VALUE));
        alarms.clear();
        assertEquals(-1, alarms.waitNanos(0));
        assertEquals(-1, alarms.limitTimeout(-1, 0));
    }
}
