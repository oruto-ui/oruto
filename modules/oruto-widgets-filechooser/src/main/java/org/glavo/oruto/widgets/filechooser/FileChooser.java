package org.glavo.oruto.widgets.filechooser;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link FileChooserWidget}.
@NotNullByDefault
public final class FileChooser extends AbstractWidgetSpec<FileChooser> {
    /// Immutable chooser configuration.
    private final FileChooserOptions options;
    /// Callback invoked with confirmed absolute paths.
    private final Consumer<@Unmodifiable List<Path>> onConfirm;
    /// Callback invoked when the user cancels selection.
    private final Runnable onCancel;
    /// Optional pluggable filesystem source (defaults to {@link LocalFileSystemSource#create()}).
    private final @Nullable FileSystemSource fileSystem;
    /// Optional imperative controller attached while mounted.
    private final @Nullable FileChooserController controller;

    /// Full immutable constructor.
    private FileChooser(
            WidgetModifiers modifiers,
            FileChooserOptions options,
            Consumer<@Unmodifiable List<Path>> onConfirm,
            Runnable onCancel,
            @Nullable FileSystemSource fileSystem,
            @Nullable FileChooserController controller
    ) {
        super(modifiers);
        this.options = Objects.requireNonNull(options, "options");
        this.onConfirm = Objects.requireNonNull(onConfirm, "onConfirm");
        this.onCancel = Objects.requireNonNull(onCancel, "onCancel");
        this.fileSystem = fileSystem;
        this.controller = controller;
    }

    /// Creates a file chooser spec from explicit {@link FileChooserOptions}.
    public static FileChooser of(
            FileChooserOptions options,
            Consumer<@Unmodifiable List<Path>> onConfirm,
            Runnable onCancel
    ) {
        return new FileChooser(WidgetModifiers.EMPTY, options, onConfirm, onCancel, null, null);
    }

    /// Creates a file chooser spec from a platform-neutral {@link FileDialogRequest}.
    public static FileChooser of(
            FileDialogRequest request,
            Consumer<@Unmodifiable List<Path>> onConfirm,
            Runnable onCancel
    ) {
        return of(FileChooserOptions.fromRequest(request), onConfirm, onCancel);
    }

    @Override
    protected FileChooser withModifiers(WidgetModifiers next) {
        return new FileChooser(next, options, onConfirm, onCancel, fileSystem, controller);
    }

    /// Returns a copy backed by {@code source}.
    public FileChooser fileSystem(FileSystemSource source) {
        return new FileChooser(modifiers, options, onConfirm, onCancel,
                Objects.requireNonNull(source, "fileSystem"), controller);
    }

    /// Returns a copy attaching an optional {@link FileChooserController}.
    public FileChooser controller(@Nullable FileChooserController nextController) {
        return new FileChooser(modifiers, options, onConfirm, onCancel, fileSystem, nextController);
    }

    /// Returns a copy supplying a preview pane builder for wide viewports.
    public FileChooser previewBuilder(
            @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> previewBuilder) {
        return new FileChooser(modifiers, options.withPreviewBuilder(previewBuilder),
                onConfirm, onCancel, fileSystem, controller);
    }

    /// Returns a copy supplying a custom footer accessory builder.
    public FileChooser accessoryBuilder(@Nullable Supplier<? extends WidgetSpec> accessoryBuilder) {
        return new FileChooser(modifiers, options.withAccessoryBuilder(accessoryBuilder),
                onConfirm, onCancel, fileSystem, controller);
    }

    /// Returns a copy enabling or disabling overwrite confirmation in save mode.
    public FileChooser confirmOverwrite(boolean enabled) {
        return new FileChooser(modifiers, options.withConfirmOverwrite(enabled),
                onConfirm, onCancel, fileSystem, controller);
    }

    @Override
    protected Widget createWidget() {
        var widget = FileChooserWidget.of(options, onConfirm, onCancel);
        if (fileSystem != null) widget.fileSystem(fileSystem);
        if (controller != null) widget.controller(controller);
        return widget;
    }
}
