package org.glavo.oruto.example.launcher;

import java.util.Arrays;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.ProgressBar;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Account switcher, retained destinations and persistent launch dock.
@NotNullByDefault
record LauncherSidebarView(LauncherUI ui, LauncherAssets assets) {
    /// Short destination names avoid truncating translations.
    private String compactLabel(LauncherSection section) {
        var m = ui.m();
        return switch (section) {
            case HOME -> m.railHome();
            case INSTANCES -> m.railInstances();
            case DOWNLOAD -> m.railDownload();
            case ACCOUNTS -> m.railAccounts();
            case TOOLS -> m.railTools();
            case SETTINGS -> m.railSettings();
        };
    }

    /// Collapses to a rail with short labels on small windows.
    WidgetSpec build(boolean compact) {
        var s = ui.store;
        var nav = Arrays.stream(LauncherSection.values()).map(section ->
                Box.of(ActionButton.of(Signal.computed(() -> {
                    String name = ui.label(section);
                    String status = section == LauncherSection.TOOLS && s.launchPhase.get() == LaunchPhase.RUNNING ? "  ●" : "";
                    if (section == LauncherSection.TOOLS && s.launchPhase.get() == LaunchPhase.CRASHED) status = "  !";
                    if (section == LauncherSection.DOWNLOAD && s.downloads.active() > 0) status = "  " + s.downloads.active();
                    return (compact ? compactLabel(section) : name) + status;
                }), () -> s.selectSection(section)).variant(Signal.computed(() -> s.activeSection.get() == section
                        ? ControlVariant.ACCENT : ControlVariant.SECONDARY))
                        .controlStyle(ControlStyle.QUIET)
                        .semanticName(ui.label(section)).testTag("nav-" + section.name()))
                        .background(Signal.computed(() -> Brush.solid(s.activeSection.get() == section
                                ? ui.palette().selectionFill() : Color.TRANSPARENT))).cornerRadius(10)).toList();
        var profile = Switch.of(Signal.computed(s::account), a -> {
            var face = ActionButton.of(a.name(), assets.avatar(a.skin()).fixedSize(32, 32),
                    () -> s.selectSection(LauncherSection.ACCOUNTS)).controlStyle(ControlStyle.QUIET);
            return compact ? face : column(row(face, Flex.grow(1, column(ui.heading(a.name()), ui.note(ui.kind(a.kind()))).gap(2))),
                    Switch.of(s.accounts, all -> ComboBox.controlled(all, AccountProfile::name,
                            Signal.computed(s::account), account -> s.selectAccount(account.id()))));
        });
        var dock = compact ? column(ActionButton.of("▶", s::launchOrConsole).semanticName(ui.m().launch()))
                : column(ui.instancePicker(), Text.of(Signal.computed(() -> s.instance().badge())).fontSize(13),
                        ui.launchButton().testTag("dock-launch"));
        return Box.of(column(Flex.grow(1, ScrollView.vertical(column(profile,
                        Flex.column(nav).gap(9).crossAxisAlignment(CrossAxisAlignment.STRETCH)))
                        .fitWidth(true)), dock, ProgressBar.of(Signal.computedDouble(() -> s.launchProgress.get()))))
                .background(ui.surface()).width(compact ? 94 : 248).padding(compact ? 8 : 17).cornerRadius(18);
    }
}
