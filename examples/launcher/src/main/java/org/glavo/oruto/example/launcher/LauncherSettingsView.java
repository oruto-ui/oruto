package org.glavo.oruto.example.launcher;

import java.util.Arrays;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.TextField;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Grouped preferences shared with the launch, queue and preview clocks.
@NotNullByDefault
record LauncherSettingsView(LauncherUI ui) {
    /// Short navigation between independent panels.
    WidgetSpec build() {
        var m = ui.m();
        var tab = Signal.of(0);
        var names = List.of(m.game(), m.appearance(), m.region(), m.diagnostics());
        return page(ui.card(Wrap.create().gap(8).children(java.util.stream.IntStream.range(0, names.size())
                        .mapToObj(i -> choice(names.get(i), () -> tab.get() == i, () -> tab.set(i))).toList())),
                Switch.keepAlive(tab, i -> switch (i) {
                    case 0 -> game();
                    case 1 -> appearance();
                    case 2 -> transfers();
                    default -> diagnostics();
                }));
    }

    /// Global runtime, heap, path and JVM arguments.
    private WidgetSpec game() {
        var m = ui.m();
        var s = ui.store;
        var prefs = s.settings;
        var memory = Signal.computed(() -> (double) prefs.get().memoryMB());
        return ui.card(ui.heading(m.game()), check(m.automatic(), () -> prefs.get().autoMemory(),
                        value -> s.updateSettings(d -> d.autoMemory = value)),
                row(Flex.grow(1, Slider.controlled(512, 16384, 256, memory, n -> s.setMemory(n.intValue()))
                                .disabled(Signal.computedBoolean(() -> prefs.get().autoMemory()))),
                        Box.of(NumberField.controlled(memory, n -> s.setMemory(n.intValue()))
                                .range(512, 16384).step(256).suffix(" MB").fractionDigits(0, 0)
                                .disabled(Signal.computedBoolean(() -> prefs.get().autoMemory()))).width(172)),
                Text.of(Signal.computed(() -> m.ram() + "  " + (prefs.get().autoMemory() ? 4096 : prefs.get().memoryMB()) + " / 16384 MB")),
                ProgressBar.of(Signal.computedDouble(() -> (prefs.get().autoMemory() ? 4096 : prefs.get().memoryMB()) / 16384.0)),
                ui.heading(m.runtime()),
                row(Flex.grow(1, ComboBox.controlled(LauncherStore.RUNTIMES, r -> r.label() + " " + r.version() + " · " + r.arch(),
                                Signal.computed(() -> LauncherStore.RUNTIMES.stream()
                                        .filter(r -> prefs.get().selectedJavaPath().startsWith(r.path())).findFirst().orElseThrow()),
                                r -> s.updateSettings(d -> d.selectedJavaPath = r.path()))),
                        ActionButton.of(m.browse(), this::browseJava).testTag("browse-java")),
                Text.of(Signal.computed(() -> prefs.get().selectedJavaPath())),
                ui.heading(m.directory()),
                row(Flex.grow(1, Text.of(Signal.computed(() -> prefs.get().defaultGameDir()))),
                        ActionButton.of(m.browse(), () -> ui.browse(m.directory(), prefs.peek().defaultGameDir(),
                                FileDialogMode.SELECT_DIRECTORY, path -> s.updateSettings(d -> d.defaultGameDir = path)))),
                ui.note(m.arguments()), TextField.controlled(Signal.computed(() -> prefs.get().jvmArgs()),
                        text -> s.updateSettings(d -> d.jvmArgs = text)));
    }

    /// Only the virtual runtime binaries are accepted.
    void browseJava() {
        ui.browse(ui.m().runtime(), "/opt/jdks", FileDialogMode.OPEN_FILE, path -> {
            if (LauncherStore.RUNTIMES.stream().anyMatch(r -> r.path().equals(path) || (r.path() + "w").equals(path))) {
                ui.store.updateSettings(d -> d.selectedJavaPath = path);
            }
        });
    }

