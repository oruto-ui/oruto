package cloud.oruto.widgets.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.PointerKind;
import cloud.oruto.core.input.StylusTool;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.widgets.ScrollBarPolicy;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.widgets.TextField;
import cloud.oruto.widgets.collection.CellCoord;
import cloud.oruto.widgets.collection.ColumnPin;
import cloud.oruto.widgets.collection.SortDirection;
import cloud.oruto.widgets.collection.SortSpec;
import cloud.oruto.widgets.collection.TableColumn;
import cloud.oruto.widgets.collection.VirtualTable;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.Themes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Tests for Slice 34B VirtualTable upgrades: pinned columns, visibility, drag-reorder,
/// double-click auto-fit, multi-column sort, inline editing with OrderLock, and dual scrollbars.
@NotNullByDefault
final class VirtualTable34BTest {
    /// Mutable test row value.
    @NotNullByDefault
    private record Item(String id, String group, int score, String note) {}

    /// Sends a mouse pointer event with explicit timestamp and modifier mask.
    private static void pointer(HeadlessTestPlatform host, PointerAction action, float x, float y,
                                int modifiers, long timestampNanos) {
        var ui = host.runtime();
        int button = action == PointerAction.DOWN || action == PointerAction.UP ? 1 : 0;
        int buttons = action == PointerAction.DOWN || action == PointerAction.MOVE ? 1 : 0;
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, buttons, 0f, 0f, false, button, buttons, modifiers,
                timestampNanos, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Clicks once at the given coordinates and timestamp.
    private static void click(HeadlessTestPlatform host, float x, float y, int modifiers, long timestampNanos) {
        pointer(host, PointerAction.DOWN, x, y, modifiers, timestampNanos);
        pointer(host, PointerAction.UP, x, y, modifiers, timestampNanos);
    }

    /// Finds the committed world bounds of the first header matching {@code title}.
    private static Rect headerBounds(HeadlessTestPlatform host, String title) {
        var node = requireNonNull(host.findByRoleAndName(SemanticRole.COLUMN_HEADER, title),
                "Missing header: " + title);
        return node.bounds();
    }

    /// Verifies left/right pinned columns stay anchored while center columns scroll and hit-test properly.
    @Test void pinnedColumnsStayAnchoredAndHitTest() {
        var rows = Signal.of(List.of(
                new Item("r1", "A", 10, "one"),
                new Item("r2", "B", 20, "two")));
        var columns = List.of(
                new TableColumn<Item>("id", "ID", 80, 50, 150, true,
                        Comparator.comparing(Item::id),
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain()))
                        .withPin(ColumnPin.LEFT),
                new TableColumn<Item>("c1", "Col1", 120, 60, 200, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain())),
                new TableColumn<Item>("c2", "Col2", 120, 60, 200, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain())),
                new TableColumn<Item>("c3", "Col3", 120, 60, 200, true, null,
                        (item, idx) -> TextWidget.bind(() -> String.valueOf(item.get().score())).fonts(TestFonts.chain())),
                new TableColumn<Item>("status", "Status", 70, 50, 140, true,
                        Comparator.comparingInt(Item::score),
                        (item, idx) -> TextWidget.bind(() -> "OK").fonts(TestFonts.chain()))
                        .withPin(ColumnPin.RIGHT));
        var table = new VirtualTable<>(rows, Item::id, columns);
        try (var host = HeadlessTestPlatform.create(new Size(300, 160), 1f, Color.WHITE)) {
            host.mount(table);
            assertEquals(0f, headerBounds(host, "ID").x(), 0.5f);
            assertEquals(230f, headerBounds(host, "Status").x(), 0.5f);

            // Scroll center horizontally; pinned columns must not move.
            table.scrollTo(150, 0);
            host.commit();
            assertEquals(0f, headerBounds(host, "ID").x(), 0.5f);
            assertEquals(230f, headerBounds(host, "Status").x(), 0.5f);

            // Click on right-pinned header sorts Status even when center is scrolled under it.
            click(host, 260, 15, 0, 10_000_000L);
            host.commit();
            assertEquals(new SortSpec("status", SortDirection.ASCENDING), table.sortSpec());

            // Runtime pin change updates zone immediately.
            table.pinColumn("c1", ColumnPin.LEFT);
            host.commit();
            assertEquals(ColumnPin.LEFT, table.columnPin("c1"));
            assertEquals(80f, headerBounds(host, "Col1").x(), 0.5f);
        }
    }

    /// Verifies column visibility, programmatic reorder, header drag-reorder, Escape cancel, and double-click auto-fit.
    @Test void visibilityReorderAutoFitAndEscapeCancel() {
        var rows = Signal.of(List.of(
                new Item("r1", "Alpha", 1, "Very wide sample content string"),
                new Item("r2", "Beta", 2, "Short")));
        var observedOrder = new AtomicReference<@Nullable List<String>>();
        var columns = List.of(
                new TableColumn<Item>("a", "A", 90, 60, 260, true,
                        Comparator.comparing(Item::id),
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain())),
                new TableColumn<Item>("b", "B", 90, 60, 260, true,
                        Comparator.comparing(Item::group),
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain())),
                new TableColumn<Item>("c", "C", 90, 60, 260, true,
                        Comparator.comparingInt(Item::score),
                        (item, idx) -> TextWidget.bind(() -> String.valueOf(item.get().score())).fonts(TestFonts.chain())));
        var table = new VirtualTable<>(rows, Item::id, columns)
                .onColumnOrderChange(observedOrder::set);
        try (var host = HeadlessTestPlatform.create(new Size(360, 160), 1f, Color.WHITE)) {
            host.mount(table);

            // Visibility toggle.
            table.setColumnVisible("c", false);
            host.commit();
            assertFalse(table.isColumnVisible("c"));
            assertEquals(Set.of("c"), table.hiddenColumns());
            table.setColumnVisible("c", true);
            host.commit();
            assertTrue(table.isColumnVisible("c"));

            // Programmatic reorder.
            table.reorderColumn("c", 0);
            host.commit();
            assertEquals(List.of("c", "a", "b"), table.columnOrder());
            assertEquals(List.of("c", "a", "b"), observedOrder.get());

            // Header drag-reorder: drag "c" (0..90) over "b" (180..270).
            pointer(host, PointerAction.DOWN, 40, 15, 0, 10_000_000L);
            pointer(host, PointerAction.MOVE, 240, 15, 0, 20_000_000L);
            pointer(host, PointerAction.UP, 240, 15, 0, 30_000_000L);
            host.commit();
            assertEquals(List.of("a", "b", "c"), table.columnOrder());

            // Escape cancels an active header drag-reorder without changing order.
            pointer(host, PointerAction.DOWN, 40, 15, 0, 100_000_000L);
            pointer(host, PointerAction.MOVE, 240, 15, 0, 110_000_000L);
            host.runtime().inputDispatcher().dispatch(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, 0, 120_000_000L));
            pointer(host, PointerAction.UP, 240, 15, 0, 130_000_000L);
            host.commit();
            assertEquals(List.of("a", "b", "c"), table.columnOrder());

            // Double-click resize grip on column "b" (right edge at 180) triggers auto-fit within [60, 260].
            float before = table.columnWidth("b");
            click(host, 178, 15, 0, 200_000_000L);
            click(host, 178, 15, 0, 320_000_000L);
            host.commit();
            float after = table.columnWidth("b");
            assertNotEquals(before, after);
            assertTrue(after >= 60f && after <= 260f);
        }
    }

    /// Verifies Shift+Click multi-column sorting and backwards compatibility of sortSpec/sortBy.
    @Test void multiColumnSortingAndTieBreaking() {
        var rows = Signal.of(List.of(
                new Item("1", "B", 20, ""),
                new Item("2", "A", 30, ""),
                new Item("3", "A", 10, ""),
                new Item("4", "B", 5, "")));
        var columns = List.of(
                new TableColumn<Item>("group", "Group", 100, 60, 180, true,
                        Comparator.comparing(Item::group),
                        (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain())),
                new TableColumn<Item>("score", "Score", 100, 60, 180, true,
                        Comparator.comparingInt(Item::score),
                        (item, idx) -> TextWidget.bind(() -> String.valueOf(item.get().score())).fonts(TestFonts.chain())));
        var table = new VirtualTable<>(rows, Item::id, columns);
        try (var host = HeadlessTestPlatform.create(new Size(300, 200), 1f, Color.WHITE)) {
            host.mount(table);

            // Single-column sort on Group -> ASC
            click(host, 40, 15, 0, 10_000_000L);
            host.commit();
            assertEquals(1, table.sortSpecs().size());
            assertEquals(new SortSpec("group", SortDirection.ASCENDING), table.sortSpec());

            // Shift+Click Score -> secondary ASC tie-break
            click(host, 140, 15, KeyEvent.SHIFT, 200_000_000L);
            host.commit();
            assertEquals(2, table.sortSpecs().size());
            assertEquals(List.of("3", "2", "4", "1"), table.visualKeys());

            // Shift+Click Score again -> secondary DESC
            click(host, 140, 15, KeyEvent.SHIFT, 400_000_000L);
            host.commit();
            assertEquals(List.of("2", "3", "1", "4"), table.visualKeys());

            // Shift+Click Score again -> removes secondary sort
            click(host, 140, 15, KeyEvent.SHIFT, 600_000_000L);
            host.commit();
            assertEquals(1, table.sortSpecs().size());

            // Backwards-compatible sortBy(SortSpec)
            table.sortBy(new SortSpec("score", SortDirection.DESCENDING));
            host.commit();
            assertEquals(List.of("2", "1", "3", "4"), table.visualKeys());
        }
    }

    /// Verifies inline editing with automatic OrderLock, Enter commit, Escape cancel, and Tab/Shift+Tab cycling.
    @Test void inlineEditingOrderLockCommitCancelAndTabNavigation() {
        var data = List.of(
                new Item("r1", "A", 10, "first"),
                new Item("r2", "B", 20, "second"));
        var rows = Signal.of(data);
        var committed = new HashMap<String, String>();
        var commits = new AtomicInteger();

        var editorCol = new TableColumn<Item>("note", "Note", 120, 80, 200, true,
                Comparator.comparing(Item::note),
                (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain()))
                .withEditor(ctx -> {
                    var draft = Signal.of(ctx.rowValue().note());
                    ctx.onCommit(() -> {
                        commits.incrementAndGet();
                        committed.put(ctx.rowKey().toString(), draft.peek());
                    });
                    return TextField.controlled(draft, draft::set);
                });
        var idCol = new TableColumn<Item>("id", "ID", 80, 60, 140, true,
                Comparator.comparing(Item::id),
                (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain()));
        var groupCol = new TableColumn<Item>("group", "Group", 90, 60, 140, true, null,
                (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain()))
                .withEditor(ctx -> {
                    var draft = Signal.of(ctx.rowValue().group());
                    ctx.onCommit(() -> committed.put(ctx.rowKey() + ":g", draft.peek()));
                    return TextField.controlled(draft, draft::set);
                });
        var table = new VirtualTable<>(rows, Item::id, List.of(idCol, groupCol, editorCol))
                .sortBy(new SortSpec("note", SortDirection.ASCENDING));
        try (var host = HeadlessTestPlatform.create(new Size(360, 180), 1f, Color.WHITE)) {
            host.mount(table);

            // Double-click non-editable column "id" does nothing.
            click(host, 40, 48, 0, 10_000_000L);
            click(host, 40, 48, 0, 100_000_000L);
            host.commit();
            assertNull(table.editingCell());

            // Double-click editable cell ("r1", "note") enters edit mode and holds OrderLock.
            click(host, 220, 48, 0, 500_000_000L);
            click(host, 220, 48, 0, 600_000_000L);
            host.commit();
            assertEquals(new CellCoord("r1", "note"), table.editingCell());

            // Background reorder is deferred by edit OrderLock.
            rows.set(List.of(new Item("r1", "A", 10, "zzz"), new Item("r2", "B", 20, "aaa")));
            host.commit();
            assertTrue(table.hasPendingReorder());
            assertEquals(List.of("r1", "r2"), table.visualKeys());

            // Escape cancels without committing and releases OrderLock so deferred sort runs.
            host.pressKey(PhysicalKey.ESCAPE, 0, null);
            host.commit();
            assertNull(table.editingCell());
            assertEquals(0, commits.get());
            assertFalse(table.hasPendingReorder());
            assertEquals(List.of("r2", "r1"), table.visualKeys());

            // F2 starts editing on first visible editable cell of selected row ("r1", "group").
            table.selection().selectSingle("r1");
            host.pressKey(PhysicalKey.F2, 0, null);
            host.commit();
            assertEquals(new CellCoord("r1", "group"), table.editingCell());

            // Tab commits "group" and advances to "note" on the same row.
            host.pressKey(PhysicalKey.TAB, 0, null);
            host.commit();
            assertEquals(new CellCoord("r1", "note"), table.editingCell());
            assertTrue(committed.containsKey("r1:g"));

            // Shift+Tab retreats back to "group".
            host.pressKey(PhysicalKey.TAB, KeyEvent.SHIFT, null);
            host.commit();
            assertEquals(new CellCoord("r1", "group"), table.editingCell());

            // Enter commits and exits edit mode.
            host.pressKey(PhysicalKey.ENTER, 0, null);
            host.commit();
            assertNull(table.editingCell());
        }
    }

    /// Verifies dual-axis interactive overlay scrollbars, paging, NEVER policy, and theme/unmount safety.
    @Test void dualAxisScrollBarsAndThemeUnmountSafety() {
        var data = new ArrayList<Item>();
        for (int i = 0; i < 40; i++) data.add(new Item("r" + i, "G" + i, i, "Note " + i));
        var rows = Signal.of(List.copyOf(data));
        var columns = List.of(
                new TableColumn<Item>("id", "ID", 140, 80, 220, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().id()).fonts(TestFonts.chain())),
                new TableColumn<Item>("group", "Group", 160, 80, 220, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().group()).fonts(TestFonts.chain())),
                new TableColumn<Item>("note", "Note", 180, 80, 260, true, null,
                        (item, idx) -> TextWidget.bind(() -> item.get().note()).fonts(TestFonts.chain()))
                        .withEditor(ctx -> TextField.of(ctx.rowValue().note())));

        for (Theme theme : new Theme[]{Themes.light(), Themes.dark(), Themes.highContrast()}) {
            var table = new VirtualTable<>(rows, Item::id, columns);
            try (var host = HeadlessTestPlatform.create(new Size(300, 160), 1f, Color.WHITE)) {
                host.mount(new EnvironmentProvider(
                        cloud.oruto.core.environment.Environment.empty().with(Theme.KEY, theme), table));

                // Click vertical track below thumb to page down.
                click(host, 296, 130, 0, 10_000_000L);
                host.commit();
                assertTrue(table.scrollY() > 0d);

                // Click horizontal track right of thumb to page right without selecting rows.
                table.selection().clear();
                click(host, 260, 156, 0, 200_000_000L);
                host.commit();
                assertTrue(table.scrollX() > 0d);
                assertTrue(table.selection().selectedKeys().peek().isEmpty());

                // NEVER hides and disables scrollbar hits.
                table.scrollBarPolicy(ScrollBarPolicy.NEVER);
                host.commit();
                assertNotNull(host.runtime().lastScene());

                // Unmounting while editing leaves no exceptions.
                table.startEditing("r0", "note");
                host.commit();
                assertNotNull(table.editingCell());
            }
        }
    }
}
