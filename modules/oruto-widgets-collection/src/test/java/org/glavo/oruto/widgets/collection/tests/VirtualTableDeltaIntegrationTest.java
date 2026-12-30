package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.collection.SortFilterProxy;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 110A end-to-end {@link ListDataModel} -> {@link SortFilterProxy} -> {@link VirtualTableWidget}.
@NotNullByDefault
final class VirtualTableDeltaIntegrationTest {
    private record Row(String id, String label) {}

    @Test
    void tailAppendsAndInPlaceUpdatesPreserveSelectionAndOrderLock() {
        var initial = new ArrayList<Row>();
        for (int i = 0; i < 20; i++) initial.add(new Row("k" + i, "Row " + i));
        var model = new ListDataModel<>(initial, Row::id);
        var proxy = SortFilterProxy.of(model);
        var table = new VirtualTableWidget<>(proxy, Row::id, List.of(
                new TableColumn<>("label", "Label", 200f, 80f, 400f, true, null,
                        (item, _) -> TextWidget.bind(() -> item.get().label()))
        ));

        try (var h = HeadlessTestPlatform.create(new Size(320f, 320f), 1f, Color.WHITE)) {
            h.mount(table, Environment.empty()
                    .with(Theme.KEY, Themes.light())
                    .with(TextWidget.FONTS, TestFonts.chain()));

            table.selection().selectSingle("k2");
            assertEquals("k2", table.selection().activeKey());

            // Tail append 1,000 rows without disturbing selection or scroll position.
            var extra = new ArrayList<Row>(1000);
            for (int i = 20; i < 1020; i++) extra.add(new Row("k" + i, "Row " + i));
            model.appendAll(extra);
            h.runtime().commitFrame(1L);

            assertEquals(1020, table.visualKeys().size());
            assertEquals("k2", table.selection().activeKey());
            assertEquals(0.0, table.verticalScrollPosition().offset(), 0.01);

            // In-place update on visible row updates rendered semantic text without losing selection.
            model.set(2, new Row("k2", "Updated 2"));
            h.runtime().commitFrame(2L);
            assertEquals("k2", table.selection().activeKey());
            assertNotNull(h.findByRoleAndName(SemanticRole.TEXT, "Updated 2"));

            // Hold OrderLock while replacing whole list: order stays frozen until unlock.
            try (var _ = table.freezeVisualOrder()) {
                model.remove(0);
                h.runtime().commitFrame(3L);
                assertTrue(table.hasPendingReorder());
                assertEquals(1020, table.visualKeys().size());
            }
            h.runtime().commitFrame(4L);
            h.runtime().commitFrame(5L);
            assertFalse(table.hasPendingReorder());
            assertEquals(1019, table.visualKeys().size());
        }
    }
}