    /// Theme, palette, scenic swatches and motion.
    private WidgetSpec appearance() {
        var m = ui.m();
        var s = ui.store;
        var ctx = s.context;
        var p = s.settings;
        return ui.card(ui.heading(m.appearance()), ui.familyPicker(),
                bar(choice(m.system(), () -> ctx.followSystem().get(), () -> ctx.setThemeAppearance(null)),
                        choice(m.light(), () -> !ctx.followSystem().get() && ctx.theme().get().appearance() == ThemeAppearance.LIGHT,
                                () -> ctx.setThemeAppearance(ThemeAppearance.LIGHT)),
                        choice(m.dark(), () -> !ctx.followSystem().get() && ctx.theme().get().appearance() == ThemeAppearance.DARK,
                                () -> ctx.setThemeAppearance(ThemeAppearance.DARK))),
                ui.note(m.accent()), Wrap.create().gap(6).children(LauncherStore.ACCENTS.stream().map(rgb ->
                        ActionButton.of(m.accent() + " " + (LauncherStore.ACCENTS.indexOf(rgb) + 1),
                                Box.empty().size(23, 23).cornerRadius(12).background(Color.argb8(0xff000000 | rgb)),
                                () -> s.updateSettings(d -> d.customAccentIndex = LauncherStore.ACCENTS.indexOf(rgb)))
                                .controlStyle(ControlStyle.OUTLINE)).toList()),
                Wrap.create().gap(10).children(Arrays.stream(BackdropPreset.values()).map(preset ->
                        Box.of(column(Box.of(() -> new LauncherBackdrop(preset, 0)).height(68).cornerRadius(10).clipContent(true),
                                choice(scenery(preset), () -> p.get().backdropPreset() == preset,
                                        () -> s.updateSettings(d -> d.backdropPreset = preset)))).width(150)).toList()),
                ui.note(m.opacity()), Slider.controlled(0.72, 1, 0.01, Signal.computed(() -> p.get().glassOpacity()),
                        n -> s.updateSettings(d -> d.glassOpacity = n)),
                ui.note(m.blur()), Slider.controlled(0, 18, 1, Signal.computed(() -> p.get().blur()),
                        n -> s.updateSettings(d -> d.blur = n)),
                check(m.reduced(), () -> p.get().reducedMotion(), v -> s.updateSettings(d -> d.reducedMotion = v)));
    }

    /// Localized landscape captions.
    private String scenery(BackdropPreset preset) {
        return switch (preset) {
            case TWILIGHT_PEAKS -> ui.m().peaks();
            case EMERALD_VALLEY -> ui.m().valley();
            case DEEP_SLATE -> ui.m().slate();
            case NETHER_DUSK -> ui.m().dusk();
            case CLEAN_SURFACE -> ui.m().solid();
        };
    }

    /// Transfer scheduling and validation policy.
    private WidgetSpec transfers() {
        var m = ui.m();
        var s = ui.store;
        return ui.card(ui.heading(m.region()), ComboBox.controlled(List.of(Mirror.values()), mirror -> switch (mirror) {
                    case OFFICIAL -> m.official();
                    case BALANCED -> m.balanced();
                    case CACHE -> m.cache();
                }, Signal.computed(() -> s.settings.get().mirrorSource()), v -> s.updateSettings(d -> d.mirrorSource = v)),
                Text.of(Signal.computed(() -> m.concurrent() + " · " + s.settings.get().maxConcurrentDownloads())),
                Slider.controlled(1, 16, 1, Signal.computed(() -> (double) s.settings.get().maxConcurrentDownloads()),
                        n -> s.updateSettings(d -> d.maxConcurrentDownloads = n.intValue())),
                check(m.checksum(), () -> s.settings.get().verify(), v -> s.updateSettings(d -> d.verify = v)));
    }

    /// Live host information and preference reset.
    private WidgetSpec diagnostics() {
        var m = ui.m();
        var s = ui.store;
        return ui.card(ui.heading(m.diagnostics()), ui.note(m.renderer() + " · " + s.context.activeBackendLabel()),
                ActionButton.of(m.language(), s::toggleLanguage),
                ActionButton.of(m.reset(), () -> ui.confirm(m.reset(), m.reset(), () -> {
                    s.settings.set(LauncherStore.defaults());
                    s.downloads.rebalance();
                    s.applyTheme(ThemeFamily.SPECTRUM_2);
                    s.context.setThemeAppearance(null);
                    s.context.setLocale(null);
                })));
    }
}
