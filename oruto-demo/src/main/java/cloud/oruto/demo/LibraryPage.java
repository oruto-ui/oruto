package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.text.WritingMode;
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
        var m = state.messages();
        var searchInput = StudioComponents.styledInput(
                TextInput.controlled(state.librarySearch, state.librarySearch::set));
        searchInput.semanticName(m.pgSearch());

        var filterPills = Row.create().gap(6).children(
                filterPill(state, "All"),
                filterPill(state, "Field"),
                filterPill(state, "Studio"),
                filterPill(state, "Live"),
                filterPill(state, "Synth"),
                filterPill(state, "Starred"));

        var loadBtn = ActionButton.of(m.pgLoad(), () -> {
            @Nullable StudioState.ClipItem item = selectedClip(state);
            if (item != null) state.loadClip(item);
        }).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL).size(ControlSize.S);

        var starBtn = ActionButton.of(m.pgStar(), () -> {
            @Nullable StudioState.ClipItem item = selectedClip(state);
            if (item != null) state.toggleStar(item.id());
        }).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S);

        var summaryBadge = StudioComponents.badge(() -> {
            int count = state.filteredClips.get().size();
            int gridCount = state.gridSelection.selectedKeys().get().size();
            return m.pgSelected(count, StudioState.LIBRARY_SIZE, gridCount);
        }, StudioComponents.BadgeTone.ACCENT);

        var topCard = StudioComponents.card((state.vertical() ? Row.create() : Column.create()).gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader(m.pgLibrary(), m.pgLibraryDetail(), summaryBadge),
                Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        state.vertical() ? Box.create().size(38, 196).child(searchInput)
                                : FlexItem.grow(1).applyTo(searchInput), starBtn, loadBtn),
                filterPills));

        var tree = new VirtualTree<>(new FolderTree(m), 30, 32, 32, state.treeSelection);
        var treeCard = Box.create().width(236).child(new FolderCard(state, tree));

        var table = new VirtualTable<>(state.filteredClips, StudioState.ClipItem::id, List.of(
                new TableColumn<>("take", m.pgTake(), 220, 120, 360, true,
                        Comparator.comparing(item -> clipTitle(item, m)),
                        (item, index) -> TextWidget.bind(() -> {
                            var c = item.get();
                            boolean starred = state.starredIds.get().contains(c.id());
                            return (starred ? "\u2605 " : "") + clipTitle(c, m);
                        }).maxLines(1)),
                new TableColumn<>("category", m.pgFolder(), 150, 90, 260, true,
                        Comparator.comparing(item -> folderLabel(item.folder(), m)),
                        (item, index) -> TextWidget.bind(() -> folderLabel(item.get().folder(), m)).maxLines(1)),
                new TableColumn<>("duration", m.pgLength(), 80, 60, 140, true,
                        Comparator.comparingInt(StudioState.ClipItem::durationSeconds),
                        (item, index) -> TextWidget.bind(() -> StudioState.formatTime(item.get().durationSeconds())).maxLines(1)),
                new TableColumn<>("tempo", m.pgTempo(), 90, 64, 150, true,
                        Comparator.comparingInt(StudioState.ClipItem::bpm),
                        (item, index) -> TextWidget.bind(() -> item.get().bpm() + " BPM").maxLines(1)),
                new TableColumn<>("peak", m.pgPeak(), 84, 60, 140, true,
                        Comparator.comparingDouble(StudioState.ClipItem::peakDb),
                        (item, index) -> TextWidget.bind(() -> String.format(m.locale(), "%.1f dB", item.get().peakDb())).maxLines(1))),
                32, state.tableSelection);

        var tableMenu = new ContextMenu(Box.create().height(236).child(table), List.of(
                new MenuItem(m.pgLoad(), "", false, () -> {
                    @Nullable StudioState.ClipItem item = selectedClip(state);
                    if (item != null) state.loadClip(item);
                }),
                new MenuItem(m.pgStar(), "", false, () -> {
                    @Nullable StudioState.ClipItem item = selectedClip(state);
                    if (item != null) state.toggleStar(item.id());
                }),
                MenuItem.separator(),
                new MenuItem(m.pgClearGrid(), "", false, state.gridSelection::clear)));

        var grid = new VirtualGrid<>(state.filteredClips, StudioState.ClipItem::id,
                (item, index) -> gridTile(state, m, item),
                148, 62, 10, 10, 0, 0, 48, state.gridSelection);

        var rightPane = FlexItem.grow(1).applyTo(Column.create().gap(14).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.card(tableMenu),
                StudioComponents.card(Column.create().gap(8).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        gridHeader(state), Box.create().height(178).child(grid)))));

        var split = Row.create().gap(16).crossAxisAlignment(CrossAxisAlignment.START).children(treeCard, rightPane);
        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(topCard,
                new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), split));
    }

    /// Localizes generated samples without overwriting titles edited in the workspace.
    static String clipTitle(StudioState.ClipItem item, StudioMessages m) {
        var title = item.title();
        int suffix = title.lastIndexOf(" #");
        if (suffix < 0) return title;
        String subject = switch (title.substring(0, suffix)) {
            case "Night train" -> m.wsNightTrain();
            case "Rain skylight" -> m.pgRainSkylight();
            case "Subway doors" -> m.pgSubwayDoors();
            case "Harbor foghorn" -> m.pgHarbor();
            case "Warm tape pad" -> m.pgWarmTape();
            case "Dry snare room" -> m.pgSnare();
            case "Glass chimes" -> m.pgChimes();
            case "Footsteps snow" -> m.pgFootsteps();
            case "Late quartet" -> m.pgQuartet();
            case "Analogue pulse" -> m.pgPulse();
            case "Bridge wind" -> m.pgWind();
            case "Choir swell" -> m.pgChoir();
            default -> title.substring(0, suffix);
        };
        return subject + title.substring(suffix);
    }

    /// Resolves stable filter and folder keys without changing the catalogue or its selections.
    static String folderLabel(String key, StudioMessages m) {
        return switch (key) {
            case "All" -> m.pgAll();
            case "Starred" -> m.pgStarred();
            case "Field" -> m.pgField();
            case "Studio" -> m.pgStudio();
            case "Live" -> m.pgLive();
            case "Synth" -> m.pgSynth();
            case "Field / Urban" -> m.pgField() + " / " + m.pgUrban();
            case "Field / Nature" -> m.pgField() + " / " + m.pgNature();
            case "Field / Transit" -> m.pgField() + " / " + m.pgTransit();
            case "Studio / Vocals" -> m.pgStudio() + " / " + m.pgVocals();
            case "Studio / Foley" -> m.pgStudio() + " / " + m.pgFoley();
            case "Live / Concert" -> m.pgLive() + " / " + m.pgConcert();
            case "Live / Rehearsal" -> m.pgLive() + " / " + m.pgRehearsal();
            case "Synth / Pads" -> m.pgSynth() + " / " + m.pgPads();
            case "Synth / Pulses" -> m.pgSynth() + " / " + m.pgPulses();
            default -> key;
        };
    }

    /// Creates a folder filter pill styled according to active selection without replacing focus.
    private static Widget filterPill(StudioState state, String key) {
        var selected = cloud.oruto.base.reactive.Signal.computed(() -> key.equals(state.libraryFolder.get()));
        return new OrutoShowcase.StatefulButton(selected, folderLabel(key, state.messages()), () -> {
            state.libraryFolder.set(key);
            state.treeSelection.selectSingle(key);
        }, ControlSize.S, ControlVariant.ACCENT, ControlStyle.FILL,
                ControlVariant.SECONDARY, ControlStyle.OUTLINE);
    }

    /// Component syncing VirtualTree selection changes into the shared library folder filter.
    @NotNullByDefault
    private static final class FolderCard extends cloud.oruto.core.component.Component {
        /// Shared studio state.
        private final StudioState state;
        /// Folder navigation tree widget.
        private final VirtualTree<Folder> tree;

        /// Stores the backing tree and studio model.
        FolderCard(StudioState state, VirtualTree<Folder> tree) {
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
                    .children(treeHeader(state.messages()), Box.create().height(430).child(tree)));
        }
    }

    /// Renders one virtualized catalogue tile with category indicator and selection highlight.
    private static Widget gridTile(StudioState state, StudioMessages m,
                                   cloud.oruto.base.reactive.ReadableSignal<StudioState.ClipItem> item) {
        var dot = Box.create().size(8, 8);
        dot.style(s -> s.rounded(999).bind(StyleKey.BACKGROUND, () -> {
            var p = Theme.from(dot.environment()).palette();
            return Brush.solid(categoryColor(p, item.get().category()));
        }));
        var title = TextWidget.bind(() -> {
            var c = item.get();
            return (state.starredIds.get().contains(c.id()) ? "\u2605 " : "") + clipTitle(c, m);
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
    private static Widget treeHeader(StudioMessages m) {
        var text = TextWidget.of(m.pgFolders()).maxLines(1);
        text.style(s -> s.fontSize(13f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(text.environment()).palette().textPrimary()));
        return text;
    }

    /// Header strip for the marquee-selectable tile grid.
    private static Widget gridHeader(StudioState state) {
        var m = state.messages();
        var label = TextWidget.of(m.pgGrid()).maxLines(1);
        label.style(s -> s.fontSize(12.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textSecondary()));
        var clear = ActionButton.of(m.pgClear(), state.gridSelection::clear)
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        return Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(label), clear);
    }

    /// A translated tree row with an independent selection key.
    @NotNullByDefault
    private record Folder(String key, String label) {
        /// Supplies the visible and accessible row text.
        @Override public String toString() { return label; }
    }

    /// Folder hierarchy matching the generated catalogue categories.
    @NotNullByDefault
    private record FolderTree(StudioMessages messages) implements TreeDataSource<Folder> {
        /// Maps a catalogue key to its row.
        private Folder folder(String key) { return new Folder(key, folderLabel(key, messages)); }

        /// Top-level filter nodes.
        @Override public @Unmodifiable List<Folder> roots() {
            return List.of(folder("All"), folder("Starred"), folder("Field"),
                    folder("Studio"), folder("Live"), folder("Synth"));
        }

        /// Selection keys survive language changes.
        @Override public String keyOf(Folder item) { return item.key(); }

        /// Categories expand into their concrete sub-folders.
        @Override public boolean hasChildren(Folder item) {
            return switch (item.key()) {
                case "Field", "Studio", "Live", "Synth" -> true;
                default -> false;
            };
        }

        /// Returns sub-folders for each top-level category.
        @Override public @Unmodifiable List<Folder> childrenOf(Folder item) {
            return switch (item.key()) {
                case "Field" -> List.of(folder("Field / Urban"), folder("Field / Nature"), folder("Field / Transit"));
                case "Studio" -> List.of(folder("Studio / Vocals"), folder("Studio / Foley"));
                case "Live" -> List.of(folder("Live / Concert"), folder("Live / Rehearsal"));
                case "Synth" -> List.of(folder("Synth / Pads"), folder("Synth / Pulses"));
                default -> List.of();
            };
        }
    }
}
