package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.ContextMenu;
import cloud.oruto.widgets.MenuItem;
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
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Connected 5,000-item media catalogue combining VirtualTree, VirtualTable, and VirtualGrid.
@NotNullByDefault
final class LibraryPage {
    /// Utility container only.
    private LibraryPage() {}

    /// Builds the searchable master-detail catalogue synchronized with Clip Studio.
    static Widget build(StudioState state) {
        var searchInput = StudioComponents.styledInput(
                TextInput.controlled(state.librarySearch, state.librarySearch::set));
        searchInput.semanticName("Search clips");

        var filterPills = Row.create().gap(6).children(
                filterPill(state, "All"),
                filterPill(state, "Field"),
                filterPill(state, "Studio"),
                filterPill(state, "Live"),
                filterPill(state, "Synth"),
                filterPill(state, "Starred"));

        var loadBtn = ActionButton.of("Load in Studio", () -> {
            @Nullable StudioState.ClipItem item = selectedClip(state);
            if (item != null) state.loadClip(item);
        }).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.S);

        var starBtn = ActionButton.of("Toggle Star", () -> {
            @Nullable StudioState.ClipItem item = selectedClip(state);
            if (item != null) state.toggleStar(item.id());
        }).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S);

        var summaryBadge = StudioComponents.badge(() -> {
            int count = state.filteredClips.get().size();
            int gridCount = state.gridSelection.selectedKeys().get().size();
            return count + " / " + StudioState.LIBRARY_SIZE + "  ·  " + gridCount + " selected";
        }, StudioComponents.BadgeTone.ACCENT);

        var topCard = StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Sample Library", "Search, filter by folder tree, sort columns, or marquee-select tiles", summaryBadge),
                Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexItem.grow(1).applyTo(searchInput), starBtn, loadBtn),
                filterPills));

        var tree = new VirtualTree<>(new FolderTree(), 30, 32, 32, state.treeSelection);
        var treeCard = Box.create().width(236).child(new FolderCard(state, tree));

        var table = new VirtualTable<>(state.filteredClips, StudioState.ClipItem::id, List.of(
                new TableColumn<>("take", "Take", 220, 120, 360, true,
                        Comparator.comparing(StudioState.ClipItem::title),
                        (item, index) -> TextWidget.bind(() -> {
                            var c = item.get();
                            boolean starred = state.starredIds.get().contains(c.id());
                            return (starred ? "\u2605 " : "") + c.title();
                        }).maxLines(1)),
                new TableColumn<>("category", "Folder", 150, 90, 260, true,
                        Comparator.comparing(StudioState.ClipItem::folder),
                        (item, index) -> TextWidget.bind(() -> item.get().folder()).maxLines(1)),
                new TableColumn<>("duration", "Length", 80, 60, 140, true,
                        Comparator.comparingInt(StudioState.ClipItem::durationSeconds),
                        (item, index) -> TextWidget.bind(() -> StudioState.formatTime(item.get().durationSeconds())).maxLines(1)),
                new TableColumn<>("tempo", "Tempo", 90, 64, 150, true,
                        Comparator.comparingInt(StudioState.ClipItem::bpm),
                        (item, index) -> TextWidget.bind(() -> item.get().bpm() + " BPM").maxLines(1)),
                new TableColumn<>("peak", "Peak", 84, 60, 140, true,
                        Comparator.comparingDouble(StudioState.ClipItem::peakDb),
                        (item, index) -> TextWidget.bind(() -> String.format(Locale.ROOT, "%.1f dB", item.get().peakDb())).maxLines(1))),
                32, state.tableSelection);

        var tableMenu = new ContextMenu(Box.create().height(236).child(table), List.of(
                new MenuItem("Load into Clip Studio", "", false, () -> {
                    @Nullable StudioState.ClipItem item = selectedClip(state);
                    if (item != null) state.loadClip(item);
                }),
                new MenuItem("Toggle Star", "", false, () -> {
                    @Nullable StudioState.ClipItem item = selectedClip(state);
                    if (item != null) state.toggleStar(item.id());
                }),
                MenuItem.separator(),
                new MenuItem("Clear Grid Selection", "", false, state.gridSelection::clear)));

        var grid = new VirtualGrid<>(state.filteredClips, StudioState.ClipItem::id,
                (item, index) -> gridTile(state, item),
                148, 62, 10, 10, 0, 0, 48, state.gridSelection);

        var rightPane = FlexItem.grow(1).applyTo(Column.create().gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.card(tableMenu),
                StudioComponents.card(Column.create().gap(8).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        gridHeader(state), Box.create().height(178).child(grid)))));

        var split = Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.START).children(treeCard, rightPane);
        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(topCard, split);
    }

    /// Creates a folder filter pill styled according to active selection without replacing focus.
    private static Widget filterPill(StudioState state, String label) {
        var selected = cloud.oruto.base.reactive.Signal.computed(() -> label.equals(state.libraryFolder.get()));
        return new OrutoShowcase.StatefulButton(selected, label, () -> {
            state.libraryFolder.set(label);
            state.treeSelection.selectSingle(label);
        }, ControlSize.S, ControlVariant.ACCENT, ControlStyle.FILL,
                ControlVariant.SECONDARY, ControlStyle.OUTLINE);
    }

    /// Component syncing VirtualTree selection changes into the shared library folder filter.
    @NotNullByDefault
    private static final class FolderCard extends cloud.oruto.core.component.Component {
        /// Shared studio state.
        private final StudioState state;
        /// Folder navigation tree widget.
        private final VirtualTree<String> tree;

        /// Stores the backing tree and studio model.
        FolderCard(StudioState state, VirtualTree<String> tree) {
            this.state = state;
            this.tree = tree;
        }

        /// Builds the card and observes tree selection changes for the mount lifetime.
        @Override protected Widget build(cloud.oruto.core.component.BuildContext cx) {
            cx.runtime().scheduleAfterCommit(() -> {
                if (tree.isMounted() && tree.expandedKeys().peek().isEmpty()) {
                    tree.setExpanded("All", true);
                    tree.setExpanded("Field", true);
                }
            });
            boolean[] mounted = {false};
            cx.scope().effect(() -> {
                var keys = state.tableSelection.selectedKeys().get();
                if (mounted[0] && !keys.isEmpty()) state.lastSelectionGrid = false;
            });
            cx.scope().effect(() -> {
                var keys = state.gridSelection.selectedKeys().get();
                if (mounted[0] && !keys.isEmpty()) state.lastSelectionGrid = true;
            });
            mounted[0] = true;
            cx.scope().effect(() -> {
                var keys = state.treeSelection.selectedKeys().get();
                if (!keys.isEmpty() && keys.iterator().next() instanceof String key
                        && !key.equals(state.libraryFolder.peek())) {
                    cx.runtime().scheduleAfterCommit(() -> {
                        if (!key.equals(state.libraryFolder.peek())) state.libraryFolder.set(key);
                    });
                }
            });
            return StudioComponents.card(Column.create().gap(8).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(treeHeader(), Box.create().height(430).child(tree)));
        }
    }

    /// Renders one virtualized catalogue tile with category indicator and selection highlight.
    private static Widget gridTile(StudioState state, cloud.oruto.base.reactive.ReadableSignal<StudioState.ClipItem> item) {
        var dot = Box.create().size(8, 8);
        dot.style(s -> s.rounded(999).bind(StyleKey.BACKGROUND, () -> {
            var p = Theme.from(dot.environment()).palette();
            return Brush.solid(categoryColor(p, item.get().category()));
        }));
        var title = TextWidget.bind(() -> {
            var c = item.get();
            return (state.starredIds.get().contains(c.id()) ? "\u2605 " : "") + c.title();
        }).maxLines(1);
        title.style(s -> s.fontSize(12.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(title.environment()).palette().textPrimary()));
        var meta = TextWidget.bind(() -> {
            var c = item.get();
            return StudioState.formatTime(c.durationSeconds()) + "  ·  " + c.bpm() + " BPM";
        }).maxLines(1);
        meta.style(s -> s.fontSize(11f)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(meta.environment()).palette().textSecondary()));
        var tile = Box.create().child(Column.create().gap(4).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(Row.create().gap(6).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(dot, FlexItem.grow(1).applyTo(title)), meta));
        tile.style(s -> s.rounded(8).paddingInline(10).paddingBlock(10).borderWidth(1)
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(tile.environment()).palette();
                    boolean selected = state.gridSelection.isSelected(item.get().id());
                    return Brush.solid(selected ? p.selectionFill() : p.surfaceSubtle());
                })
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var p = Theme.from(tile.environment()).palette();
                    boolean selected = state.gridSelection.isSelected(item.get().id());
                    return selected ? p.accent() : p.borderSubtle();
                }));
        return tile;
    }

    /// Maps each category to a semantic swatch from the active palette.
    private static Color categoryColor(cloud.oruto.widgets.theme.ThemePalette p, String category) {
        return switch (category) {
            case "Field" -> p.positive();
            case "Studio" -> p.accent();
            case "Live" -> p.notice();
            default -> p.informative();
        };
    }

    /// Resolves the currently selected table or grid clip within the active filter projection.
    private static @Nullable StudioState.ClipItem selectedClip(StudioState state) {
        var list = state.filteredClips.peek();
        if (list.isEmpty()) return null;
        @Nullable StudioState.ClipItem table = firstVisible(state, list, state.tableSelection.selectedKeys().peek());
        @Nullable StudioState.ClipItem grid = firstVisible(state, list, state.gridSelection.selectedKeys().peek());
        if (state.lastSelectionGrid && grid != null) return grid;
        if (table != null) return table;
        if (grid != null) return grid;
        return list.getFirst();
    }

    /// Returns the first selected clip ID that is currently present in the filtered catalogue.
    private static @Nullable StudioState.ClipItem firstVisible(StudioState state,
                                                               @Unmodifiable List<StudioState.ClipItem> filtered,
                                                               java.util.Set<Object> selected) {
        for (var key : selected) {
            if (key instanceof Integer id) {
                @Nullable var item = state.findClip(id);
                if (item != null && filtered.contains(item)) return item;
            }
        }
        return null;
    }

    /// Header label for the folder tree card.
    private static Widget treeHeader() {
        var text = TextWidget.of("Folders").maxLines(1);
        text.style(s -> s.fontSize(13f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(text.environment()).palette().textPrimary()));
        return text;
    }

    /// Header strip for the marquee-selectable tile grid.
    private static Widget gridHeader(StudioState state) {
        var label = TextWidget.of("Marquee Grid  ·  Drag across tiles to multi-select").maxLines(1);
        label.style(s -> s.fontSize(12.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textSecondary()));
        var clear = ActionButton.of("Clear", state.gridSelection::clear)
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        return Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(label), clear);
    }

    /// Folder hierarchy matching the generated catalogue categories.
    @NotNullByDefault
    private static final class FolderTree implements TreeDataSource<String> {
        /// Top-level filter nodes.
        @Override public @Unmodifiable List<String> roots() {
            return List.of("All", "Starred", "Field", "Studio", "Live", "Synth");
        }

        /// Node labels are unique keys.
        @Override public String keyOf(String item) { return item; }

        /// Categories expand into their concrete sub-folders.
        @Override public boolean hasChildren(String item) {
            return !childrenOf(item).isEmpty();
        }

        /// Returns sub-folders for each top-level category.
        @Override public @Unmodifiable List<String> childrenOf(String item) {
            return switch (item) {
                case "Field" -> List.of("Field / Urban", "Field / Nature", "Field / Transit");
                case "Studio" -> List.of("Studio / Vocals", "Studio / Foley");
                case "Live" -> List.of("Live / Concert", "Live / Rehearsal");
                case "Synth" -> List.of("Synth / Pads", "Synth / Pulses");
                default -> List.of();
            };
        }
    }
}
