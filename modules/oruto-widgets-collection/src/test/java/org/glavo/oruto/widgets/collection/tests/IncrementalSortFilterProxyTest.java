package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.widgets.collection.SortFilterProxy;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 110A incremental {@link SortFilterProxy} fast paths, comparator budgets, and index mapping.
@NotNullByDefault
final class IncrementalSortFilterProxyTest {
    private record Entry(int id, int score, boolean visible) {}

    @Test
    void zeroCopyFastPathWhenUnfilteredAndUnsorted() {
        var model = new ListDataModel<>(List.of(
                new Entry(1, 10, true),
                new Entry(2, 20, true)
        ), Entry::id);
        var proxy = SortFilterProxy.of(model);

        assertSame(model.snapshot(), proxy.items(), "Unfiltered & unsorted proxy must return upstream snapshot directly");
        assertEquals(0, proxy.toViewIndex(0));
        assertEquals(1, proxy.toSourceIndex(1));
    }

    @Test
    void sortedAppendsAndInPlaceUpdatesStaySubLinearInComparatorCalls() {
        int n = 10_000;
        var initial = new ArrayList<Entry>(n);
        for (int i = 0; i < n; i++) {
            initial.add(new Entry(i, i * 10, true));
        }
        var model = new ListDataModel<>(initial, Entry::id);
        var comparisons = new AtomicLong();
        Comparator<Entry> countingCmp = (a, b) -> {
            comparisons.incrementAndGet();
            int c = Integer.compare(a.score(), b.score());
            return c != 0 ? c : Integer.compare(a.id(), b.id());
        };

        var proxy = SortFilterProxy.of(model)
                .filter(Entry::visible)
                .sortBy(countingCmp);
        // Prime initial sorted view.
        assertEquals(n, proxy.items().size());
        comparisons.set(0);

        // Append 100 items individually (strictly O(k log N) comparisons).
        for (int i = 0; i < 100; i++) {
            model.append(new Entry(n + i, i * 100 + 5, true));
            proxy.items();
        }
        // Update 50 items keeping order unchanged (only 2 neighbor checks per update).
        for (int i = 0; i < 50; i++) {
            int idx = i * 10;
            model.set(idx, new Entry(idx, idx * 10 + 1, true));
            proxy.items();
        }

        // Full re-sort for 150 mutations on 10,000 items would cost ~150 * 130,000 = ~20,000,000 comparisons.
        assertTrue(comparisons.get() < 10_000L,
                "Expected O(k log N) comparisons, got " + comparisons.get());

        // Verify exact equivalence against reference sort.
        var expected = new ArrayList<>(model.snapshot());
        expected.sort(Comparator.comparingInt(Entry::score).thenComparingInt(Entry::id));
        assertEquals(expected, proxy.items());
    }

    @Test
    void bidirectionalIndexMappingAcrossFilterInsertRemoveAndUpdate() {
        var model = new ListDataModel<>(List.of(
                new Entry(1, 30, true),
                new Entry(2, 10, false),
                new Entry(3, 20, true)
        ), Entry::id);
        var proxy = SortFilterProxy.of(model)
                .filter(Entry::visible)
                .sortBy(Comparator.comparingInt(Entry::score));

        assertEquals(2, proxy.viewSize());
        assertEquals(3, proxy.sourceSize());
        assertEquals(-1, proxy.toViewIndex(1));
        assertEquals(0, proxy.toViewIndex(2)); // id=3 (score 20)
        assertEquals(1, proxy.toViewIndex(0)); // id=1 (score 30)
        assertEquals(2, proxy.toSourceIndex(0));
        assertEquals(0, proxy.toSourceIndex(1));

        // Hidden -> Visible.
        model.set(1, new Entry(2, 5, true));
        assertEquals(3, proxy.viewSize());
        assertEquals(0, proxy.toViewIndex(1));
        assertEquals(1, proxy.toSourceIndex(0));

        // Verify invariant across every view index.
        for (int v = 0; v < proxy.viewSize(); v++) {
            assertEquals(v, proxy.toViewIndex(proxy.toSourceIndex(v)));
        }

        // Remove source index 2 (id=3).
        model.remove(2);
        assertEquals(2, proxy.viewSize());
        for (int v = 0; v < proxy.viewSize(); v++) {
            assertEquals(v, proxy.toViewIndex(proxy.toSourceIndex(v)));
        }

        // Visible -> Hidden.
        model.set(0, new Entry(1, 30, false));
        assertEquals(1, proxy.viewSize());
        assertEquals(-1, proxy.toViewIndex(0));
        assertEquals(0, proxy.toViewIndex(1));
    }

    @Test
    void deferRefreshBatchesMultipleUpdatesSupportsNestingAndRestoresOnException() {
        var model = new ListDataModel<>(List.of(
                new Entry(1, 30, true),
                new Entry(2, 10, false),
                new Entry(3, 20, true),
                new Entry(4, 15, true)
        ), Entry::id);
        var proxy = SortFilterProxy.of(model);
        var notifications = new AtomicInteger();
        try (var scope = new EffectScope()) {
            // Prime baseline before counting subsequent emissions.
            proxy.deltaSignal().peek();
            scope.effect(() -> {
                proxy.deltaSignal().get();
                notifications.incrementAndGet();
            });
            notifications.set(0);

            try (var outer = proxy.deferRefresh()) {
                proxy.filter(Entry::visible);
                proxy.sortBy(Comparator.comparingInt(Entry::score));
                try (var inner = proxy.deferRefresh()) {
                    proxy.searchable(e -> "item-" + e.id());
                    proxy.search("item-");
                    inner.close();
                    // Double close on inner handle must remain idempotent and not flush outer early.
                    inner.close();
                    assertEquals(0, notifications.get());
                }
                assertEquals(0, notifications.get());
                outer.close();
                outer.close();
            }
            assertEquals(1, notifications.get(), "Batched mutations must emit strictly one downstream delta");
            assertEquals(List.of(4, 3, 1), proxy.items().stream().map(Entry::id).toList());

            // Exception inside deferRefresh must still close cleanly without leaking deferDepth.
            notifications.set(0);
            assertThrows(IllegalStateException.class, () -> {
                try (var _ = proxy.deferRefresh()) {
                    proxy.search("item-3");
                    throw new IllegalStateException("boom");
                }
            });
            assertEquals(1, notifications.get());
            assertEquals(List.of(3), proxy.items().stream().map(Entry::id).toList());

            // Subsequent unbatched mutation applies immediately.
            notifications.set(0);
            proxy.search("");
            assertEquals(1, notifications.get());
            assertEquals(3, proxy.items().size());
        }
    }
}
