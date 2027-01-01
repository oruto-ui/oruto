package org.glavo.oruto.example.launcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragEffect;
import org.glavo.oruto.core.dnd.DragEvent;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.dnd.WidgetDropHandler;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.collection.RowExtentPolicy;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.collection.SortFilterProxy;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTable;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Virtualized manifest with stable selection, sortable columns and a contextual inspector.
@NotNullByDefault
final class ModManagerView {
    /// Status chips.
    @NotNullByDefault
    enum Filter { ALL, ENABLED, DISABLED, UPDATES, ISSUES }

    /// Window services.
    private final LauncherUI ui;
    /// Installation state.
    private final LauncherStore store;
    /// Row keys survive sorting and content changes.
    final SelectionModel<Object> selection = new SelectionModel<>(SelectionMode.MULTIPLE);
    /// Filtered view over the active manifest.
    final SortFilterProxy<ModEntry> proxy;
    /// Active status predicate.
    private final Signal<Filter> filter = Signal.of(Filter.ALL);
    /// Optional loader constraint.
    private final Signal<String> loader = Signal.of("*");
    /// Inspector visibility.
    private final Signal<Boolean> details = Signal.of(true);
    /// Only virtual files can be dragged to this table.
    private static final DragDataKey<String> JAR = DragDataKey.of("launcher.jar");

    /// Creates a view over the selected installation.
    ModManagerView(LauncherUI ui) {
        this.ui = ui;
        store = ui.store;
        proxy = SortFilterProxy.of(Signal.computed(() -> store.library.current().mods().get()))
                .searchable(mod -> mod.name() + " " + mod.id() + " " + mod.author());
    }

    /// Applies independent status and loader predicates.
    void filter(Filter value, String kind) {
        filter.set(value);
        loader.set(kind);
        proxy.filter(mod -> (kind.equals("*") || kind.equals(loaderName(mod.loader()))) && switch (value) {
            case ALL -> true;
            case ENABLED -> mod.enabled();
            case DISABLED -> !mod.enabled();
            case UPDATES -> mod.issueKind() == IssueKind.OUTDATED;
            case ISSUES -> mod.issueKind() == IssueKind.MISSING_DEPENDENCY || mod.issueKind() == IssueKind.CONFLICT;
        });
    }

    /// Changes matching entries without changing their stable keys.
    void change(Predicate<ModEntry> matches, boolean enabled, boolean upgrade, boolean delete) {
        var mods = store.library.current().mods().peek().stream().filter(mod -> !delete || !matches.test(mod))
                .map(mod -> matches.test(mod) ? mod.change(upgrade ? mod.enabled() : enabled, upgrade) : mod).toList();
        store.library.setMods(store.selectedInstanceId.peek(), mods);
        if (delete) selection.clear();
    }

