package org.glavo.oruto.widgets.filechooser;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable configuration options for {@link FileChooserWidget} and {@link FileChooser}.
@NotNullByDefault
public record FileChooserOptions(
        FileDialogMode mode,
        String title,
        @Nullable Path initialDirectory,
        @Nullable String defaultFileName,
        @Unmodifiable List<FileFilter> filters,
        boolean allowAllFilesFilter,
        boolean showHiddenFiles,
        boolean confirmOverwrite,
        boolean allowCreateDirectory,
        @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> previewBuilder,
        @Nullable Supplier<? extends WidgetSpec> accessoryBuilder
) {
    /// Validates required fields and freezes the filter list.
    public FileChooserOptions {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(title, "title");
        filters = List.copyOf(Objects.requireNonNull(filters, "filters"));
    }

    /// Creates options from a platform-neutral {@link FileDialogRequest} using standard defaults.
    public static FileChooserOptions fromRequest(FileDialogRequest request) {
        Objects.requireNonNull(request, "request");
        return builder(request.mode())
                .title(request.title())
                .initialDirectory(request.initialDirectory())
                .defaultFileName(request.defaultFileName())
                .filters(request.filters())
                .build();
    }

    /// Returns a builder configured for {@code mode}.
    public static Builder builder(FileDialogMode mode) {
        return new Builder(mode);
    }

    /// Returns a copy with an updated {@link #previewBuilder}.
    public FileChooserOptions withPreviewBuilder(
            @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> nextPreviewBuilder) {
        return new FileChooserOptions(mode, title, initialDirectory, defaultFileName, filters,
                allowAllFilesFilter, showHiddenFiles, confirmOverwrite, allowCreateDirectory,
                nextPreviewBuilder, accessoryBuilder);
    }

    /// Returns a copy with an updated {@link #accessoryBuilder}.
    public FileChooserOptions withAccessoryBuilder(
            @Nullable Supplier<? extends WidgetSpec> nextAccessoryBuilder) {
        return new FileChooserOptions(mode, title, initialDirectory, defaultFileName, filters,
                allowAllFilesFilter, showHiddenFiles, confirmOverwrite, allowCreateDirectory,
                previewBuilder, nextAccessoryBuilder);
    }

    /// Returns a copy with an updated {@link #confirmOverwrite} flag.
    public FileChooserOptions withConfirmOverwrite(boolean enabled) {
        return new FileChooserOptions(mode, title, initialDirectory, defaultFileName, filters,
                allowAllFilesFilter, showHiddenFiles, enabled, allowCreateDirectory,
                previewBuilder, accessoryBuilder);
    }

    /// Fluent builder producing immutable {@link FileChooserOptions}.
    @NotNullByDefault
    public static final class Builder {
        /// Dialog selection mode.
        private final FileDialogMode mode;
        /// Dialog heading text.
        private String title;
        /// Optional starting directory.
        private @Nullable Path initialDirectory;
        /// Optional default save filename.
        private @Nullable String defaultFileName;
        /// Ordered file type filters.
        private @Unmodifiable List<FileFilter> filters = List.of();
        /// Whether an "All files" option is offered alongside {@link #filters}.
        private boolean allowAllFilesFilter = true;
        /// Whether dotfiles and OS-hidden entries start visible.
        private boolean showHiddenFiles;
        /// Whether saving over an existing file requires confirmation.
        private boolean confirmOverwrite = true;
        /// Whether creating new directories inside the chooser is permitted.
        private boolean allowCreateDirectory = true;
        /// Optional preview pane builder for wide layouts.
        private @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> previewBuilder;
        /// Optional custom accessory builder rendered in the footer.
        private @Nullable Supplier<? extends WidgetSpec> accessoryBuilder;

        /// Starts a builder for {@code mode}.
        private Builder(FileDialogMode mode) {
            this.mode = Objects.requireNonNull(mode, "mode");
            this.title = defaultTitleFor(mode);
        }

        /// Returns a concise default heading for {@code mode}.
        private static String defaultTitleFor(FileDialogMode mode) {
            return switch (mode) {
                case OPEN_FILE -> "Open File";
                case OPEN_MULTIPLE -> "Open Files";
                case SAVE_FILE -> "Save File";
                case SELECT_DIRECTORY -> "Select Folder";
            };
        }

        /// Sets the dialog title.
        public Builder title(String value) {
            title = Objects.requireNonNull(value, "title");
            return this;
        }

        /// Sets the initial directory to open.
        public Builder initialDirectory(@Nullable Path value) {
            initialDirectory = value;
            return this;
        }

        /// Sets the suggested save filename.
        public Builder defaultFileName(@Nullable String value) {
            defaultFileName = value;
            return this;
        }

        /// Replaces the file type filters.
        public Builder filters(List<FileFilter> value) {
            filters = List.copyOf(Objects.requireNonNull(value, "filters"));
            return this;
        }

        /// Controls whether an "All files" filter choice is appended.
        public Builder allowAllFilesFilter(boolean enabled) {
            allowAllFilesFilter = enabled;
            return this;
        }

        /// Controls initial visibility of hidden files.
        public Builder showHiddenFiles(boolean enabled) {
            showHiddenFiles = enabled;
            return this;
        }

        /// Controls overwrite confirmation in {@link FileDialogMode#SAVE_FILE} mode.
        public Builder confirmOverwrite(boolean enabled) {
            confirmOverwrite = enabled;
            return this;
        }

        /// Controls whether users may create new directories inline.
        public Builder allowCreateDirectory(boolean enabled) {
            allowCreateDirectory = enabled;
            return this;
        }

        /// Sets an optional preview pane builder shown on expanded viewports.
        public Builder previewBuilder(@Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> builder) {
            previewBuilder = builder;
            return this;
        }

        /// Sets an optional custom accessory slot shown in the footer.
        public Builder accessoryBuilder(@Nullable Supplier<? extends WidgetSpec> builder) {
            accessoryBuilder = builder;
            return this;
        }

        /// Builds immutable options.
        public FileChooserOptions build() {
            return new FileChooserOptions(mode, title, initialDirectory, defaultFileName, filters,
                    allowAllFilesFilter, showHiddenFiles, confirmOverwrite, allowCreateDirectory,
                    previewBuilder, accessoryBuilder);
        }
    }
}
