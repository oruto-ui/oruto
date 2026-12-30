package org.glavo.oruto.widgets.collection.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.collection.ColumnPin;
import org.glavo.oruto.widgets.collection.GroupedHeaderLayout;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.TableColumnGroup;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 111B multi-level nested grouped headers, resize propagation, hiding, and pin validation.
@NotNullByDefault
final class GroupedTableHeaderTest {
    private record Row(String name, String cpu, String rss, String heap) {}

    private static TableColumn<Row> col(String id, String title, float w) {
        return new TableColumn<>(id, title, w, 40f, 300f, true, null,
                (item, _) -> TextWidget.bind(() -> item.get().name()));
    }

    @Test
    void threeTierNestedGroupsSpanResizeAndAutoHide() {
        var nameCol = col("name", "Name", 100f);
        var cpuCol = col("cpu", "CPU %", 80f);
        var rssCol = col("rss", "RSS", 70f);
        var heapCol = col("heap", "Heap", 90f);
        var memGroup = TableColumnGroup.of("memory", "Memory", rssCol, heapCol);
        var perfGroup = TableColumnGroup.of("perf", "Performance", cpuCol, memGroup);

        var model = new ListDataModel<>(List.of(new Row("app", "12%", "50M", "20M")), Row::name);
        var table = VirtualTableWidget.grouped(model, Row::name, List.of(nameCol, perfGroup),
                28f, new SelectionModel<>(SelectionMode.SINGLE));

        try (var h = HeadlessTestPlatform.create(new Size(480f, 200f), 1f, Color.WHITE)) {
            h.mount(table, Environment.empty()
                    .with(Theme.KEY, Themes.light())
                    .with(TextWidget.FONTS, TestFonts.chain()));

            var layout = table.groupedHeaderLayout();
            assertNotNull(layout);
            assertEquals(3, layout.depth());
            assertEquals(3, layout.leafRowSpan(0), "Standalone Name leaf must span all 3 header tiers");
            assertEquals(2, layout.leafRowSpan(1), "CPU % leaf must span 2 tiers");
            assertEquals(1, layout.leafRowSpan(2), "RSS leaf must span 1 tier");
            assertEquals(84f, table.headerHeight(), 0.01f);

            var memBounds = table.groupHeaderBounds("memory");
            var perfBounds = table.groupHeaderBounds("perf");
            assertNotNull(memBounds);
            assertNotNull(perfBounds);
            assertEquals(160f, memBounds.width(), 0.01f); // 70 + 90
            assertEquals(240f, perfBounds.width(), 0.01f); // 80 + 70 + 90

            // Resizing RSS updates both Memory and Performance header widths dynamically.
            table.resizeColumn("rss", 120f);
            h.runtime().commitFrame(2L);
            assertEquals(210f, table.groupHeaderBounds("memory").width(), 0.01f);
            assertEquals(290f, table.groupHeaderBounds("perf").width(), 0.01f);

            // Hiding both RSS and Heap automatically hides Memory while keeping Performance visible.
            table.setColumnVisible("rss", false);
            table.setColumnVisible("heap", false);
            h.runtime().commitFrame(3L);
            assertNull(table.groupHeaderBounds("memory"));
            assertEquals(80f, table.groupHeaderBounds("perf").width(), 0.01f);
        }
    }

    @Test
    void rejectsConflictingPinZonesInsideGroup() {
        var leftCol = col("a", "A", 80f).withPin(ColumnPin.LEFT);
        var centerCol = col("b", "B", 80f);
        assertThrows(IllegalArgumentException.class,
                () -> TableColumnGroup.of("bad", "Bad", leftCol, centerCol).withPin(ColumnPin.LEFT));
        assertThrows(IllegalArgumentException.class,
                () -> new GroupedHeaderLayout<>(List.of(TableColumnGroup.of("mixed", "Mixed", leftCol, centerCol))));
    }
}
