package org.glavo.oruto.example.launcher;

import java.util.List;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ProgressBar;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Launch dashboard with live status, play history and library totals.
@NotNullByDefault
record LauncherHomeView(LauncherUI ui) {
    /// Assembles the dashboard without rebuilding the scroll viewport on launch ticks.
    WidgetSpec build() {
        var s = ui.store;
        var m = ui.m();
        var hero = Box.of(Stack.of(
                Switch.of(Signal.computed(() -> s.settings.get().backdropPreset()), p -> () -> new LauncherBackdrop(p, 0)),
                Box.of(Box.of(column(ui.note(m.featured()).fontWeight(700).letterSpacing(2),
                        Text.of(Signal.computed(() -> s.instance().name())).fontSize(31).fontWeight(800).maxLines(1),
                        Text.of(Signal.computed(() -> s.instance().badge() + "  /  " + s.account().name())),
                        bar(ui.launchButton().testTag("home-launch"), ActionButton.of(m.stopGame(), s::stopSimulatedGame)
                                .disabled(Signal.computedBoolean(() -> s.launchPhase.get() == LaunchPhase.IDLE))),
                        Text.of(Signal.computed(() -> "●  " + ui.phase(s.launchPhase.get()))).fontWeight(600)))
                        .padding(22).background(ui.surface()).cornerRadius(14).maxWidth(400)).padding(16))
                .alignment(Alignment.CENTER_LEFT))
                .height(254).clipContent(true).cornerRadius(18);
        var timeline = List.of(LaunchPhase.CHECKING_FILES, LaunchPhase.PREPARING_LIBS, LaunchPhase.LAUNCHING_JVM, LaunchPhase.RUNNING)
                .stream().map(p -> ui.note(ui.phase(p)).fontWeight(600).color(Signal.computed(() ->
                        s.launchPhase.get() == p ? ui.palette().accent() : ui.palette().textSecondary()))).toList();
        return page(hero,
                ui.card(Wrap.create().children(timeline).gap(20), ProgressBar.of(Signal.computedDouble(() -> s.launchProgress.get()))),
                Switch.of(s.instances, all -> ResponsiveGrid.of(154, stat(m.installed(), "" + all.size()),
                        stat(m.mods(), "" + all.stream().mapToInt(GameInstance::modCount).sum()),
                        stat(m.playtime(), all.stream().mapToInt(GameInstance::totalMinutes).sum() / 60 + " h"),
                        ui.card(ui.note(m.memory()), Text.of(Signal.computed(() -> s.memoryMB() + " MB")).fontSize(19).fontWeight(700))).maxColumns(4).gap(12)),
                ui.card(ui.heading(m.recent()), Switch.of(s.instances, all -> Wrap.create().gap(10).children(all.stream()
                        .map(i -> choice(i.name() + "  ·  " + i.lastPlayed(), () -> i.id() == s.selectedInstanceId.get(),
                                () -> s.selectInstance(i.id()))).toList()))),
                ui.card(ui.heading(m.shortcuts()), bar(ActionButton.of(m.accounts(), () -> s.selectSection(LauncherSection.ACCOUNTS)),
                        ActionButton.of(m.download(), () -> s.selectSection(LauncherSection.DOWNLOAD)),
                        ActionButton.of(m.settings(), () -> s.selectSection(LauncherSection.SETTINGS))), ui.note(m.news())));
    }

    /// One library metric.
    private WidgetSpec stat(String label, String value) {
        return ui.card(ui.note(label), ui.heading(value));
    }
}
