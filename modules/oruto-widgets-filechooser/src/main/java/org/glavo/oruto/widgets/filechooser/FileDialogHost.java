package org.glavo.oruto.widgets.filechooser;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link FileDialogHostWidget}.
@NotNullByDefault
public final class FileDialogHost extends AbstractWidgetSpec<FileDialogHost> {
    /// Descendant subtree receiving injected file dialog and transfer capabilities.
    private final WidgetSpec child;
    /// Policy choosing between native dialogs and the in-app fallback modal.
    private final FileDialogPolicy policy;
    /// Optional pluggable filesystem source (defaults to {@link LocalFileSystemSource#create()}).
    private final @Nullable FileSystemSource fileSystem;
    /// Optional preview builder forwarded to fallback chooser modals.
    private final @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> previewBuilder;
    /// Optional footer accessory builder forwarded to fallback chooser modals.
    private final @Nullable Supplier<? extends WidgetSpec> accessoryBuilder;
    /// Whether save mode confirms before overwriting existing files.
    private final boolean confirmOverwrite;

    /// Full immutable constructor.
    private FileDialogHost(
            WidgetModifiers modifiers,
            WidgetSpec child,
            FileDialogPolicy policy,
            @Nullable FileSystemSource fileSystem,
            @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> previewBuilder,
            @Nullable Supplier<? extends WidgetSpec> accessoryBuilder,
            boolean confirmOverwrite
    ) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.fileSystem = fileSystem;
        this.previewBuilder = previewBuilder;
        this.accessoryBuilder = accessoryBuilder;
        this.confirmOverwrite = confirmOverwrite;
    }

    /// Wraps {@code child} with {@link FileDialogPolicy#NATIVE_WITH_FALLBACK}.
    public static FileDialogHost of(WidgetSpec child) {
        return new FileDialogHost(WidgetModifiers.EMPTY, child, FileDialogPolicy.NATIVE_WITH_FALLBACK,
                null, null, null, true);
    }

    @Override
    protected FileDialogHost withModifiers(WidgetModifiers next) {
        return new FileDialogHost(next, child, policy, fileSystem, previewBuilder, accessoryBuilder, confirmOverwrite);
    }

    /// Returns a copy selecting the dialog delegation policy.
    public FileDialogHost policy(FileDialogPolicy nextPolicy) {
        return new FileDialogHost(modifiers, child, Objects.requireNonNull(nextPolicy, "policy"),
                fileSystem, previewBuilder, accessoryBuilder, confirmOverwrite);
    }

    /// Returns a copy supplying the filesystem source used by in-app chooser modals.
    public FileDialogHost fileSystem(FileSystemSource source) {
        return new FileDialogHost(modifiers, child, policy, Objects.requireNonNull(source, "fileSystem"),
                previewBuilder, accessoryBuilder, confirmOverwrite);
    }

    /// Returns a copy forwarding an optional preview builder to fallback chooser modals.
    public FileDialogHost previewBuilder(
            @Nullable Function<@Nullable FileEntry, @Nullable WidgetSpec> nextPreviewBuilder) {
        return new FileDialogHost(modifiers, child, policy, fileSystem, nextPreviewBuilder,
                accessoryBuilder, confirmOverwrite);
    }

    /// Returns a copy forwarding an optional accessory builder to fallback chooser modals.
    public FileDialogHost accessoryBuilder(@Nullable Supplier<? extends WidgetSpec> nextAccessoryBuilder) {
        return new FileDialogHost(modifiers, child, policy, fileSystem, previewBuilder,
                nextAccessoryBuilder, confirmOverwrite);
    }

    /// Returns a copy enabling or disabling overwrite confirmation in save mode.
    public FileDialogHost confirmOverwrite(boolean enabled) {
        return new FileDialogHost(modifiers, child, policy, fileSystem, previewBuilder,
                accessoryBuilder, enabled);
    }

    @Override
    protected Widget createWidget() {
        var host = FileDialogHostWidget.of(child.materialize())
                .policy(policy)
                .previewBuilder(previewBuilder)
                .accessoryBuilder(accessoryBuilder)
                .confirmOverwrite(confirmOverwrite);
        if (fileSystem != null) host.fileSystem(fileSystem);
        return host;
    }
}
