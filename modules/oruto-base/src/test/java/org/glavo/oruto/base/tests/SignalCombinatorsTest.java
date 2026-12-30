package org.glavo.oruto.base.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Tests disciplined reactive combinators across reference and all five primitive signals.
@NotNullByDefault
final class SignalCombinatorsTest {
    private record Customer(String name) {}
    private record Order(@Nullable Signal<Customer> customer) {}

    @Test
    void nullSafeMapFlatMapAndOrElseDropStaleInnerSubscriptions() {
        var c1 = Signal.of(new Customer("Alice"));
        var c2 = Signal.of(new Customer("Bob"));
        Signal<@Nullable Order> selected = Signal.of(null);
        var innerReads = new AtomicInteger();

        var name = selected
                .flatMap(Order::customer)
                .map(c -> {
                    innerReads.incrementAndGet();
                    return c.name();
                })
                .orElse("Unknown");

        try (var scope = new EffectScope()) {
            var observed = new String[1];
            scope.effect(() -> observed[0] = name.get());
            assertEquals("Unknown", observed[0]);
            assertEquals(0, innerReads.get());

            selected.set(new Order(c1));
            assertEquals("Alice", observed[0]);
            assertEquals(1, innerReads.get());

            // Switching to c2 disconnects c1; mutating c1 must not trigger recomputation.
            selected.set(new Order(c2));
            assertEquals("Bob", observed[0]);
            int readsAfterSwap = innerReads.get();
            c1.set(new Customer("Alice Updated"));
            assertEquals(readsAfterSwap, innerReads.get());

            c2.set(new Customer("Bob Updated"));
            assertEquals("Bob Updated", observed[0]);
            assertEquals(readsAfterSwap + 1, innerReads.get());

            selected.set(null);
            assertEquals("Unknown", observed[0]);
        }
    }

    @Test
    void allFivePrimitiveProjectionsAndMapsWorkWithoutBoxing() {
        Signal<@Nullable String> source = Signal.of(null);
        var asBool = source.mapToBoolean(s -> s.length() > 2, false);
        var asInt = source.mapToInt(String::length, -1);
        var asLong = source.mapToLong(s -> (long) s.length() * 10L, -10L);
        var asFloat = source.mapToFloat(s -> s.length() * 1.5f, -1.5f);
        var asDouble = source.mapToDouble(s -> s.length() * 2.5, -2.5);

        assertFalse(asBool.get());
        assertEquals(-1, asInt.get());
        assertEquals(-10L, asLong.get());
        assertEquals(-1.5f, asFloat.get());
        assertEquals(-2.5, asDouble.get());

        source.set("Oruto");
        assertTrue(asBool.get());
        assertEquals(5, asInt.get());
        assertEquals(50L, asLong.get());
        assertEquals(7.5f, asFloat.get());
        assertEquals(12.5, asDouble.get());

        assertEquals(10, asInt.map(i -> i * 2).get());
        assertEquals("5", asInt.mapToObject(Integer::toString).get());
        assertEquals(100L, asLong.map(l -> l * 2L).get());
        assertEquals("50", asLong.mapToObject(Long::toString).get());
        assertEquals(15.0f, asFloat.map(f -> f * 2f).get());
        assertEquals("7.5", asFloat.mapToObject(Float::toString).get());
        assertEquals(25.0, asDouble.map(d -> d * 2.0).get());
        assertEquals("12.5", asDouble.mapToObject(Double::toString).get());
        assertEquals("YES", asBool.mapToObject(b -> b ? "YES" : "NO").get());
    }

    @Test
    void booleanCombinatorsShortCircuitRhsReads() {
        var a = Signal.ofBoolean(false);
        var rhsReads = new AtomicInteger();
        var b = Signal.computedBoolean(() -> {
            rhsReads.incrementAndGet();
            return true;
        });

        var conj = a.and(b);
        var disj = a.or(b);
        var inv = a.not();

        try (var scope = new EffectScope()) {
            var res = new boolean[3];
            scope.effect(() -> {
                res[0] = conj.get();
                res[1] = inv.get();
            });
            assertFalse(res[0]);
            assertTrue(res[1]);
            assertEquals(0, rhsReads.get(), "false.and(b) must not read b");

            a.set(true);
            assertTrue(res[0]);
            assertFalse(res[1]);
            assertEquals(1, rhsReads.get());

            // true.or(b) must not read b.
            rhsReads.set(0);
            scope.effect(() -> res[2] = disj.get());
            assertTrue(res[2]);
            assertEquals(0, rhsReads.get(), "true.or(b) must not read b");
        }
    }
}
