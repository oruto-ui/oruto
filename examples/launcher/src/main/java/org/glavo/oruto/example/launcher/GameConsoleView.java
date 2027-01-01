package org.glavo.oruto.example.launcher;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.terminal.Terminal;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.TextField;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Terminal playback controls and one-click crash recovery.
@NotNullByDefault
record GameConsoleView(LauncherUI ui) {
    /// Shows the live stream and an automatic diagnosis banner.
    WidgetSpec build() {
        var s = ui.store;
        var log = s.log;
        var m = ui.m();
        var scenario = Signal.of(CrashScenario.OUT_OF_MEMORY);
        return ui.card(bar(primary(m.launch(), s::startSimulatedLaunch).disabled(Signal.computedBoolean(() ->
                                s.starting() || s.launchPhase.get() == LaunchPhase.RUNNING)),
                        ActionButton.of(m.stopGame(), s::stopSimulatedGame),
                        Box.of(ComboBox.controlled(List.of(CrashScenario.values()), item -> switch (item) {
                            case OUT_OF_MEMORY -> m.memoryError();
                            case MISSING_DEPENDENCY -> m.dependencyError();
                            case OPENGL_CONTEXT -> m.gpuError();
                        }, scenario, scenario::set)).width(215),
                        ActionButton.of(m.crash(), () -> log.crash(scenario.peek()))),
                Switch.of(log.failure, error -> {
                    if (error.isEmpty()) return Box.empty();
                    var cause = log.diagnose(error);
                    return column(ui.heading(cause.title()), Text.of(cause.summary()),
                            bar(ui.note(cause.culprit()), primary(cause.fixLabel(), log::fix)));
                }),
                bar(Box.of(TextField.controlled(log.search, value -> {
                            log.search.set(value);
                            log.replay();
                        }).clearable(true).placeholder(m.find())).width(180),
                        level("*"), level("INFO"), level("WARN"), level("ERROR"),
                        check(m.freeze(), log.paused::get, pause -> {
                            log.paused.set(pause);
                            if (!pause) log.replay();
                        }), ActionButton.of(m.clear(), log::clear), ActionButton.of(m.copy(), this::copy)),
                Box.of(Terminal.of(log.session).fontSize(13).testTag("game-console")).height(350));
    }

    /// Replays only matching lines without changing launch state.
    private ActionButton level(String value) {
        var log = ui.store.log;
        return choice(value.equals("*") ? ui.m().all() : value, () -> log.level.get().equals(value), () -> {
            log.level.set(value);
            log.replay();
        });
    }

    /// Falls back to selectable text on hosts without a clipboard.
    private void copy() {
        var s = ui.store;
        @Nullable var clipboard = s.context.host().queryCapability(ClipboardCapability.class);
        if (clipboard == null) {
            ui.show(ui.m().copyManual(), column(Box.of(ScrollView.vertical(Text.of(s.log.text()).selectable(true))).height(310),
                    ActionButton.of(ui.m().close(), ui::close)));
        } else clipboard.write(DataTransfer.ofText(s.log.text()));
    }
}