    /// Installs a virtual archive once per instance.
    void install(String path) {
        if (!path.endsWith(".jar") || !store.disk.exists(MockLauncherFileSystem.key(path))) return;
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 4);
        var mods = new ArrayList<>(store.library.current().mods().peek());
        if (mods.stream().anyMatch(mod -> mod.id().equals(name))) return;
        mods.add(new ModEntry(name, name, store.account().name(), "1.0", "1.0", store.instance().loader(),
                store.disk.size(path), true, IssueKind.NONE, "", name, List.of()));
        store.library.setMods(store.selectedInstanceId.peek(), mods);
        selection.selectSingle(name);
    }

    /// Selection commands and the table share a single filtered source.
    WidgetSpec build() {
        var m = ui.m();
        var names = List.of(m.all(), m.enabled(), m.disabledLabel(), m.updates(), m.issues());
        var filters = Arrays.stream(Filter.values()).map(v -> choice(names.get(v.ordinal()), () -> filter.get() == v,
                () -> filter(v, loader.peek()))).toList();
        var pick = ComboBox.controlled(List.of("*", "Fabric", "NeoForge", "Forge", "Quilt", "Vanilla"),
                k -> k.equals("*") ? m.loader() : k, loader, k -> filter(filter.peek(), k));
        Predicate<ModEntry> selected = mod -> selection.isSelected(mod.id());
        var commands = bar(ActionButton.of(m.installJar(), () -> ui.browse(m.installJar(), "/Users/player/Downloads",
                        FileDialogMode.OPEN_FILE, this::install, "jar")), dragSource(),
                ActionButton.of(m.enableAll(), () -> change(_ -> true, true, false, false)),
                ActionButton.of(m.enable(), () -> change(selected, true, false, false)),
                ActionButton.of(m.disable(), () -> change(selected, false, false, false)),
                ActionButton.of(m.updateAll(), () -> change(_ -> true, false, true, false)),
                ActionButton.of(m.remove(), () -> ui.confirm(m.remove(), m.remove(), () -> change(selected, false, false, true))),
                choice(m.details(), details::get, () -> details.set(!details.peek())));
        return column(bar(Box.of(TextField.controlled(proxy.searchQuery(), proxy::search).placeholder(m.search()).clearable(true))
                        .width(218), Box.of(pick).width(128), Wrap.create().gap(6).children(filters),
                        Badge.of(Signal.computed(() -> "" + proxy.itemsSignal().get().size()))), commands,
                Switch.of(details, open -> {
                    var grid = Box.of(table()).height(390);
                    return open ? AdaptivePair.of(700, grid, inspector()).weights(7, 3).gap(12) : grid;
                }));
    }

    /// Draggable sample in the toolbar.
    private WidgetSpec dragSource() {
        return () -> Badge.of(ui.m().dragJar(), Tone.INFORMATIVE).materialize().dragSource((_, _) ->
                DragStartRequest.of(DragPayload.of(JAR, "/Users/player/Downloads/Lanterns.jar"), Set.of(DragEffect.COPY), null));
    }

    /// A sortable, resizable text field.
    private TableColumn<ModEntry> field(String id, String title, float width, Function<ModEntry, String> format,
                                       Comparator<ModEntry> comparator) {
        return new TableColumn<>(id, title, width, 60, 420, true, comparator,
                (mod, _) -> Text.of(Signal.computed(() -> format.apply(mod.get()))).maxLines(1));
    }

    /// Binds controls to live rows so recycled cells never capture previous items.
    private WidgetSpec table() {
        var m = ui.m();
        var columns = List.of(
                new TableColumn<ModEntry>("on", m.enabled(), 85, 60, 140, true, Comparator.comparing(ModEntry::enabled),
                        (mod, _) -> check("", () -> mod.get().enabled(),
                                v -> change(item -> item.id().equals(mod.peek().id()), v, false, false))),
                new TableColumn<ModEntry>("name", m.modName(), 194, 90, 400, true, Comparator.comparing(ModEntry::name),
                        (mod, _) -> column(Text.of(Signal.computed(() -> mod.get().name())).fontWeight(600),
                                Text.of(Signal.computed(() -> mod.get().author() + " · " + mod.get().id())).fontSize(11).maxLines(1)).gap(1)),
                field("version", m.version(), 92, mod -> mod.version() + (mod.issueKind() == IssueKind.OUTDATED ? " ↑" : ""),
                        Comparator.comparing(ModEntry::version)),
                new TableColumn<ModEntry>("loader", m.loader(), 100, 70, 220, true, Comparator.comparing(ModEntry::loader),
                        (mod, _) -> Badge.of(Signal.computed(() -> loaderName(mod.get().loader())))),
                field("size", m.size(), 86, mod -> FileEntry.formatSize(mod.fileSizeBytes()), Comparator.comparingLong(ModEntry::fileSizeBytes)),
                new TableColumn<ModEntry>("issue", m.status(), 135, 75, 260, true, Comparator.comparing(ModEntry::issueKind),
                        (mod, _) -> Switch.of(Signal.computed(() -> mod.get().issueKind()), this::status)));
        var table = VirtualTable.of(proxy, ModEntry::id, columns).selection(selection)
                .rowExtentPolicy(RowExtentPolicy.fixed(52)).testTag("mods")
                .onKey(EventPhase.CAPTURING, e -> {
                    if (e.event().action() == KeyAction.DOWN && e.event().physicalKey() == PhysicalKey.SPACE) {
                        @Nullable Object key = selection.activeKey();
                        proxy.items().stream().filter(mod -> mod.id().equals(key)).findFirst()
                                .ifPresent(mod -> change(mod::equals, !mod.enabled(), false, false));
                        e.preventDefault();
                        e.stopPropagation();
                    }
                });
        return () -> table.materialize().dropTarget(new ArchiveDrop());
    }

    /// Accepts only the in-app archive drag.
    @NotNullByDefault
    private final class ArchiveDrop implements WidgetDropHandler {
        /// Accepts virtual JARs.
        @Override public boolean canAccept(DragPayload payload) { return payload.contains(JAR); }
        /// Shows copy feedback.
        @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.COPY; }
        /// Adds the sample to this installation.
        @Override public DragEffect onDrop(DragEvent event) {
            install(java.util.Objects.requireNonNull(event.payload().get(JAR)));
            return DragEffect.COPY;
        }
    }

    /// Severity of the current diagnostic.
    private Badge status(IssueKind issue) {
        return switch (issue) {
            case NONE -> Badge.of(ui.m().ok(), Tone.POSITIVE);
            case CONFLICT -> Badge.of(ui.m().conflict(), Tone.NEGATIVE);
            case MISSING_DEPENDENCY -> Badge.of(ui.m().missing(), Tone.NEGATIVE);
            case OUTDATED -> Badge.of(ui.m().updates(), Tone.WARNING);
        };
    }

    /// Displays metadata and operations for the current row.
    private WidgetSpec inspector() {
        var m = ui.m();
        return Switch.of(Signal.computed(() -> proxy.itemsSignal().get().stream()
                .filter(mod -> selection.isSelected(mod.id())).findFirst()), selected -> selected.<WidgetSpec>map(mod ->
                column(ui.heading(mod.name()), ui.note(mod.author()), status(mod.issueKind()),
                        Text.of(m.description() + " · " + mod.description()), ui.note(mod.issueDetail()),
                        ui.note(m.changelog() + "  " + mod.version() + " → " + mod.latestVersion()),
                        Text.of(m.dependencies() + " · " + String.join(", ", mod.dependencies())),
                        mod.issueKind() != IssueKind.MISSING_DEPENDENCY ? Box.empty() :
                                ActionButton.of(m.getDependency(), () -> {
                                    store.downloads.catalog.stream().filter(item -> mod.dependencies().contains(item.title()))
                                            .findFirst().ifPresent(store.downloads::enqueue);
                                    store.selectSection(LauncherSection.DOWNLOAD);
                                }),
                        bar(ActionButton.of(mod.enabled() ? m.disable() : m.enable(), () ->
                                        change(mod::equals, !mod.enabled(), false, false)),
                                ActionButton.of(m.update(), () -> change(mod::equals, false, true, false)),
                                ActionButton.of(m.remove(), () -> ui.confirm(mod.name(), m.remove(),
                                        () -> change(mod::equals, false, false, true)))))).orElseGet(() -> ui.note(m.selectMod())));
    }
}
