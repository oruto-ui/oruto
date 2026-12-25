package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.dnd.DragDataKey;
import cloud.oruto.core.dnd.DragPreview;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.AnchorGravity;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.core.widgets.VirtualList;
import cloud.oruto.i18n.LocaleFormatter;
import cloud.oruto.scene.Brush;
import cloud.oruto.text.WritingMode;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.Badge;
import cloud.oruto.widgets.BadgeVariant;
import cloud.oruto.widgets.CheckState;
import cloud.oruto.widgets.Checkbox;
import cloud.oruto.widgets.ContextMenu;
import cloud.oruto.widgets.Draggable;
import cloud.oruto.widgets.DropIndicator;
import cloud.oruto.widgets.DropZone;
import cloud.oruto.widgets.MenuItem;
import cloud.oruto.widgets.Popover;
import cloud.oruto.widgets.PopoverPlacement;
import cloud.oruto.widgets.SplitOrientation;
import cloud.oruto.widgets.SplitPane;
import cloud.oruto.widgets.SplitPaneItem;
import cloud.oruto.widgets.TabItem;
import cloud.oruto.widgets.Tabs;
import cloud.oruto.widgets.TextField;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.collection.ColumnPin;
import cloud.oruto.widgets.collection.TableColumn;
import cloud.oruto.widgets.collection.TreeDataSource;
import cloud.oruto.widgets.collection.VirtualGrid;
import cloud.oruto.widgets.collection.VirtualTable;
import cloud.oruto.widgets.collection.VirtualTree;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Full-height virtualized collections workspace with a 25,000-item explorer and live event stream.
@NotNullByDefault
final class CollectionsPage {
    /// Typed drag payload key shared by Kanban task cards and columns.
    private static final DragDataKey<GalleryState.TaskCard> TASK_CARD_KEY = DragDataKey.of("kanban-task");

    /// Utility container only.
    private CollectionsPage() {}

    /// Builds the full-height Collections page (mounted without an outer ScrollView).
    static Widget build(GalleryState state) {
        var m = state.messages();
        var countBadge = GalleryComponents.boundText(() -> {
            int visible = state.filteredEntries.get().size();
            int selected = state.catalogGridView.get()
                    ? state.gridSelection.selectedKeys().get().size()
                    : state.tableSelection.selectedKeys().get().size();
            return m.coCount(visible, GalleryState.CATALOG_SIZE, selected);
        }, 12f, 500, true).maxLines(1);

        var header = GalleryComponents.pageHeader(m.coTitle(), null, countBadge);
        var tabs = Tabs.of(List.of(
                TabItem.of(0, m.coTabExplorer(), () -> explorerTab(state)),
                TabItem.of(1, m.coTabStream(), () -> streamTab(state)),
                TabItem.of(2, m.coTabBoard(), () -> boardTab(state))), 0);

        return Box.create().style(s -> s.paddingInline(24f).paddingBlock(18f)).child(
                Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(header, FlexItem.grow(1).applyTo(tabs)));
    }

