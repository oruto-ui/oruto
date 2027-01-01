package org.glavo.oruto.example.launcher;

import java.util.List;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.widgets.filechooser.FileChooser;
import org.glavo.oruto.widgets.filechooser.FileChooserOptions;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.Modal;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Shared presentation and modal interactions for a single launcher window.
@NotNullByDefault
final class LauncherUI {
    /// State shared by every page.
    final LauncherStore store;
    /// Controls the window's focus-trapping modal.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Built afresh for each dialog.
    private WidgetSpec dialog = Box.empty();

    /// Connects controls to the window.
    LauncherUI(LauncherStore store) {
        this.store = store;
    }

    /// Strings for the current page language.
    LauncherMessages m() {
        return store.messages();
    }

    /// Live color roles.
    ThemePalette palette() {
        return store.context.theme().get().palette();
    }

    /// Single-line group heading.
    Text heading(String title) {
        return Text.of(title).fontSize(18).fontWeight(700).color(Signal.computed(() -> palette().textPrimary()));
    }

    /// Secondary information.
    Text note(String label) {
        return Text.of(label).fontSize(13).color(Signal.computed(() -> palette().textSecondary()));
    }

    /// A full-width vertical group.
    static Flex column(WidgetSpec... children) {
        return Flex.column(children).crossAxisAlignment(CrossAxisAlignment.STRETCH).gap(12);
    }

    /// An inline control group.
    static Flex row(WidgetSpec... children) {
        return Flex.row(children).crossAxisAlignment(CrossAxisAlignment.CENTER).gap(10);
    }

    /// A toolbar that can flow onto another line.
    static Wrap bar(WidgetSpec... children) {
        return Wrap.of(children).gap(8);
    }

    /// Scrollable content with a stable outer viewport.
    static ScrollView page(WidgetSpec... children) {
        return ScrollView.vertical(column(children).gap(16)).fitWidth(true);
    }

    /// A primary action.
    static ActionButton primary(String label, Runnable action) {
        return ActionButton.of(label, action).variant(ControlVariant.ACCENT);
    }

    /// Toggle backed by a domain predicate.
    static Checkbox check(String label, BooleanSupplier checked, Consumer<Boolean> change) {
        return Checkbox.controlled(label, Signal.computed(() -> checked.getAsBoolean() ? CheckState.CHECKED : CheckState.UNCHECKED),
                state -> change.accept(state == CheckState.CHECKED));
    }

    /// Compact selected-state button.
    static ActionButton choice(String label, BooleanSupplier selected, Runnable select) {
        return ActionButton.of(label, select).variant(Signal.computed(() ->
                selected.getAsBoolean() ? ControlVariant.ACCENT : ControlVariant.SECONDARY));
    }

    /// Glass-tinted panels share a single surface opacity.
    Box card(WidgetSpec... children) {
        return Box.of(column(children)).padding(18).cornerRadius(16).background(surface());
    }

    /// Adjusts tint without changing theme contrast roles.
    ReadableSignal<Brush> surface() {
        return Signal.computed(() -> {
            var color = palette().surface().toSRGB();
            return Brush.solid(Color.srgb(color.c0(), color.c1(), color.c2(), (float) store.settings.get().glassOpacity()));
        });
    }

    /// Localized top-level destination.
    String label(LauncherSection section) {
        return switch (section) {
            case HOME -> m().home();
            case INSTANCES -> m().instances();
            case DOWNLOAD -> m().download();
            case ACCOUNTS -> m().accounts();
            case TOOLS -> m().tools();
            case SETTINGS -> m().settings();
        };
    }

    /// Source of a profile.
    String kind(AccountKind kind) {
        return switch (kind) {
            case CLOUD -> m().cloud();
            case OFFLINE -> m().offline();
            case CUSTOM_AUTH -> m().custom();
        };
    }

