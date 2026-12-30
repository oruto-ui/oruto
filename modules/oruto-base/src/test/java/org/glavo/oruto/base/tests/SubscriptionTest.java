package org.glavo.oruto.base.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Tests idempotent O(1) {@link Subscription} handles and early detachment from long-lived {@link EffectScope}s.
@NotNullByDefault
final class SubscriptionTest {
    @Test
    void unsubscribeAndCloseAreIdempotentAndCombinePreservesSuppressedExceptions() {
        var count = new AtomicInteger();
        try (var scope = new EffectScope()) {
            Subscription s = scope.onDispose(count::incrementAndGet);
            s.unsubscribe();
            s.unsubscribe();
            s.close();
            assertEquals(1, count.get());

            var andSub = Subscription.EMPTY.and(s);
            assertSame(s, andSub);
        }
        assertEquals(1, count.get());

        var ex1 = new IllegalStateException("first");
        var ex2 = new IllegalArgumentException("second");
        var combined = Subscription.combine(
                Subscription.EMPTY,
                () -> { throw ex1; },
                () -> { throw ex2; }
        );
        var thrown = assertThrows(IllegalArgumentException.class, combined::unsubscribe);
        assertSame(ex2, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(ex1, thrown.getSuppressed()[0]);
        assertDoesNotThrow(combined::unsubscribe, "Combined handle must be idempotent");
    }

    @Test
    void earlyDetachmentFromLongLivedScopeReleasesImmediatelyWithoutReFiring() {
        var signal = Signal.ofInt(0);
        var cleanups = new AtomicInteger();
        var effectRuns = new AtomicInteger();

        try (var scope = new EffectScope()) {
            for (int i = 0; i < 10_000; i++) {
                var subCleanup = scope.onDispose(cleanups::incrementAndGet);
                var subEffect = scope.effect(() -> {
                    signal.get();
                    effectRuns.incrementAndGet();
                });
                subCleanup.unsubscribe();
                subCleanup.unsubscribe();
                subEffect.unsubscribe();
                subEffect.unsubscribe();
            }
            assertEquals(10_000, cleanups.get());
            assertEquals(10_000, effectRuns.get());

            // Detached effects must no longer subscribe to upstream changes.
            signal.set(42);
            assertEquals(10_000, effectRuns.get());
        }
        // Closing parent scope must not re-fire already-detached cleanups.
        assertEquals(10_000, cleanups.get());
    }
}