    /// Builds Tab 0: searchable 25,000-item catalog with Tree, Table/Grid switch, and Detail Inspector.
    private static Widget explorerTab(GalleryState state) {
        var m = state.messages();
        var search = GalleryComponents.styledInput(
                TextInput.controlled(state.catalogSearch, state.catalogSearch::set));
        search.semanticName(m.coSearch());

        var viewSwitch = Row.create().gap(6f).children(
                new GalleryComponents.FilterChip(Signal.computed(() -> !state.catalogGridView.get()),
                        m.coViewTable(), () -> state.catalogGridView.set(false), GalleryIcons.Icon.TABLE),
                new GalleryComponents.FilterChip(state.catalogGridView,
                        m.coViewGrid(), () -> state.catalogGridView.set(true), GalleryIcons.Icon.GRID));

        var starBtn = ActionButton.of(m.coStar(), () -> {
            @Nullable var entry = selectedEntry(state);
            if (entry != null) state.toggleStar(entry.id());
        }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);

        var clearBtn = ActionButton.of(m.clear(), () -> {
            state.gridSelection.clear();
            state.tableSelection.clear();
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        var tree = new VirtualTree<>(new FolderTree(m), 30, 30, 30, state.treeSelection);
        var treePane = Box.create().style(s -> s.paddingInline(6f).paddingBlock(8f))
                .child(Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.fieldLabel(m.coFolders()),
                                FlexItem.grow(1).applyTo(new FolderSync(state, tree))));

        var table = new VirtualTable<>(state.filteredEntries, GalleryState.CatalogEntry::id, List.of(
                new TableColumn<GalleryState.CatalogEntry>("name", m.coColName(), 192, 120, 340, true,
                        Comparator.comparing(GalleryState.CatalogEntry::name),
                        (item, index) -> TextWidget.bind(() -> {
                            var e = item.get();
                            boolean starred = state.starredIds.get().contains(e.id());
                            return (starred ? "\u2605 " : "") + e.name();
                        }).maxLines(1))
                        .withPin(ColumnPin.LEFT),
                new TableColumn<>("module", m.coColModule(), 180, 120, 260, true,
                        Comparator.comparing(GalleryState.CatalogEntry::module),
                        (item, index) -> TextWidget.bind(() -> item.get().module()).maxLines(1)),
                new TableColumn<GalleryState.CatalogEntry>("owner", m.coColOwner(), 140, 96, 220, true,
                        Comparator.comparing(state::ownerOf),
                        (item, index) -> TextWidget.bind(() -> {
                            state.ownerRevision.get();
                            return state.ownerOf(item.get());
                        }).maxLines(1))
                        .withEditor(ctx -> {
                            var draft = Signal.of(state.ownerOf(ctx.rowValue()));
                            ctx.onCommit(() -> state.setOwner(ctx.rowValue().id(), draft.peek()));
                            return TextField.controlled(draft, draft::set).size(ControlSize.S);
                        }),
                new TableColumn<>("footprint", m.coColFootprint(), 96, 68, 160, true,
                        Comparator.comparingInt(GalleryState.CatalogEntry::footprintKb),
                        (item, index) -> TextWidget.bind(() -> item.get().footprintKb() + " KiB").maxLines(1)),
                new TableColumn<>("latency", m.coColLatency(), 96, 64, 160, true,
                        Comparator.comparingDouble(GalleryState.CatalogEntry::latencyMs),
                        (item, index) -> TextWidget.bind(() -> String.format(m.locale(), "%.2f ms", item.get().latencyMs())).maxLines(1)),
                new TableColumn<GalleryState.CatalogEntry>("status", m.coColStatus(), 96, 72, 160, true,
                        Comparator.comparing(GalleryState.CatalogEntry::status),
                        (item, index) -> TextWidget.bind(() -> item.get().status()).maxLines(1))
                        .withPin(ColumnPin.RIGHT)),
                32, state.tableSelection);

        var columnsMenuOpen = Signal.ofBoolean(false);
        var columnsBtn = Popover.controlled(
                ActionButton.of(m.coColumns(), columnsMenuOpen::toggle)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                columnsMenuOpen,
                columnsMenuOpen::set,
                () -> columnsPopoverContent(state, table, columnsMenuOpen))
                .placement(PopoverPlacement.BOTTOM_END)
                .padding(10, 10);

        var toolbar = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                state.vertical() ? Box.create().size(38f, 180f).child(search)
                        : FlexItem.grow(1).applyTo(search),
                viewSwitch, columnsBtn, starBtn, clearBtn);

        var tableMenu = new ContextMenu(table, List.of(
                new MenuItem(m.coStar(), "", false, () -> {
                    @Nullable var entry = selectedEntry(state);
                    if (entry != null) state.toggleStar(entry.id());
                }),
                MenuItem.separator(),
                new MenuItem(m.coClearSel(), "", false, state.tableSelection::clear)));

        var grid = new VirtualGrid<>(state.filteredEntries, GalleryState.CatalogEntry::id,
                (item, index) -> gridTile(state, item),
                172f, 74f, 10f, 10f, 0, 0f, 48, state.gridSelection);
        var gridMenu = new ContextMenu(Box.create().style(s -> s.paddingInline(10f).paddingBlock(10f)).child(grid), List.of(
                new MenuItem(m.coStar(), "", false, () -> {
                    @Nullable var entry = selectedEntry(state);
                    if (entry != null) state.toggleStar(entry.id());
                }),
                MenuItem.separator(),
                new MenuItem(m.coClearSel(), "", false, state.gridSelection::clear)));

        var centerPane = Switch.of(state.catalogGridView, isGrid -> isGrid ? gridMenu : tableMenu);
        var inspector = inspectorPane(state);

        var split = SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                new SplitPaneItem(GalleryComponents.subtlePanel(treePane), 178f, Float.POSITIVE_INFINITY, 0.21f, false),
                new SplitPaneItem(borderedSurface(centerPane), 320f, Float.POSITIVE_INFINITY, 0.58f, false),
                new SplitPaneItem(inspector, 186f, Float.POSITIVE_INFINITY, 0.21f, true)));

        var body = new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), split);
        return Box.create().style(s -> s.paddingBlock(12f)).child(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(toolbar, FlexItem.grow(1).applyTo(body)));
    }

    /// Builds the Columns popover allowing visibility toggling, pin cycling, and layout reset.
    private static Widget columnsPopoverContent(GalleryState state,
                                                VirtualTable<GalleryState.CatalogEntry> table,
                                                cloud.oruto.base.reactive.BooleanSignal open) {
        var m = state.messages();
        record ColMeta(String id, String label, ColumnPin defaultPin, float defaultWidth) {}
        var metas = List.of(
                new ColMeta("name", m.coColName(), ColumnPin.LEFT, 192f),
                new ColMeta("module", m.coColModule(), ColumnPin.NONE, 180f),
                new ColMeta("owner", m.coColOwner(), ColumnPin.NONE, 140f),
                new ColMeta("footprint", m.coColFootprint(), ColumnPin.NONE, 96f),
                new ColMeta("latency", m.coColLatency(), ColumnPin.NONE, 96f),
                new ColMeta("status", m.coColStatus(), ColumnPin.RIGHT, 96f));
        var rows = new java.util.ArrayList<Widget>(metas.size() + 2);
        for (var meta : metas) {
            var visible = Signal.of(table.isColumnVisible(meta.id()) ? CheckState.CHECKED : CheckState.UNCHECKED);
            var pin = Signal.of(table.columnPin(meta.id()));
            var check = Checkbox.controlled(meta.label(), visible, next -> {
                visible.set(next);
                table.setColumnVisible(meta.id(), next == CheckState.CHECKED);
            });
            var pinBtn = Switch.of(pin, p -> ActionButton.of(switch (p) {
                case LEFT -> m.coPinLeft();
                case RIGHT -> m.coPinRight();
                case NONE -> m.coPinNone();
            }, () -> {
                ColumnPin next = switch (p) {
                    case NONE -> ColumnPin.LEFT;
                    case LEFT -> ColumnPin.RIGHT;
                    case RIGHT -> ColumnPin.NONE;
                };
                pin.set(next);
                table.pinColumn(meta.id(), next);
            }).size(ControlSize.S).controlStyle(ControlStyle.QUIET));
            rows.add(Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexItem.grow(1).applyTo(check), pinBtn));
        }
        rows.add(ActionButton.of(m.coColumnsReset(), () -> {
            int centerIdx = 0;
            for (var meta : metas) {
                table.setColumnVisible(meta.id(), true);
                table.pinColumn(meta.id(), meta.defaultPin());
                table.resizeColumn(meta.id(), meta.defaultWidth());
            }
            for (var meta : metas) {
                if (meta.defaultPin() == ColumnPin.NONE) {
                    table.reorderColumn(meta.id(), centerIdx++);
                }
            }
            table.sortBy(List.of());
            open.set(false);
        }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE));
        return Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rows.toArray(Widget[]::new));
    }

    /// Builds Tab 2: interactive drag-and-drop Kanban task board supporting cross-column moves and reordering.
    private static Widget boardTab(GalleryState state) {
        var m = state.messages();
        var toolbar = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(m.coBoardHint(), 12.5f, 400, true).maxLines(2)),
                ActionButton.of(m.coBoardReset(), state::resetKanban)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE));

        var columns = Flex.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(kanbanColumn(state, 0, m.coBoardBacklog())),
                FlexItem.grow(1).applyTo(kanbanColumn(state, 1, m.coBoardProgress())),
                FlexItem.grow(1).applyTo(kanbanColumn(state, 2, m.coBoardDone())));

        var body = new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), columns);
        return Box.create().style(s -> s.paddingBlock(12f)).child(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(toolbar, FlexItem.grow(1).applyTo(body)));
    }

    /// Builds a single drop-accepting Kanban column.
    private static Widget kanbanColumn(GalleryState state, int columnIndex, String title) {
        var m = state.messages();
        var listSignal = state.kanbanColumn(columnIndex);
        var header = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.text(title, 13f, 600, false).maxLines(1),
                FlexItem.grow(1).applyTo(Box.create()),
                GalleryComponents.badge(() -> String.valueOf(listSignal.get().size()),
                        columnIndex == 2 ? GalleryComponents.Tone.POSITIVE
                                : columnIndex == 1 ? GalleryComponents.Tone.ACCENT
                                : GalleryComponents.Tone.NEUTRAL));

        var cardsView = Switch.of(listSignal, items -> {
            if (items.isEmpty()) {
                return Box.create().style(s -> s.paddingBlock(24f).paddingInline(12f)).child(
                        GalleryComponents.text(m.coBoardEmpty(), 12f, 400, true).maxLines(1));
            }
            var children = new java.util.ArrayList<Widget>(items.size());
            for (var card : items) {
                children.add(kanbanCard(state, columnIndex, card));
            }
            return Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(children.toArray(Widget[]::new));
        });

        var inner = Box.create().style(s -> s.paddingInline(12f).paddingBlock(12f)).child(
                Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(header, FlexItem.grow(1).applyTo(cardsView)));

        var dropColumn = DropZone.of(inner, TASK_CARD_KEY)
                .cornerRadius(10f)
                .indicator(DropIndicator.INSIDE)
                .onDrop((card, event) -> state.moveTask(card.id(), columnIndex, null));

        var frame = Box.create().child(dropColumn);
        frame.style(s -> s.rounded(10f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(frame.environment()).palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(frame.environment()).palette().borderSubtle()));
        return frame;
    }

    /// Builds a draggable Kanban task card that also accepts reordering drops before or after itself.
    private static Widget kanbanCard(GalleryState state, int columnIndex, GalleryState.TaskCard card) {
        var content = Box.create().child(
                Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.START).children(
                        GalleryComponents.text(card.title(), 12.5f, 600, false).maxLines(2),
                        Badge.of(card.tag()).variant(BadgeVariant.SOFT)));
        content.style(s -> s.paddingInline(12f).paddingBlock(10f).rounded(8f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(content.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(content.environment()).palette().borderSubtle()));

        var draggable = Draggable.of(content, TASK_CARD_KEY, card)
                .preview(DragPreview.label(card.title()));

        return DropZone.of(draggable, TASK_CARD_KEY)
                .cornerRadius(8f)
                .highlightWhileOver(false)
                .accept(event -> {
                    @Nullable var dragged = event.payload().get(TASK_CARD_KEY);
                    return dragged != null && !dragged.id().equals(card.id());
                })
                .indicatorResolver(event -> event.localY() < event.targetBounds().height() * 0.5f
                        ? DropIndicator.BEFORE : DropIndicator.AFTER)
                .onDrop((dragged, event) -> {
                    boolean before = event.localY() < event.targetBounds().height() * 0.5f;
                    @Nullable String beforeId = card.id();
                    if (!before) {
                        var current = state.kanbanColumn(columnIndex).peek();
                        beforeId = null;
                        for (int i = 0; i < current.size() - 1; i++) {
                            if (current.get(i).id().equals(card.id())) {
                                beforeId = current.get(i + 1).id();
                                break;
                            }
                        }
                    }
                    state.moveTask(dragged.id(), columnIndex, beforeId);
                });
    }

    /// Builds Tab 1: end-anchored live telemetry stream backed by VirtualList.
    private static Widget streamTab(GalleryState state) {
        var m = state.messages();
        var list = new VirtualList<>(state.streamEvents, GalleryState.StreamEvent::seq,
                (item, index) -> streamRow(item), 42f, 120f, 32, AnchorGravity.END);

        var autoTicker = new StreamAutoTicker(state);
        var toolbar = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of(m.coStreamAdd1(), () -> state.appendStreamEvents(1))
                        .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                ActionButton.of(m.coStreamAdd50(), () -> state.appendStreamEvents(50))
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ToggleSwitch.controlled(m.coStreamAuto(), state.streamAuto, state.streamAuto::set),
                ActionButton.of(m.coStreamTop(), () -> list.scrollTo(0))
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of(m.coStreamBottom(), () -> list.scrollTo(Double.MAX_VALUE / 4))
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of(m.clear(), state::clearStream)
                        .size(ControlSize.S).variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.QUIET),
                FlexItem.grow(1).applyTo(Box.create()),
                GalleryComponents.badge(() -> m.coStreamTotal(state.streamEvents.get().size()),
                        GalleryComponents.Tone.INFORMATIVE),
                autoTicker);

        var hint = GalleryComponents.text(m.coStreamHint(), 12f, 400, true).maxLines(1);
        var listFrame = borderedSurface(new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), list));

        return Box.create().style(s -> s.paddingBlock(12f)).child(
                Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(toolbar, hint, FlexItem.grow(1).applyTo(listFrame)));
    }

    /// Renders a single variable-height row inside the live VirtualList event stream.
    private static Widget streamRow(ReadableSignal<GalleryState.StreamEvent> item) {
        var levelBadge = GalleryComponents.badge(() -> item.get().level(), GalleryComponents.Tone.INFORMATIVE);
        var timeText = GalleryComponents.boundText(() -> item.get().timestamp(), 11.5f, 500, true).maxLines(1);
        var sourceText = GalleryComponents.boundText(() -> item.get().source(), 11.5f, 600, false).maxLines(1);
        var msgText = GalleryComponents.boundText(() -> item.get().message(), 12.5f, 400, false).maxLines(2);
        var row = Box.create().child(
                Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(timeText, levelBadge, sourceText, FlexItem.grow(1).applyTo(msgText)));
        row.style(s -> s.paddingInline(12f).paddingBlock(8f).borderWidth(1f)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(row.environment()).palette().borderSubtle()));
        return row;
    }

    /// Builds the collapsible right-hand Spectrum 2 detail inspector bound to the active selection.
    private static Widget inspectorPane(GalleryState state) {
        var m = state.messages();
        var content = Switch.of(Signal.computed(() -> selectedEntry(state)), entry -> {
            if (entry == null) {
                return GalleryComponents.text(m.coEmptySel(), 12.5f, 400, true).maxLines(3);
            }
            boolean starred = state.starredIds.peek().contains(entry.id());
            return Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    GalleryComponents.text(entry.name(), 15f, 600, false).maxLines(2),
                    Flex.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.START)
                            .children(GalleryComponents.staticBadge(entry.status(), GalleryComponents.Tone.POSITIVE)),
                    GalleryComponents.divider(false),
                    detailRow(m.coColModule(), entry.module()),
                    detailRow(m.coColCategory(), folderLabel(entry.folder(), m)),
                    detailRow(m.coColFootprint(), LocaleFormatter.formatInteger(m.locale(), entry.footprintKb()) + " KiB"),
                    detailRow(m.coColLatency(), String.format(m.locale(), "%.2f ms", entry.latencyMs())),
                    GalleryComponents.divider(false),
                    ActionButton.of(starred ? m.coStarred() : m.coStar(), () -> state.toggleStar(entry.id()))
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of(m.ctCtxCopy(), () -> state.notifyUser(m.coCopiedMsg(entry.name())))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET));
        });
        return GalleryComponents.subtlePanel(
                Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.fieldLabel(m.coInspector()), content));
    }

    /// Creates a clean key-value line in the catalog detail inspector.
    private static Widget detailRow(String key, String value) {
        return Flex.create(FlexDirection.BLOCK).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.text(key, 11f, 500, true).maxLines(1),
                GalleryComponents.text(value, 12.5f, 600, false).maxLines(2));
    }

    /// Wraps a full-height collection surface in a crisp 1px rounded Spectrum 2 frame.
    private static Box borderedSurface(Widget content) {
        var box = Box.create().clipContent(true).child(content);
        box.style(s -> s.rounded(12f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().borderSubtle()));
        return box;
    }

    /// Creates a folder filter chip syncing both the query signal and VirtualTree selection.
    private static Widget folderChip(GalleryState state, String key, String label) {
        return new GalleryComponents.FilterChip(
                Signal.computed(() -> key.equals(state.catalogFolder.get())),
                label,
                () -> {
                    state.catalogFolder.set(key);
                    state.treeSelection.selectSingle(key);
                });
    }

    /// Renders one virtualized marquee-selectable tile inside VirtualGrid.
    private static Widget gridTile(GalleryState state, ReadableSignal<GalleryState.CatalogEntry> item) {
        var dot = Box.create().size(8f, 8f);
        dot.style(s -> s.rounded(999f).bind(StyleKey.BACKGROUND, () -> {
            var p = Theme.from(dot.environment()).palette();
            return Brush.solid(switch (item.get().category()) {
                case "UI" -> p.accent();
                case "Graphics" -> p.positive();
                case "Text" -> p.notice();
                default -> p.informative();
            });
        }));
        var title = GalleryComponents.boundText(() -> {
            var e = item.get();
            return (state.starredIds.get().contains(e.id()) ? "\u2605 " : "") + e.name();
        }, 12.5f, 600, false).maxLines(1);
        var meta = GalleryComponents.boundText(() -> item.get().module(), 11f, 400, true).maxLines(1);
        var tile = Box.create().child(
                Flex.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        Row.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(dot, FlexItem.grow(1).applyTo(title)),
                        meta));
        tile.style(s -> s.rounded(8f).paddingInline(10f).paddingBlock(10f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(tile.environment()).palette();
                    return Brush.solid(state.gridSelection.isSelected(item.get().id())
                            ? p.selectionFill() : p.surfaceSubtle());
                })
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var p = Theme.from(tile.environment()).palette();
                    return state.gridSelection.isSelected(item.get().id()) ? p.accent() : p.borderSubtle();
                }));
        return tile;
    }

    /// Resolves the currently highlighted entry across table or grid view.
    private static @Nullable GalleryState.CatalogEntry selectedEntry(GalleryState state) {
        var list = state.filteredEntries.get();
        if (list.isEmpty()) return null;
        Set<Object> active = state.catalogGridView.get()
                ? state.gridSelection.selectedKeys().get()
                : state.tableSelection.selectedKeys().get();
        for (Object key : active) {
            if (key instanceof Integer id) {
                @Nullable var entry = state.findEntry(id);
                if (entry != null && list.contains(entry)) return entry;
            }
        }
        return list.getFirst();
    }

    /// Localizes top-level category labels without altering filter keys.
    private static String categoryLabel(String key, StudioMessages m) {
        return switch (key) {
            case "UI" -> m.coUi();
            case "Graphics" -> m.coGraphics();
            case "Text" -> m.coText();
            case "Platform" -> m.coPlatform();
            default -> key;
        };
    }

    /// Localizes tree folder keys while preserving stable selection IDs.
    private static String folderLabel(String key, StudioMessages m) {
        return switch (key) {
            case "All" -> m.coAll();
            case "Starred" -> m.coStarred();
            case "UI" -> m.coUi();
            case "Graphics" -> m.coGraphics();
            case "Text" -> m.coText();
            case "Platform" -> m.coPlatform();
            case "UI / Components" -> m.coUi() + " / " + m.coFolderComponents();
            case "UI / Controls" -> m.coUi() + " / " + m.coFolderControls();
            case "UI / Layout" -> m.coUi() + " / " + m.coFolderLayout();
            case "Graphics / Shader IR" -> m.coGraphics() + " / " + m.coFolderShaders();
            case "Graphics / Sparse Strips" -> m.coGraphics() + " / " + m.coFolderRaster();
            case "Text / Fonts" -> m.coText() + " / " + m.coFolderFonts();
            case "Text / Shaping" -> m.coText() + " / " + m.coFolderShaping();
            case "Platform / Desktop Hosts" -> m.coPlatform() + " / " + m.coFolderHosts();
            case "Platform / Shared Textures" -> m.coPlatform() + " / " + m.coFolderInterop();
            default -> key;
        };
    }

    /// Syncs VirtualTree selection changes back into GalleryState.catalogFolder.
    @NotNullByDefault
    private static final class FolderSync extends Component {
        /// Shared gallery state.
        private final GalleryState state;
        /// Backed folder tree widget.
        private final VirtualTree<FolderNode> tree;

        /// Binds the sync wrapper to the tree widget.
        FolderSync(GalleryState state, VirtualTree<FolderNode> tree) {
            this.state = state;
            this.tree = tree;
        }

        /// Expands initial branches and mirrors tree selection updates.
        @Override
        protected Widget build(BuildContext cx) {
            cx.runtime().scheduleAfterCommit(() -> {
                if (tree.isMounted() && tree.expandedKeys().peek().isEmpty()) {
                    tree.setExpanded("UI", true);
                    tree.setExpanded("Graphics", true);
                }
            });
            cx.scope().effect(() -> {
                var keys = state.treeSelection.selectedKeys().get();
                if (!keys.isEmpty() && keys.iterator().next() instanceof String key
                        && !key.equals(state.catalogFolder.peek())) {
                    cx.runtime().scheduleAfterCommit(() -> {
                        if (!key.equals(state.catalogFolder.peek())) state.catalogFolder.set(key);
                    });
                }
            });
            return tree;
        }
    }

    /// Lightweight zero-size ticker appending one stream event every 500 ms when Auto-Stream is active.
    @NotNullByDefault
    private static final class StreamAutoTicker extends Widget implements FrameTicker {
        /// Shared gallery state.
        private final GalleryState state;
        /// Timestamp of the last emitted stream event.
        private long lastEmitNanos;

        /// Binds the ticker to streamAuto state.
        StreamAutoTicker(GalleryState state) {
            this.state = state;
            focusable(false);
        }

        /// Registers the ticker while the Live Stream tab is mounted.
        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                if (!state.streamAuto.get()) lastEmitNanos = 0L;
            });
        }

        /// Active only while Auto-Stream is enabled.
        @Override
        public boolean isActive() {
            return state.streamAuto.peek();
        }

        /// Emits one new event roughly every half second.
        @Override
        public void tick(long nanos) {
            if (!state.streamAuto.peek()) return;
            if (lastEmitNanos == 0L || nanos - lastEmitNanos >= 500_000_000L) {
                lastEmitNanos = nanos;
                runtime().scheduleAfterCommit(() -> {
                    if (isMounted() && state.streamAuto.peek()) {
                        state.appendStreamEvents(1);
                        markDirty(DirtyDomain.PAINT);
                    }
                });
            }
        }
    }

    /// Localized tree node retaining a stable selection key.
    @NotNullByDefault
    private record FolderNode(String key, String label) {
        /// Supplies the rendered tree row label.
        @Override
        public String toString() {
            return label;
        }
    }

    /// Hierarchical folder source matching the generated catalog taxonomy.
    @NotNullByDefault
    private record FolderTree(StudioMessages messages) implements TreeDataSource<FolderNode> {
        /// Constructs a localized folder descriptor.
        private FolderNode node(String key) {
            return new FolderNode(key, folderLabel(key, messages));
        }

        /// Top-level filter nodes.
        @Override
        public @Unmodifiable List<FolderNode> roots() {
            return List.of(node("All"), node("Starred"), node("UI"), node("Graphics"), node("Text"), node("Platform"));
        }

        /// Stable selection key independent of UI language.
        @Override
        public String keyOf(FolderNode item) {
            return item.key();
        }

        /// Top-level categories expand into nested module folders.
        @Override
        public boolean hasChildren(FolderNode item) {
            return switch (item.key()) {
                case "UI", "Graphics", "Text", "Platform" -> true;
                default -> false;
            };
        }

        /// Returns sub-folders for each category.
        @Override
        public @Unmodifiable List<FolderNode> childrenOf(FolderNode item) {
            return switch (item.key()) {
                case "UI" -> List.of(node("UI / Components"), node("UI / Controls"), node("UI / Layout"));
                case "Graphics" -> List.of(node("Graphics / Shader IR"), node("Graphics / Sparse Strips"));
                case "Text" -> List.of(node("Text / Fonts"), node("Text / Shaping"));
                case "Platform" -> List.of(node("Platform / Desktop Hosts"), node("Platform / Shared Textures"));
                default -> List.of();
            };
        }
    }
}
