package org.glavo.oruto.example.launcher;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.VirtualList;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Three-step editor for new installations and in-memory modpack exports.
@NotNullByDefault
final class LauncherWizardDialog {
    /// Manifest retained with an exported archive or created installation.
    @NotNullByDefault
    record Manifest(String name, String author, String description, String icon, String version,
                    ModLoaderKind loader, @Unmodifiable Set<String> contents) {}

    /// A selectable archive member.
    @NotNullByDefault
    private record Entry(String key, String label, long bytes) {}

    /// Window controls.
    private final LauncherUI ui;
    /// Target registry.
    private final LauncherStore store;
    /// True for virtual archive output.
    private final boolean export;
    /// Source of the selectable packages.
    private final InstanceLibrary.Inventory source;
    /// Available payloads.
    private final @Unmodifiable List<Entry> entries;
    /// Current wizard page.
    final Signal<Integer> step = Signal.of(1);
    /// Installation or archive name.
    final Signal<String> name;
    /// Creator attribution.
    private final Signal<String> author;
    /// Optional release notes.
    private final Signal<String> description = Signal.of("");
    /// User-chosen package icon.
    private final Signal<String> icon = Signal.of("◆");
    /// Game version.
    private final Signal<String> version;
    /// Target loader.
    private final Signal<ModLoaderKind> loader;
    /// Checklist search.
    private final Signal<String> query = Signal.of("");
    /// Included archive paths.
    final Signal<@Unmodifiable Set<String>> selected;
    /// Packaging in progress.
    final Signal<Boolean> running = Signal.of(false);
    /// Deterministic packaging fraction.
    private final Signal<Double> progress = Signal.of(0.0);
    /// Completion label or virtual path.
    final Signal<String> result = Signal.of("");

    /// Captures a source snapshot for the duration of the modal.
    LauncherWizardDialog(LauncherUI ui, boolean export) {
        this.ui = ui;
        this.store = ui.store;
        this.export = export;
        var game = store.instance();
        version = Signal.of(game.gameVersion());
        loader = Signal.of(game.loader());
        name = Signal.of(export ? game.name() : "");
        author = Signal.of(store.account().name());
        var current = store.library.current();
        source = new InstanceLibrary.Inventory(Signal.of(current.mods().peek()), Signal.of(current.resources().peek()),
                Signal.of(current.shaders().peek()), List.of());
        var choices = new ArrayList<Entry>();
        choices.add(new Entry("config/", ui.m().configFiles(), 192 * 1024));
        for (var pack : source.resources().peek()) choices.add(new Entry("resourcepacks/" + pack.name(),
                ui.m().resources() + " · " + pack.name(), pack.sizeBytes()));
        for (var pack : source.shaders().peek()) choices.add(new Entry("shaders/" + pack.name(),
                ui.m().shaders() + " · " + pack.name(), pack.sizeBytes()));
        for (var mod : source.mods().peek()) choices.add(new Entry("mods/" + mod.id(), mod.name(), mod.fileSizeBytes()));
        entries = List.copyOf(choices);
        selected = Signal.of(export ? keys() : Set.of("config/"));
    }

    /// Presents the workflow in the shared modal focus scope.
    void show() {
        var m = ui.m();
        var labels = List.of(m.metadata(), m.contents(), m.review());
        var content = column(ProgressBar.of(Signal.computedDouble(() -> step.get() / 3.0)),
                Text.of(Signal.computed(() -> step.get() + " / 3    " + labels.get(step.get() - 1))).fontWeight(700),
                Switch.of(step, i -> switch (i) {
                    case 1 -> metadata();
                    case 2 -> checklist();
                    default -> review();
                }), Switch.of(Signal.computed(() -> !result.get().isEmpty()), done ->
                        done ? primary(m.close(), ui::close) : bar(
                                ActionButton.of(m.backStep(), () -> step.update(i -> i - 1))
                                        .disabled(Signal.computedBoolean(() -> step.get() == 1 || running.get())),
                                ActionButton.of(m.cancel(), ui::close),
                                primary(m.nextStep(), this::next).disabled(Signal.computedBoolean(() -> !valid() || step.get() == 3)),
                                primary(m.execute(), this::execute).disabled(Signal.computedBoolean(() -> step.get() != 3 || running.get())))));
        ui.show(export ? m.exportPack() : m.createInstance(), () -> {
            var widget = content.materialize();
            widget.whenActive(scope -> new LauncherClock(widget.runtime(), scope, running::peek,
                    seconds -> advance(widget.animationsEnabled() ? seconds : 2)));
            return widget;
        });
    }

