package org.glavo.oruto.platform.xdg.tests;

import org.jetbrains.annotations.*;

import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;
import static org.junit.jupiter.api.Assertions.*;

/// Byte-level framing and real full-duplex Unix socket checks.
@NotNullByDefault
@Timeout(15)
final class DbusCodecAndConnectionTest {
    /// Addresses retain literal plus signs and reject unsupported transports.
    @Test
    void addresses() {
        assertEquals(Path.of("a b+c"), DbusAddress.parse("unix:abstract=foo;unix:path=a%20b+c,guid=1"));
        assertNull(DbusAddress.parse("unix:abstract=foo;tcp:port=1234"));
    }

    /// Empty arrays still align their payload, even when followed by a byte.
    @Test
    void wireValues() {
        var filters = array("(sa(us))", List.of(struct(s("Source"), array("(us)", List.of(struct(u(0), s("*.java")))))));
        var options = array("{sv}", List.of(entry(s("filters"), v(filters)), entry(s("multiple"), v(b(true)))));
        var message = new DbusMessage(1, 0, 10, 0, ":1.2", "org.example", "/test", "org.example", "Test", "",
                List.of(array("t", List.of()), y(255), b(false), n((short) -12345), q(54321), i(-42), u(-1), x(-1L), t(Long.MIN_VALUE),
                        d(3.14159), s("\u4e2d\ud83d\ude00"), o("/test"), g("a{sv}"), options, s("a".repeat(2000))));
        for (var order : List.of(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            var bytes = DbusCodec.encode(message, order);
            assertEquals(message, DbusCodec.decode(bytes));
            var buffer = java.nio.ByteBuffer.wrap(bytes).order(order);
            int offset = (buffer.getInt(12) + 23) & ~7;
            assertEquals(0L, buffer.getLong(offset));
            assertEquals((byte) -1, buffer.get(offset + 8));
            bytes[offset + 4] = 1;
            assertThrows(IllegalArgumentException.class, () -> DbusCodec.decode(bytes));
            assertThrows(IllegalArgumentException.class, () -> DbusCodec.decode(Arrays.copyOf(bytes, 15)));
        }
    }

    /// Reverse reply order, signals, inbound calls and disconnect while awaiting a reply.
    @Test
    void broker() throws Exception {
        try (var bus = new MockBus(); var connection = bus.connect()) {
            assertEquals(":1.42", connection.uniqueName());
            var first = connection.call("org.example", "/", "org.example", "One");
            var second = connection.call("org.example", "/", "org.example", "Two");
            var a = bus.take();
            var b = bus.take();
            bus.error(b, "org.example.Failure");
            bus.reply(a, s("ok"));
            assertEquals("ok", first.get().body().getFirst().text());
            assertEquals("org.example.Failure", second.get().errorName());
            var signal = new CompletableFuture<DbusMessage>();
            var remove = connection.addSignalListener("type='signal'", signal::complete).get();
            bus.signal("/", "org.example", "Changed");
            assertEquals("Changed", signal.get().member());
            remove.run();
            var unregister = connection.registerObjectHandler("/tree",
                    m -> CompletableFuture.completedFuture(m.body()));
            int serial = bus.call("/tree/1", "org.example", "Read", i(1234));
            var response = bus.take();
            assertEquals(serial, response.replySerial());
            assertEquals(List.of(i(1234)), response.body());
            bus.call("/treehouse", "org.example", "Read");
            assertEquals(3, bus.take().type());
            unregister.run();
            bus.call("/tree/1", "org.example", "Read");
            assertEquals(3, bus.take().type());
        }
    }

    /// Abrupt disconnect fails outstanding and subsequent calls.
    @Test
    void disconnect() throws Exception {
        var bus = new MockBus();
        try (var connection = bus.connect()) {
            var future = connection.call("org.example", "/", "org.example", "Wait");
            bus.take();
            bus.close();
            connection.disconnected().get();
            assertThrows(java.util.concurrent.ExecutionException.class, future::get);
            assertTrue(connection.call("org.example", "/", "org.example", "Wait").isCompletedExceptionally());
        } finally {
            bus.close();
        }
    }
}
