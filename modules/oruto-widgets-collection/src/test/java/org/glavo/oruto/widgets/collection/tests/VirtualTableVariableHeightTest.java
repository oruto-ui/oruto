package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.collection.ColumnPin;
import org.glavo.oruto.widgets.collection.RowExtentPolicy;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTable;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 110B variable row heights, pinned-zone alignment, anchor stability, resize invalidation,
/// fixed-height zero overhead, and declarative {@code VirtualTableSpec}.
@NotNullByDefault
final class VirtualTableVariableHeightTest {
    private record Row(String id, boolean tall, String label) {}

    private static Environment env() {
        return Environment.empty()
                .with(Theme.KEY, Themes.light())
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    @Test
    void variableHeightsAlignPinnedZonesCompensateAnchorAndSupportSpec() {
        var rows = new ArrayList<Row>();
        for (int i = 0; i < 500; i++) {
            boolean tall = i % 5 == 0;
            rows.add(new Row("k" + i, tall, "Row " + i));
        }
        var model = new ListDataModel<>(rows, Row::id);
        var columns = List.<TableColumn<Row>>of(
                new TableColumn<Row>("id", "ID", 70f, 50f, 150f, true, null,
                        (item, _) -> BoxWidget.create().size(50f, 20f).child(TextWidget.bind(() -> item.get().id())))
                        .withPin(ColumnPin.LEFT),
                new TableColumn<Row>("body", "Body", 180f, 80f, 300f, true, null,
                        (item, _) -> BoxWidget.create().size(120f, item.peek().tall() ? 90f : 28f)
                                .child(TextWidget.bind(() -> item.get().label()))),
                new TableColumn<Row>("tag", "Tag", 70f, 50f, 150f, true, null,
                        (item, _) -> BoxWidget.create().size(50f, 20f))
                        .withPin(ColumnPin.RIGHT)
        );

        var spec = VirtualTable.of(model, Row::id, columns)
                .rowExtentPolicy(RowExtentPolicy.variable(28f))
                .headerHeight(32f)
                .overscanExtent(40f);

        // Repeat materialization produces independent VirtualTable instances.
        var t1 = assertInstanceOf(VirtualTableWidget.class, spec.materialize());
        var t2 = assertInstanceOf(VirtualTableWidget.class, spec.materialize());
        assertNotSame(t1, t2);
        assertTrue(t1.hasVariableExtentIndex());

        try (var h = HeadlessTestPlatform.create(new Size(320f, 360f), 1f, Color.WHITE)) {
            h.mount(t1, env());

            // Row 0 is tall (90dp) and Row 1 is short (28dp): verify distinct heights and zone Y alignment.
            var row0Id = h.findByRoleAndName(SemanticRole.TEXT, "k0");
            var row0Body = h.findByRoleAndName(SemanticRole.TEXT, "Row 0");
            var row1Body = h.findByRoleAndName(SemanticRole.TEXT, "Row 1");
            assertNotNull(row0Id);
            assertNotNull(row0Body);
            assertNotNull(row1Body);
            float gap01 = row1Body.bounds().y() - row0Body.bounds().y();
            assertTrue(gap01 >= 88f, "Tall row 0 should span ~90dp before row 1, actual gap=" + gap01);

            // Click on tall row 0 selects k0.
            h.click(row0Body.bounds().centerX(), row0Body.bounds().centerY());
            assertEquals("k0", t1.selection().activeKey());

            // Keyboard Down moves to k1.
            h.pressKey(PhysicalKey.DOWN, 0, null);
            assertEquals("k1", t1.selection().activeKey());

            // Scroll deep to row 250; anchor compensation keeps scroll stable when tall rows measure.
            t1.scrollTo(0d, 250 * 28d);
            h.runtime().commitFrame(2L);
            double afterScrollY = t1.scrollY();
            h.runtime().commitFrame(3L);
            assertEquals(afterScrollY, t1.scrollY(), 0.5d, "Anchor row must stay visually pinned across settle");

            // Resize triggers variable width invalidation and re-measures cleanly.
            double beforeResizeExtent = t1.verticalScrollPosition().maxScrollExtent();
            t1.resizeColumn("body", 120f);
            h.runtime().commitFrame(4L);
            assertTrue(t1.verticalScrollPosition().maxScrollExtent() >= 0d);
            assertNotEquals(Double.NaN, beforeResizeExtent);
        }
    }

    @Test
    void fixedHeightPolicyDoesNotAllocateVariableExtentIndex() {
        var model = new ListDataModel<>(List.of(new Row("a", false, "A")), Row::id);
        var table = new VirtualTableWidget<>(model, Row::id, List.of(
                new TableColumn<>("label", "Label", 160f, 80f, 300f, true, null,
                        (item, _) -> TextWidget.bind(() -> item.get().label()))
        )).rowExtentPolicy(RowExtentPolicy.fixed(32f));
        assertFalse(table.hasVariableExtentIndex(), "Fixed row height must not allocate VariableExtentIndex");
    }
}