    /// Metadata and target runtime.
    private WidgetSpec metadata() {
        var m = ui.m();
        return column(TextField.controlled(name, name::set).placeholder(m.instanceName()),
                bar(Box.of(ComboBox.controlled(List.of("1.21.4", "1.21.1", "1.20.1"), v -> v, version, version::set)).width(138),
                        Box.of(ComboBox.controlled(List.of(ModLoaderKind.values()), LauncherModels::loaderName, loader, loader::set)).width(145),
                        ui.note(m.icon()), Box.of(ComboBox.controlled(List.of("◆", "★", "▲", "●"), v -> v, icon, icon::set)).width(86)),
                TextField.controlled(author, author::set).placeholder(m.author()),
                TextField.controlled(description, description::set).placeholder(m.packDescription()),
                Text.of(Signal.computed(() -> valid() ? "" : m.nameRequired())));
    }

    /// Validates portable names and prevents overwriting existing results.
    boolean valid() {
        String value = name.get().strip();
        if (value.isEmpty() || value.length() > 60 || author.get().isBlank() || value.endsWith(".")
                || !value.matches("[\\p{L}\\p{N} _&.-]+")) return false;
        if (export) return !store.disk.exists(MockLauncherFileSystem.key(path()));
        return store.instances.get().stream().noneMatch(game -> value.equalsIgnoreCase(game.name()));
    }

    /// Target virtual modpack path.
    private String path() {
        return "/Users/player/Downloads/modpacks/" + name.get().strip() + ".mrpack";
    }

    /// Moves forward only after successful validation.
    void next() {
        if (valid() && step.peek() < 3) step.update(i -> i + 1);
    }

    /// Full set of available paths.
    private @Unmodifiable Set<String> keys() {
        return entries.stream().map(Entry::key).collect(Collectors.toUnmodifiableSet());
    }

    /// Human-readable selected count and byte estimate.
    private WidgetSpec estimate() {
        return Text.of(Signal.computed(() -> ui.m().selected() + " " + selected.get().size() + "  ·  "
                + ui.m().estimated() + " " + FileEntry.formatSize(bytes())));
    }

    /// Includes a small manifest even for an empty bundle.
    long bytes() {
        return 1024 + entries.stream().filter(e -> selected.get().contains(e.key())).mapToLong(Entry::bytes).sum();
    }

    /// Search leaves hidden selections untouched.
    private WidgetSpec checklist() {
        var m = ui.m();
        return column(bar(Box.of(TextField.controlled(query, query::set).placeholder(m.search())).width(180),
                        ActionButton.of(m.selectAll(), () -> selected.set(keys())),
                        ActionButton.of(m.selectNone(), () -> selected.set(Set.of()))),
                Box.of(VirtualList.of(Signal.computed(() -> entries.stream().filter(e ->
                                e.label().toLowerCase(Locale.ROOT).contains(query.get().toLowerCase(Locale.ROOT))).toList()),
                        Entry::key, (item, _) -> Switch.of(item, entry -> check(entry.label(),
                                () -> selected.get().contains(entry.key()), enabled -> {
                                    var next = new HashSet<>(selected.peek());
                                    if (enabled) next.add(entry.key());
                                    else next.remove(entry.key());
                                    selected.set(Set.copyOf(next));
                                }))).estimatedItemExtent(38)).height(260), estimate());
    }

    /// Reviews output and reports progress without opening another overlay.
    private WidgetSpec review() {
        return column(ui.heading(icon.peek() + "  " + name.peek()), ui.note(version.peek() + " · " + loaderName(loader.peek())
                        + " · " + author.peek()), Text.of(description.peek()), estimate(),
                ProgressBar.of(Signal.computedDouble(progress::get)),
                Text.of(Signal.computed(() -> result.get().isEmpty() ? "" : ui.m().complete() + " · " + result.get())));
    }

    /// Begins packaging only once and only from Review.
    void execute() {
        if (step.peek() != 3 || running.peek() || !result.peek().isEmpty() || !valid()) return;
        running.set(true);
        store.context.session().runtime().notifyTickerActive();
    }

    /// Commits selected content at completion. Closing early leaves no partial package.
    void advance(double seconds) {
        if (!running.peek()) return;
        progress.set(Math.min(1, progress.peek() + seconds / 2));
        if (progress.peek() < 1) return;
        running.set(false);
        var paths = selected.peek();
        var manifest = new Manifest(name.peek().strip(), author.peek(), description.peek(), icon.peek(), version.peek(), loader.peek(), paths);
        if (export) {
            store.disk.put(path(), bytes());
            store.manifests.put(path(), manifest);
            result.set(path());
        } else {
            var inventory = new InstanceLibrary.Inventory(
                    Signal.of(source.mods().peek().stream().filter(m -> paths.contains("mods/" + m.id())).toList()),
                    Signal.of(source.resources().peek().stream().filter(p -> paths.contains("resourcepacks/" + p.name())).toList()),
                    Signal.of(source.shaders().peek().stream().filter(p -> paths.contains("shaders/" + p.name())).toList()), List.of());
            var game = store.library.create(manifest.name(), manifest.version(), manifest.loader(), inventory);
            if (paths.contains("config/")) store.library.update(game, game.modCount(), store.instance().config());
            store.manifests.put("instance/" + game.id(), manifest);
            store.selectInstance(game.id());
            result.set(game.name());
        }
    }
}