    /// Startup milestone.
    String phase(LaunchPhase phase) {
        return switch (phase) {
            case IDLE -> m().ready();
            case CHECKING_FILES -> m().verify();
            case PREPARING_LIBS -> m().libraries();
            case LAUNCHING_JVM -> m().jvm();
            case RUNNING -> m().running();
            case CRASHED -> m().crashed();
        };
    }

    /// Shared launch command for dashboard and dock.
    ActionButton launchButton() {
        return ActionButton.of(Signal.computed(() -> switch (store.launchPhase.get()) {
            case IDLE -> m().launch();
            case RUNNING, CRASHED -> m().console();
            default -> phase(store.launchPhase.get());
        }), store::launchOrConsole).variant(ControlVariant.ACCENT).disabled(Signal.computedBoolean(store::starting));
    }

    /// Current installation, refreshed on library changes.
    WidgetSpec instancePicker() {
        return Switch.of(store.instances, items -> ComboBox.controlled(items, GameInstance::name,
                Signal.computed(store::instance), item -> store.selectInstance(item.id())));
    }

    /// Host theme picker.
    WidgetSpec familyPicker() {
        return ComboBox.controlled(List.of(ThemeFamily.values()), family -> switch (family) {
            case SPECTRUM_2 -> "Spectrum 2";
            case MATERIAL_3 -> "Material 3";
            case FLUENT_2 -> "Fluent 2";
        }, store.themeFamily, store::applyTheme);
    }

    /// Entry points shared by the library and catalog.
    WidgetSpec wizardActions() {
        return bar(ActionButton.of(m().createInstance(), () -> new LauncherWizardDialog(this, false).show()),
                ActionButton.of(m().exportPack(), () -> new LauncherWizardDialog(this, true).show()));
    }

    /// Mounted once at the top level for focus restoration.
    Modal overlay() {
        return Modal.controlled(open, open::set, () -> dialog).maxWidth(850).maxHeight(690).framed(false);
    }

    /// Shows a titled dialog.
    void show(String title, WidgetSpec content) {
        dialog = Box.of(column(heading(title), content)).padding(20).cornerRadius(18)
                .background(Signal.computed(() -> Brush.solid(palette().surfaceElevated())));
        open.set(true);
    }

    /// Closes the active overlay.
    void close() {
        open.set(false);
    }

    /// Dialog footer shared by editors and confirmations.
    WidgetSpec actions(String confirm, Runnable accept, BooleanSupplier valid) {
        return bar(primary(confirm, accept).disabled(Signal.computedBoolean(() -> !valid.getAsBoolean())),
                ActionButton.of(m().cancel(), this::close));
    }

    /// Opens the virtual disk with optional extension filters.
    void browse(String title, String directory, FileDialogMode mode, Consumer<String> accept, String... extensions) {
        browse(store.disk, title, directory, mode, accept, extensions);
    }

    /// Restricts browsing to the given virtual tree.
    void browse(MockLauncherFileSystem source, String title, String directory, FileDialogMode mode,
                Consumer<String> accept, String... extensions) {
        var options = FileChooserOptions.builder(mode).title(title).initialDirectory(MockLauncherFileSystem.key(directory))
                .allowCreateDirectory(mode == FileDialogMode.SELECT_DIRECTORY).allowAllFilesFilter(extensions.length == 0)
                .filters(extensions.length == 0 ? List.of() : List.of(new FileFilter(title, List.of(extensions)))).build();
        var chooser = FileChooser.of(options, paths -> {
            close();
            accept.accept(MockLauncherFileSystem.display(paths.getFirst()));
        }, this::close).fileSystem(source);
        var dispatchers = new TaskDispatchers(store.context.jobs(), store.context.host().eventLoop()::post,
                ProgressDeliveryPolicy.FRAME_PACED);
        show(title, EnvironmentScope.with(TaskDispatchers.KEY, dispatchers, Box.of(chooser).height(520)));
    }

    /// Asks before discarding data.
    void confirm(String title, String label, Runnable action) {
        show(title, actions(label, () -> {
            action.run();
            close();
        }, () -> true));
    }
}
