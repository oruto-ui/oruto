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
import cloud.oruto.widgets.ContextMenu;
import cloud.oruto.widgets.MenuItem;
import cloud.oruto.widgets.SplitOrientation;
import cloud.oruto.widgets.SplitPane;
import cloud.oruto.widgets.SplitPaneItem;
import cloud.oruto.widgets.TabItem;
import cloud.oruto.widgets.Tabs;
import cloud.oruto.widgets.ToggleSwitch;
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
    /// Utility container only.
    private CollectionsPage() {}

    /// Builds the full-height Collections page (mounted without an outer ScrollView).
    static Widget build(GalleryState state) {
        var m = state.messages();
        var countBadge = GalleryComponents.badge(() -> {
            int visible = state.filteredEntries.get().size();
            int selected = state.catalogGridView.get()
                    ? state.gridSelection.selectedKeys().get().size()
                    : state.tableSelection.selectedKeys().get().size();
            return m.coCount(visible, GalleryState.CATALOG_SIZE, selected);
        }, GalleryComponents.Tone.ACCENT);

        var header = GalleryComponents.pageHeader(m.coEyebrow(), m.coTitle(), m.coSubtitle(), countBadge);
        var tabs = Tabs.of(List.of(
                TabItem.of(0, m.coTabExplorer(), () -> explorerTab(state)),
                TabItem.of(1, m.coTabStream(), () -> streamTab(state))), 0);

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

        var filters = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                folderChip(state, "All", m.coAll()),
                folderChip(state, "UI", m.coUi()),
                folderChip(state, "Graphics", m.coGraphics()),
                folderChip(state, "Text", m.coText()),
                folderChip(state, "Platform", m.coPlatform()),
                folderChip(state, "Starred", m.coStarred()));

        var toolbar = Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        state.vertical() ? Box.create().size(38f, 180f).child(search)
                                : FlexItem.grow(1).applyTo(search),
                        viewSwitch, starBtn, clearBtn),
                filters);

        var tree = new VirtualTree<>(new FolderTree(m), 30, 30, 30, state.treeSelection);
        var treePane = Box.create().style(s -> s.paddingInline(6f).paddingBlock(8f))
                .child(Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(GalleryComponents.fieldLabel(m.coFolders()),
                                FlexItem.grow(1).applyTo(new FolderSync(state, tree))));

        var table = new VirtualTable<>(state.filteredEntries, GalleryState.CatalogEntry::id, List.of(
                new TableColumn<>("name", m.coColName(), 162, 110, 320, true,
                        Comparator.comparing(GalleryState.CatalogEntry::name),
                        (item, index) -> TextWidget.bind(() -> {
                            var e = item.get();
                            boolean starred = state.starredIds.get().contains(e.id());
                            return (starred ? "\u2605 " : "") + e.name();
                        }).maxLines(1)),
                new TableColumn<>("module", m.coColModule(), 132, 90, 240, true,
                        Comparator.comparing(GalleryState.CatalogEntry::module),
                        (item, index) -> TextWidget.bind(() -> item.get().module()).maxLines(1)),
                new TableColumn<>("category", m.coColCategory(), 68, 56, 140, true,
                        Comparator.comparing(GalleryState.CatalogEntry::category),
                        (item, index) -> TextWidget.bind(() -> categoryLabel(item.get().category(), m)).maxLines(1)),
                new TableColumn<>("footprint", m.coColFootprint(), 76, 60, 140, true,
                        Comparator.comparingInt(GalleryState.CatalogEntry::footprintKb),
                        (item, index) -> TextWidget.bind(() -> item.get().footprintKb() + " KiB").maxLines(1)),
                new TableColumn<>("latency", m.coColLatency(), 72, 60, 140, true,
                        Comparator.comparingDouble(GalleryState.CatalogEntry::latencyMs),
                        (item, index) -> TextWidget.bind(() -> String.format(m.locale(), "%.2f ms", item.get().latencyMs())).maxLines(1))),
                32, state.tableSelection);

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
                    GalleryComponents.staticBadge(entry.status(), GalleryComponents.Tone.POSITIVE),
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
