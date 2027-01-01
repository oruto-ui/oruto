package org.glavo.oruto.example.launcher;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.widgets.ActionButton;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Diagnostic workspaces under the Tools destination.
@NotNullByDefault
final class LauncherToolsView {
    /// Shared controls.
    private final LauncherUI ui;
    /// Whether the editor is in front.
    final Signal<Boolean> editing = Signal.of(false);
    /// Persistent documents.
    final NBTInspectorView inspector;

    /// Initializes local diagnostic state.
    LauncherToolsView(LauncherUI ui) {
        this.ui = ui;
        inspector = new NBTInspectorView(ui);
    }

    /// Selects the editor before activating the page.
    void inspect(WorldSaveEntry world) {
        inspector.open(world);
        editing.set(true);
        ui.store.selectSection(LauncherSection.TOOLS);
    }

    /// Keeps each workspace suspended behind the other.
    WidgetSpec build() {
        var s = ui.store;
        return page(ui.card(bar(choice(ui.m().console(), () -> !editing.get(), () -> editing.set(false)),
                        choice(ui.m().nbt(), editing::get, () -> editing.set(true)))),
                Switch.keepAlive(editing, active -> active ? inspector.build() :
                        ui.card(Text.of(Signal.computed(() -> ui.phase(s.launchPhase.get()))),
                                ActionButton.of(ui.m().stopGame(), s::stopSimulatedGame))));
    }
}
