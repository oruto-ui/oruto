package org.glavo.oruto.example.launcher;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Selected installation, local content and per-instance launch overrides.
@NotNullByDefault
final class InstanceManagerView {
    /// Window services.
    private final LauncherUI ui;
    /// World editor destination.
    private final LauncherToolsView tools;
    /// Current manifest view.
    final ModManagerView mods;
    /// Active content category.
    final Signal<Integer> tab = Signal.of(0);

    /// Keeps filters independent from the selected installation.
    InstanceManagerView(LauncherUI ui, LauncherToolsView tools) {
        this.tools = tools;
        this.ui = ui;
        mods = new ModManagerView(ui);
    }

    /// Provides responsive controls above each content page.
    WidgetSpec build() {
        var m = ui.m();
        var s = ui.store;
        var labels = List.of(m.mods(), m.resources(), m.shaders(), m.worlds(), m.config());
        return page(ui.card(bar(Box.of(ui.instancePicker()).width(210), ui.wizardActions(),
                        ActionButton.of(m.folder(), () -> ui.browse(m.folder(), s.directory(), FileDialogMode.SELECT_DIRECTORY, _ -> {}))),
                Wrap.create().gap(6).children(java.util.stream.IntStream.range(0, labels.size()).mapToObj(i ->
                        choice(labels.get(i), () -> tab.get() == i, () -> tab.set(i))).toList())),
                ui.card(Switch.keepAlive(tab, i -> i == 0 ? mods.build() : Switch.of(s.selectedInstanceId, _ -> {
                    var inventory = s.library.current();
                    return switch (i) {
                        case 1 -> packs(inventory.resources());
                        case 2 -> packs(inventory.shaders());
                        case 3 -> Flex.column(inventory.worlds().stream().map(this::world).toList()).gap(14);
                        default -> config();
                    };
                }))));
    }

    /// Toggles packs without touching other instances.
    private WidgetSpec packs(Signal<@Unmodifiable List<PackEntry>> source) {
        return Switch.of(source, items -> Flex.column(items.stream().map(pack ->
                row(check(pack.name(), pack::enabled, active -> source.set(items.stream().map(item -> item == pack
                                ? new PackEntry(item.name(), item.sizeBytes(), active) : item).toList())),
                        ui.note(FileEntry.formatSize(pack.sizeBytes())))).toList()).gap(12));
    }

    /// World metadata and save location.
    private WidgetSpec world(WorldSaveEntry world) {
        return bar(ui.heading(world.name()), Badge.of(switch (world.gameMode()) {
                    case "Creative" -> ui.m().creative();
                    case "Hardcore" -> ui.m().hardcore();
                    default -> ui.m().survival();
                }), ui.note(ui.m().seed() + " " + world.seed() + " · " + FileEntry.formatSize(world.sizeBytes())
                        + " · " + world.lastPlayed()), ActionButton.of(ui.m().inspect(), () -> tools.inspect(world)));
    }

    /// Stages instance overrides until saved.
    private WidgetSpec config() {
        var s = ui.store;
        var m = ui.m();
        var c = s.instance().config();
        var memory = Signal.of((double) c.memoryMB());
        var args = Signal.of(c.jvmArgs());
        var javaPath = Signal.of(c.javaPath());
        var dir = Signal.of(c.gameDir());
        var width = Signal.of((double) c.windowWidth());
        var height = Signal.of((double) c.windowHeight());
        var full = Signal.of(c.fullscreen());
        var invalidJava = Signal.computedBoolean(() -> !s.disk.validPath(javaPath.get(), false));
        var invalidDir = Signal.computedBoolean(() -> !s.disk.validPath(dir.get(), true));
        return column(ui.note(m.inherit()), NumberField.controlled(memory, memory::set).range(0, 16384).step(512).suffix(" MB"),
                TextField.controlled(javaPath, javaPath::set).placeholder(m.runtime()).invalid(invalidJava),
                TextField.controlled(dir, dir::set).placeholder(m.directory()).invalid(invalidDir),
                TextField.controlled(args, args::set).placeholder(m.arguments()),
                row(Flex.grow(1, NumberField.controlled(width, width::set).range(320, 7680)), ui.note("×"),
                        Flex.grow(1, NumberField.controlled(height, height::set).range(240, 4320))),
                check(m.fullscreen(), full::get, full::set), primary(m.save(), () ->
                        s.library.update(s.instance(), s.instance().modCount(), new InstanceConfig(
                                memory.peek().intValue(), javaPath.peek(), dir.peek(), args.peek(),
                                width.peek().intValue(), height.peek().intValue(), full.peek())))
                        .disabled(Signal.computedBoolean(() -> invalidJava.get() || invalidDir.get())));
    }
}
