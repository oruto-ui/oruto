package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.scroll.VariableExtentIndex;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.VirtualList;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Regression tests for Slice 124A core bug fixes and incremental list deltas.
@NotNullByDefault
final class Slice124ARegressionTest {
    /// Sample row item with stable business identity and height.
    private record Item(String id, float height) {}

    /// VariableExtentIndex supports mid-list insert, remove, and move while keeping measured extents.
    @Test
    void variableExtentIndexMidListOperationsPreserveMeasuredHeights() {
        var index = VariableExtentIndex.rebuild(
                List.of(new Item("a", 20f), new Item("b", 30f), new Item("c", 40f)),
                Item::id, 10f, null);
        index.setMeasuredExtent(0, 20f);
        index.setMeasuredExtent(1, 30f);
        index.setMeasuredExtent(2, 40f);
        assertEquals(90.0, index.totalExtent(), 1e-6);

        index.insertAt(1, List.of("x"), new float[]{15f});
        assertEquals(List.of("a", "x", "b", "c"), index.keys());
        assertEquals(0, index.indexOf("a"));
        assertEquals(1, index.indexOf("x"));
        assertEquals(2, index.indexOf("b"));
        assertEquals(3, index.indexOf("c"));
        assertEquals(30f, index.extentAt(2));
        assertEquals(105.0, index.totalExtent(), 1e-6);
        assertEquals(35.0, index.top(2), 1e-6);

        index.moveRange(3, 1, 1); // c moves before x: [a, c, x, b]
        assertEquals(List.of("a", "c", "x", "b"), index.keys());
        assertEquals(40f, index.extentAt(1));
        assertEquals(60.0, index.top(2), 1e-6);
        assertEquals(105.0, index.totalExtent(), 1e-6);

        index.removeRange(2, 1); // remove x: [a, c, b]
        assertEquals(List.of("a", "c", "b"), index.keys());
        assertEquals(90.0, index.totalExtent(), 1e-6);
        assertEquals(60.0, index.top(2), 1e-6);
        assertNull(index.indexOf("x"));
    }

    /// VirtualList.of(deltaSource).anchorGravity(END) materializes without throwing and applies
    /// mid-list insert/remove/move incrementally while retaining untouched row widgets.
    @Test
    void virtualListDeltaSourceWithEndGravityHandlesMidListChangesIncrementally() {
        var model = new ListDataModel<>(List.of(
                new Item("a", 30f),
                new Item("b", 40f),
                new Item("c", 50f)), Item::id);
        var creations = new AtomicInteger();
        var spec = VirtualList.of(model, Item::id, (item, _) -> {
            creations.incrementAndGet();
            return Box.EMPTY.height(item.peek().height());
        }).estimatedItemExtent(30f).anchorGravity(AnchorGravity.END);

        var widget = assertInstanceOf(VirtualListWidget.class, spec.materialize());
        try (var host = HeadlessTestPlatform.create(new Size(200, 300), 1f, Color.WHITE)) {
            host.mount(widget);
            Widget rowA = widget.realizedItem(0);
            Widget rowB = widget.realizedItem(1);
            Widget rowC = widget.realizedItem(2);
            assertNotNull(rowA);
            assertNotNull(rowB);
            assertNotNull(rowC);
            int createdInitial = creations.get();
            assertEquals(3, createdInitial);

            // Mid-list insert must keep existing row widgets untouched.
            model.insert(1, new Item("x", 25f));
            host.commit();
            assertEquals(createdInitial + 1, creations.get());
            assertSame(rowA, widget.realizedItem(0));
            assertSame(rowB, widget.realizedItem(2));
            assertSame(rowC, widget.realizedItem(3));
            assertEquals(145.0, widget.contentExtent(), 1e-4);

            // Move must reuse every existing widget without recreation.
            model.move(3, 1); // [a, c, x, b]
            host.commit();
            assertEquals(createdInitial + 1, creations.get());
            assertSame(rowA, widget.realizedItem(0));
            assertSame(rowC, widget.realizedItem(1));
            assertSame(rowB, widget.realizedItem(3));

            // Remove must keep remaining widgets untouched.
            model.remove(2); // remove x -> [a, c, b]
            host.commit();
            assertEquals(createdInitial + 1, creations.get());
            assertSame(rowA, widget.realizedItem(0));
            assertSame(rowC, widget.realizedItem(1));
            assertSame(rowB, widget.realizedItem(2));
            assertEquals(120.0, widget.contentExtent(), 1e-4);
        }
    }
}
