package org.glavo.oruto.example.launcher;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.BreakpointSwitch;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ActionButton;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// One window with hibernating workspaces and shared host controls.
@NotNullByDefault
final class LauncherShell {
    /// Launcher services.
    final LauncherUI ui;
    /// Retains scroll offsets and editing state.
    final KeepAliveController<LauncherSection> pages = new KeepAliveController<>();
    /// Retains the orbit across language changes.
    final AccountSkinView studio;
    /// Instance content and selection.
    final InstanceManagerView manager;
    /// Console and save editor.
    final LauncherToolsView tools;
    /// Pinned procedural artwork.
    private final LauncherAssets assets;

    /// Prepares shared resources before mounting.
    LauncherShell(LauncherStore store) {
        ui = new LauncherUI(store);
        assets = new LauncherAssets(store.context.images());
        studio = new AccountSkinView(ui, assets);
        tools = new LauncherToolsView(ui);
        manager = new InstanceManagerView(ui, tools);
    }

    /// Builds the window and binds the startup clock to its lifetime.
    Widget buildRoot() {
        var s = ui.store;
        var background = Switch.of(Signal.computed(() -> new Landscape(s.settings.get().backdropPreset(),
                (float) s.settings.get().blur())), style -> () -> new LauncherBackdrop(style.preset(), style.blur()));
        var sidebar = new LauncherSidebarView(ui, assets);
        var rail = Switch.of(s.context.locale(), _ -> BreakpointSwitch.ofCompact(850, sidebar::build));
        var body = Flex.row(rail, Flex.grow(1, Switch.keepAlive(s.activeSection, key ->
                Switch.of(s.context.locale(), _ -> workspace(key))).cacheController(pages)))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).gap(16);
        var content = column(Switch.of(s.context.locale(), _ -> BreakpointSwitch.ofCompact(760, this::header)), Flex.grow(1, body));
        var root = Stack.of(background, Box.of(content).padding(16), ui.overlay())
                .animationsEnabled(Signal.computedBoolean(() -> !s.settings.get().reducedMotion())).materialize();
        root.whenActive(scope -> new LauncherClock(root.runtime(), scope, s::starting,
                seconds -> s.stepLaunch(root.animationsEnabled() ? seconds : 3)));
        root.whenActive(scope -> new LauncherClock(root.runtime(), scope,
                () -> s.downloads.active() > 0, s.downloads::step));
        root.whenActive(scope -> new LauncherClock(root.runtime(), scope,
                () -> s.launchPhase.peek() == LaunchPhase.RUNNING, s.log::step));
        return root;
    }

    /// Background inputs independent of other preferences.
    @NotNullByDefault
    private record Landscape(BackdropPreset preset, float blur) {}

    /// Keeps appearance and language controls reachable on narrow windows.
    private WidgetSpec header(boolean compact) {
        var s = ui.store;
        var toggle = ActionButton.of(Signal.computed(() ->
                s.context.theme().get().appearance() == ThemeAppearance.DARK ? ui.m().light() : ui.m().dark()),
                s.context::toggleTheme);
        var language = ActionButton.of(ui.m().language(), s::toggleLanguage);
        var title = Text.of(Signal.computed(() ->
                (compact ? "" : "ORUTO    /    ") + ui.label(s.activeSection.get()))).fontWeight(700).fontSize(18);
        return Box.of(compact ? bar(title, toggle, language)
                : row(Flex.grow(1, title), Box.of(ui.familyPicker()).width(165), toggle, language))
                .padding(16, 10).cornerRadius(15).background(ui.surface());
    }

    /// Creates a page on its first visit.
    private WidgetSpec workspace(LauncherSection section) {
        return switch (section) {
            case HOME -> new LauncherHomeView(ui).build();
            case INSTANCES -> manager.build();
            case ACCOUNTS -> studio.build();
            case SETTINGS -> new LauncherSettingsView(ui).build();
            case DOWNLOAD -> new DownloadCenterView(ui).build();
            case TOOLS -> tools.build();
        };
    }

    /// Exercises navigation and deterministic startup on the CPU host.
    void runSmokeChecks() {
        var s = ui.store;
        s.startSimulatedLaunch();
        s.stepLaunch(3);
        for (var section : LauncherSection.values()) {
            s.selectSection(section);
            s.context.session().commit();
        }
        s.stopSimulatedGame();
        s.selectSection(LauncherSection.HOME);
    }
}
