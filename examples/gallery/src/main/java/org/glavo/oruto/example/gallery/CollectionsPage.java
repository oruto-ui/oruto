package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.ReadableStageWidget;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragPreview;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItemWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.i18n.LocaleFormatter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.BadgeVariant;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ContextMenuWidget;
import org.glavo.oruto.widgets.DraggableWidget;
import org.glavo.oruto.widgets.DropIndicator;
import org.glavo.oruto.widgets.DropZoneWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.PopoverWidget;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.SearchFieldWidget;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPaneWidget;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.widgets.collection.ColumnPin;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.TreeDataSource;
import org.glavo.oruto.widgets.collection.VirtualGridWidget;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.glavo.oruto.widgets.collection.VirtualTreeWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.scene.tree.Scene;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Unified Data & Editing room hosting the 25k explorer, slivers, board/stream, code editor, and charts.
@NotNullByDefault
final class CollectionsPage {
    /// Typed drag payload key shared by Kanban task cards and columns.
    private static final DragDataKey<GalleryState.TaskCard> TASK_CARD_KEY = DragDataKey.of("kanban-task");

    /// Utility container only.
    private CollectionsPage() {}

    /// Builds the full-height Data & Editing workspace (mounted without an outer ScrollView).
    static Widget build(GalleryState state, EditorPage.FileActions files, DemoFonts fonts,
                        ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker,
                        Consumer<Scene> exportChart) {
        var m = state.messages();
        var statusBadge = GalleryComponents.boundText(() -> switch (state.dataTab.get()) {
            case GalleryState.DATA_TAB_EDITOR -> m.edRevBadge(state.documentRevision.get());
            case GalleryState.DATA_TAB_CHARTS -> m.chEyebrow();
            case GalleryState.DATA_TAB_WORKSPACE -> m.coStreamTotal(state.streamEvents.get().size());
            default -> {
                int visible = state.filteredEntries.get().size();
                int selected = state.catalogGridView.get()
                        ? state.gridSelection.selectedKeys().get().size()
                        : state.tableSelection.selectedKeys().get().size();
                yield m.coCount(visible, GalleryState.CATALOG_SIZE, selected);
            }
        }, 12f, 500, true).maxLines(1);

        var header = GalleryComponents.pageHeader(m.navData(), null, statusBadge);
        var tabs = TabsWidget.controlled(List.of(
                TabItem.of(GalleryState.DATA_TAB_EXPLORER, m.coTabExplorer(), () -> explorerTab(state)),
                TabItem.of(GalleryState.DATA_TAB_SLIVERS, m.coTabSlivers(), () -> borderedSurface(SliverFeed.build(state))),
                TabItem.of(GalleryState.DATA_TAB_WORKSPACE, m.coTabWorkspace(), () -> workspaceTab(state)),
                TabItem.of(GalleryState.DATA_TAB_EDITOR, m.navEditor(),
                        () -> EditorPage.embed(state, files, fonts, activeFontPicker, openFontPicker)),
                TabItem.of(GalleryState.DATA_TAB_CHARTS, m.navCharts(), () -> {
                    var scroll = org.glavo.oruto.core.widgets.ScrollViewWidget.of(
                            ReadableStageWidget.of(1160f, ChartsPage.embed(state, exportChart)).compact(false));
                    return state.vertical() ? scroll.fitHeight(true) : scroll.fitWidth(true);
                })),
                state.dataTab, state.dataTab::set);
        tabs.bar().testTag("collection-tabs");

        return BoxWidget.create().style(s -> s.paddingInline(22f).paddingBlock(16f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(header, FlexItemWidget.grow(1).applyTo(tabs)));
    }

    /// Hosts both the Kanban drag-and-drop board and the end-anchored live event stream behind one switcher.
    private static Widget workspaceTab(GalleryState state) {
        var m = state.messages();
        var switcher = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(0, m.coTabBoard()),
                        SegmentOption.of(1, m.coTabStream())),
                state.dataWorkspaceMode, state.dataWorkspaceMode::set).size(ControlSize.S);
        switcher.testTag("data.workspaceMode");
        var body = SwitchWidget.of(state.dataWorkspaceMode, mode -> mode == 0 ? boardTab(state) : streamTab(state));
        return BoxWidget.create().style(s -> s.paddingBlock(10f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(switcher, FlexItemWidget.grow(1).applyTo(BoxWidget.create())),
                                FlexItemWidget.grow(1).applyTo(body)));
    }

    /// Builds Tab 0: searchable 25,000-item catalog with Tree, Table/Grid switch, and Detail Inspector.
    private static Widget explorerTab(GalleryState state) {
        var m = state.messages();
        var panel = BoxWidget.create();
        var search = SearchFieldWidget.controlled(state.catalogSearch, state.catalogSearch::set)
                .placeholder(m.coSearch());
        search.input().semanticName(m.coSearch());

        var viewSwitch = SegmentedControlWidget.controlled(List.of(
                        SegmentOption.of(false, m.coViewTable()),
                        SegmentOption.of(true, m.coViewGrid())),
                state.catalogGridView, state.catalogGridView::set).size(ControlSize.S);
        viewSwitch.semanticName(m.coTabExplorer());

        var starBtn = ActionButtonWidget.of(m.coStar(), () -> {
            @Nullable var entry = selectedEntry(state);
            if (entry != null) state.toggleStar(entry.id());
        }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);

        var clearBtn = ActionButtonWidget.of(m.clear(), () -> {
            state.gridSelection.clear();
            state.tableSelection.clear();
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        var tree = new VirtualTreeWidget<>(new FolderTree(m), 30, 30, 30, state.treeSelection);
        var treePane = BoxWidget.create().style(s -> s.paddingInline(6f).paddingBlock(8f))
                .child(FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.fieldLabel(m.coFolders()),
                                FlexItemWidget.grow(1).applyTo(new FolderSync(state, tree))));

        var table = new VirtualTableWidget<>(state.filteredEntries, GalleryState.CatalogEntry::id, List.of(
                new TableColumn<GalleryState.CatalogEntry>("name", m.coColName(), 192, 120, 340, true,
                        Comparator.comparing(GalleryState.CatalogEntry::name),
                        (item, index) -> TextWidget.bind(() -> catalogName(state, item.get(), panel)).maxLines(1))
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
                            return TextFieldWidget.controlled(draft, draft::set).size(ControlSize.S);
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
        var columnsBtn = PopoverWidget.controlled(
                ActionButtonWidget.of(m.coColumns(), columnsMenuOpen::toggle)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                columnsMenuOpen,
                columnsMenuOpen::set,
                () -> columnsPopoverContent(state, table, columnsMenuOpen))
                .placement(PopoverPlacement.BOTTOM_END)
                .padding(10, 10);

        var toolbar = FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                state.vertical() ? BoxWidget.create().size(38f, 180f).child(search)
                        : FlexItemWidget.grow(1).applyTo(search),
                viewSwitch, columnsBtn, starBtn, clearBtn);

        var centerPane = SwitchWidget.of(state.catalogGridView, isGrid -> {
            if (isGrid) {
                var grid = new VirtualGridWidget<>(state.filteredEntries, GalleryState.CatalogEntry::id,
                        (item, index) -> gridTile(state, item),
                        172f, 74f, 10f, 10f, 0, 0f, 48, state.gridSelection);
                return new ContextMenuWidget(BoxWidget.create().style(s -> s.paddingInline(10f).paddingBlock(10f)).child(grid), List.of(
                        new MenuItem(m.coStar(), "", false, () -> {
                            @Nullable var entry = selectedEntry(state);
                            if (entry != null) state.toggleStar(entry.id());
                        }),
                        MenuItem.separator(),
                        new MenuItem(m.coClearSel(), "", false, state.gridSelection::clear)));
            }
            return new ContextMenuWidget(table, List.of(
                    new MenuItem(m.coStar(), "", false, () -> {
                        @Nullable var entry = selectedEntry(state);
                        if (entry != null) state.toggleStar(entry.id());
                    }),
                    MenuItem.separator(),
                    new MenuItem(m.coClearSel(), "", false, state.tableSelection::clear)));
        });
        var inspector = inspectorPane(state);

        var split = SplitPaneWidget.of(SplitOrientation.HORIZONTAL, List.of(
                new SplitPaneItem(GalleryComponents.subtlePanel(treePane), 204f, Float.POSITIVE_INFINITY, 0.24f, false),
                new SplitPaneItem(borderedSurface(centerPane), 320f, Float.POSITIVE_INFINITY, 0.54f, false),
                new SplitPaneItem(inspector, 192f, Float.POSITIVE_INFINITY, 0.22f, true)));

        var body = new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), split);
        return panel.style(s -> s.paddingBlock(12f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(toolbar, FlexItemWidget.grow(1).applyTo(body)));
    }

    /// Builds the Columns popover allowing visibility toggling, pin cycling, and layout reset.
    private static Widget columnsPopoverContent(GalleryState state,
                                                VirtualTableWidget<GalleryState.CatalogEntry> table,
                                                org.glavo.oruto.base.reactive.BooleanSignal open) {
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
            var check = CheckboxWidget.controlled(meta.label(), visible, next -> {
                visible.set(next);
                table.setColumnVisible(meta.id(), next == CheckState.CHECKED);
            });
            var pinBtn = SwitchWidget.of(pin, p -> ActionButtonWidget.of(switch (p) {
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
            rows.add(FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexItemWidget.grow(1).applyTo(check), pinBtn));
        }
        rows.add(ActionButtonWidget.of(m.coColumnsReset(), () -> {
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
        return FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rows.toArray(Widget[]::new));
    }

    /// Builds Tab 2: interactive drag-and-drop Kanban task board supporting cross-column moves and reordering.
    private static Widget boardTab(GalleryState state) {
        var m = state.messages();
        var toolbar = FlexWidget.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItemWidget.grow(1).applyTo(GalleryComponents.text(m.coBoardHint(), 12.5f, 400, true).maxLines(2)),
                ActionButtonWidget.of(m.coBoardReset(), state::resetKanban)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE));

        var columns = FlexWidget.create(FlexDirection.INLINE).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItemWidget.grow(1).applyTo(kanbanColumn(state, 0, m.coBoardBacklog())),
                FlexItemWidget.grow(1).applyTo(kanbanColumn(state, 1, m.coBoardProgress())),
                FlexItemWidget.grow(1).applyTo(kanbanColumn(state, 2, m.coBoardDone())));

        var body = new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), columns);
        return BoxWidget.create().style(s -> s.paddingBlock(12f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(toolbar, FlexItemWidget.grow(1).applyTo(body)));
    }

    /// Builds a single drop-accepting Kanban column.
    private static Widget kanbanColumn(GalleryState state, int columnIndex, String title) {
        var m = state.messages();
        var listSignal = state.kanbanColumn(columnIndex);
        var header = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.text(title, 13f, 600, false).maxLines(1),
                FlexItemWidget.grow(1).applyTo(BoxWidget.create()),
                GalleryComponents.badge(() -> String.valueOf(listSignal.get().size()),
                        columnIndex == 2 ? GalleryComponents.Tone.POSITIVE
                                : columnIndex == 1 ? GalleryComponents.Tone.ACCENT
                                : GalleryComponents.Tone.NEUTRAL));

        var cardsView = SwitchWidget.of(listSignal, items -> {
            if (items.isEmpty()) {
                return BoxWidget.create().style(s -> s.paddingBlock(24f).paddingInline(12f)).child(
                        GalleryComponents.text(m.coBoardEmpty(), 12f, 400, true).maxLines(1));
            }
            var children = new java.util.ArrayList<Widget>(items.size());
            for (var card : items) {
                children.add(kanbanCard(state, columnIndex, card));
            }
            return FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(children.toArray(Widget[]::new));
        });

        var inner = BoxWidget.create().style(s -> s.paddingInline(12f).paddingBlock(12f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(header, FlexItemWidget.grow(1).applyTo(cardsView)));

        var dropColumn = DropZoneWidget.of(inner, TASK_CARD_KEY)
                .cornerRadius(10f)
                .indicator(DropIndicator.INSIDE)
                .onDrop((card, event) -> state.moveTask(card.id(), columnIndex, null));

        var frame = BoxWidget.create().child(dropColumn);
        frame.style(s -> s.rounded(10f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(frame.environment()).palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(frame.environment()).palette().borderSubtle()));
        return frame;
    }

    /// Builds a draggable Kanban task card that also accepts reordering drops before or after itself.
    private static Widget kanbanCard(GalleryState state, int columnIndex, GalleryState.TaskCard card) {
        var content = BoxWidget.create().child(
                FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.START).children(
                        GalleryComponents.text(card.title(), 12.5f, 600, false).maxLines(2),
                        BadgeWidget.of(card.tag()).variant(BadgeVariant.SOFT)));
        content.style(s -> s.paddingInline(12f).paddingBlock(10f).rounded(8f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(content.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(content.environment()).palette().borderSubtle()));

        var draggable = DraggableWidget.of(content, TASK_CARD_KEY, card)
                .preview(DragPreview.label(card.title()));

        return DropZoneWidget.of(draggable, TASK_CARD_KEY)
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
        var list = new VirtualListWidget<>(state.streamEvents, GalleryState.StreamEvent::seq,
                (item, index) -> streamRow(item), 42f, 120f, 32, AnchorGravity.END);

        var autoTicker = new StreamAutoTicker(state);
        var toolbar = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButtonWidget.of(m.coStreamAdd1(), () -> state.appendStreamEvents(1))
                        .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                ActionButtonWidget.of(m.coStreamAdd50(), () -> state.appendStreamEvents(50))
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ToggleSwitchWidget.controlled(m.coStreamAuto(), state.streamAuto, state.streamAuto::set),
                ActionButtonWidget.of(m.coStreamTop(), () -> list.scrollTo(0))
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButtonWidget.of(m.coStreamBottom(), () -> list.scrollTo(Double.MAX_VALUE / 4))
                        .size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButtonWidget.of(m.clear(), state::clearStream)
                        .size(ControlSize.S).variant(ControlVariant.NEGATIVE).controlStyle(ControlStyle.QUIET),
                FlexItemWidget.grow(1).applyTo(BoxWidget.create()),
                GalleryComponents.badge(() -> m.coStreamTotal(state.streamEvents.get().size()),
                        GalleryComponents.Tone.INFORMATIVE),
                autoTicker);

        var hint = GalleryComponents.text(m.coStreamHint(), 12f, 400, true).maxLines(1);
        var listFrame = borderedSurface(new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), list));

        return BoxWidget.create().style(s -> s.paddingBlock(12f)).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(toolbar, hint, FlexItemWidget.grow(1).applyTo(listFrame)));
    }

    /// Renders a single variable-height row inside the live VirtualList event stream.
    private static Widget streamRow(ReadableSignal<GalleryState.StreamEvent> item) {
        var levelBadge = GalleryComponents.badge(() -> item.get().level(), GalleryComponents.Tone.INFORMATIVE);
        var timeText = GalleryComponents.boundText(() -> item.get().timestamp(), 11.5f, 500, true).maxLines(1);
        var sourceText = GalleryComponents.boundText(() -> item.get().source(), 11.5f, 600, false).maxLines(1);
        var msgText = GalleryComponents.boundText(() -> item.get().message(), 12.5f, 400, false).maxLines(2);
        var row = BoxWidget.create().child(
                FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(timeText, levelBadge, sourceText, FlexItemWidget.grow(1).applyTo(msgText)));
        row.style(s -> s.paddingInline(12f).paddingBlock(8f).borderWidth(1f)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(row.environment()).palette().borderSubtle()));
        return row;
    }

    /// Builds the collapsible right-hand Spectrum 2 detail inspector bound to the active selection.
    private static Widget inspectorPane(GalleryState state) {
        var m = state.messages();
        var content = SwitchWidget.of(Signal.computed(() -> selectedEntry(state)), entry -> {
            if (entry == null) {
                return GalleryComponents.text(m.coEmptySel(), 12.5f, 400, true).maxLines(3);
            }
            return FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    GalleryComponents.text(entry.name(), 15f, 600, false).maxLines(2),
                    FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.START)
                            .children(GalleryComponents.staticBadge(entry.status(), GalleryComponents.Tone.POSITIVE)),
                    GalleryComponents.divider(false),
                    detailRow(m.coColModule(), entry.module()),
                    detailRow(m.coColCategory(), folderLabel(entry.folder(), m)),
                    detailRow(m.coColFootprint(), LocaleFormatter.formatInteger(m.locale(), entry.footprintKb()) + " KiB"),
                    detailRow(m.coColLatency(), String.format(m.locale(), "%.2f ms", entry.latencyMs())),
                    GalleryComponents.divider(false),
                    ActionButtonWidget.of(m.coStar(), () -> state.toggleStar(entry.id()))
                            .bindLabel(() -> state.starredIds.get().contains(entry.id()) ? m.coStarred() : m.coStar())
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                    ActionButtonWidget.of(m.ctCtxCopy(), () -> state.notifyUser(m.coCopiedMsg(entry.name())))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET));
        });
        return GalleryComponents.subtlePanel(
                FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.fieldLabel(m.coInspector()), content));
    }

    /// Creates a clean key-value line in the catalog detail inspector.
    private static Widget detailRow(String key, String value) {
        return FlexWidget.create(FlexDirection.BLOCK).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.text(key, 11f, 500, true).maxLines(1),
                GalleryComponents.text(value, 12.5f, 600, false).maxLines(2));
    }

    /// Wraps a full-height collection surface in a crisp 1px rounded Spectrum 2 frame.
    private static BoxWidget borderedSurface(Widget content) {
        var box = BoxWidget.create().clipContent(true).child(content);
        box.style(s -> s.rounded(12f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().borderSubtle()));
        return box;
    }

    /// Marks starred entries with an asterisk when the current fonts lack the star glyph.
    private static String catalogName(GalleryState state, GalleryState.CatalogEntry entry, Widget host) {
        if (!state.starredIds.get().contains(entry.id())) return entry.name();
        var fonts = host.environment().get(TextWidget.FONTS);
        return (fonts.resolve('\u2605').face().glyphId('\u2605') == 0 ? "* " : "\u2605 ") + entry.name();
    }

    /// Renders one virtualized marquee-selectable tile inside VirtualGrid.
    private static Widget gridTile(GalleryState state, ReadableSignal<GalleryState.CatalogEntry> item) {
        var dot = BoxWidget.create().size(8f, 8f);
        dot.style(s -> s.rounded(999f).bind(StyleKey.BACKGROUND, () -> {
            var p = Theme.from(dot.environment()).palette();
            return Brush.solid(switch (item.get().category()) {
                case "UI" -> p.accent();
                case "Graphics" -> p.positive();
                case "Text" -> p.notice();
                default -> p.informative();
            });
        }));
        var tile = BoxWidget.create();
        var title = GalleryComponents.boundText(() -> catalogName(state, item.get(), tile),
                12.5f, 600, false).maxLines(1);
        var meta = GalleryComponents.boundText(() -> item.get().module(), 11f, 400, true).maxLines(1);
        tile.child(
                FlexWidget.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        RowWidget.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(dot, FlexItemWidget.grow(1).applyTo(title)),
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
                if (entry != null && state.matchesCatalogFilter(entry)) return entry;
            }
        }
        return list.getFirst();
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
        private final VirtualTreeWidget<FolderNode> tree;

        /// Binds the sync wrapper to the tree widget.
        FolderSync(GalleryState state, VirtualTreeWidget<FolderNode> tree) {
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
