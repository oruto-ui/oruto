package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.data.ListDelta;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 110A {@link ListDataModel}, {@link ListDelta} O(1) equality, batching, and signal tracking.
@NotNullByDefault
final class ListDataModelTest {
    private record Row(String id, Signal<Integer> priority) {}

    @Test
    void mutationsEmitAccurateRevisionedDeltasAndCollapseLargeBatches() {
        var model = new ListDataModel<String>(List.of("a", "b"), s -> s);
        assertEquals(0, model.revision());
        assertEquals(List.of("a", "b"), model.snapshot());

        model.append("c");
        var d1 = model.deltaSignal().peek();
        assertEquals(0, d1.fromRevision());
        assertEquals(1, d1.toRevision());
        assertTrue(d1.isSingleTailAppend());
        assertEquals(List.of("a", "b", "c"), d1.snapshot());

        // O(1) revision equality ignores list contents when revision & snapshot identity match.
        var same = new ListDelta<>(0, 1, List.of(), d1.snapshot());
        assertEquals(d1, same);
        assertEquals(d1.hashCode(), same.hashCode());

        model.appendAll(List.of("d", "e"));
        assertTrue(model.deltaSignal().peek().isSingleTailAppend());
        assertEquals(5, model.size());

        model.insert(1, "x");
        assertInstanceOf(ListChange.Inserted.class, model.deltaSignal().peek().changes().getFirst());

        model.removeRange(1, 2);
        assertInstanceOf(ListChange.Removed.class, model.deltaSignal().peek().changes().getFirst());

        model.set(0, "A");
        assertInstanceOf(ListChange.Replaced.class, model.deltaSignal().peek().changes().getFirst());

        model.move(0, 2);
        assertInstanceOf(ListChange.Moved.class, model.deltaSignal().peek().changes().getFirst());

        assertTrue(model.notifyUpdatedByKey("A"));
        assertInstanceOf(ListChange.Updated.class, model.deltaSignal().peek().changes().getFirst());
        assertFalse(model.notifyUpdatedByKey("missing"));

        // Large batch collapses cleanly to Reset.
        model.batch(() -> {
            for (int i = 0; i < 80; i++) model.append("item-" + i);
        });
        assertTrue(model.deltaSignal().peek().isReset());
        assertEquals(85, model.size());

        model.replaceAll(List.of("only"));
        assertTrue(model.deltaSignal().peek().isReset());
        assertEquals(List.of("only"), model.snapshot());
    }

    @Test
    void trackSignalsEmitsUpdatedAndUnsubscribesCleanly() {
        var r0 = new Row("k0", Signal.of(1));
        var r1 = new Row("k1", Signal.of(2));
        var model = new ListDataModel<>(List.of(r0, r1), Row::id);
        var seen = new ArrayList<ListDelta<Row>>();

        try (var scope = new EffectScope()) {
            scope.effect(() -> seen.add(model.deltaSignal().get()));
            var tracker = model.trackSignals(scope, row -> List.of(row.priority()), 10);
            int before = seen.size();

            r0.priority().set(99);
            assertEquals(before + 1, seen.size());
            assertInstanceOf(ListChange.Updated.class, model.deltaSignal().peek().changes().getFirst());

            tracker.unsubscribe();
            r1.priority().set(50);
            assertEquals(before + 1, seen.size(), "Closed tracker must emit no further updates");
        }
    }
}
