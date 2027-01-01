package org.glavo.oruto.widgets.filechooser;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.task.RestartableTask;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.UITask;
import org.glavo.oruto.core.task.UITaskState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.host.ItemActivationPolicy;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.BreadcrumbItem;
import org.glavo.oruto.widgets.BreadcrumbWidget;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.glavo.oruto.widgets.ButtonBarWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.InlineAlertWidget;
import org.glavo.oruto.widgets.SearchFieldWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.SplitPaneWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.collection.SortFilterProxy;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java, theme-aware, responsive file chooser widget backed by an asynchronous {@link FileSystemSource}.
@NotNullByDefault
public final class FileChooserWidget extends Component implements FileChooserController.Target {
    /// Timestamp formatter used in the expanded table's Modified column.
    private static final DateTimeFormatter MODIFIED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneId.systemDefault());
    /// Maximum ancestor walk depth protecting breadcrumb construction against custom cyclic sources.
    private static final int MAX_BREADCRUMB_DEPTH = 64;

    /// Immutable combo-box option pairing a unique index with an optional {@link FileFilter}.
    @NotNullByDefault
    private record FilterChoice(int index, String label, @Nullable FileFilter filter) {}

    /// Immutable chooser configuration.
    private final FileChooserOptions options;
    /// Callback invoked with confirmed absolute paths.
    private final Consumer<@Unmodifiable List<Path>> onConfirm;
    /// Callback invoked when the chooser is cancelled.
    private final Runnable onCancel;
    /// Pluggable filesystem backend.
    private FileSystemSource fileSystem = LocalFileSystemSource.create();
    /// Optional imperative controller attached during mount lifetime.
    private @Nullable FileChooserController controller;
    /// Cached filter combo-box choices.
    private final @Unmodifiable List<FilterChoice> filterChoices;

    /// Back navigation history stack.
    private final ArrayDeque<Path> backStack = new ArrayDeque<>();
    /// Forward navigation history stack.
    private final ArrayDeque<Path> forwardStack = new ArrayDeque<>();

    /// Current directory path.
    private final Signal<Path> currentDir;
    /// Unfiltered entries loaded from {@link #currentDir}.
    private final Signal<@Unmodifiable List<FileEntry>> rawEntries = Signal.of(List.of());
    /// Reactive filtering and sorting proxy feeding the table.
    private final SortFilterProxy<FileEntry> proxy;
    /// Active selection model keyed by {@link FileEntry#path()}.
    private final SelectionModel<Object> selection;

    /// Search query string.
    private final Signal<String> searchQuery = Signal.of("");
    /// Hidden entry visibility flag.
    private final BooleanSignal showHiddenFiles;
    /// Active filter index inside {@link #filterChoices}.
    private final IntSignal activeFilterIndex = Signal.ofInt(0);
    /// Active sort column.
    private final Signal<FileChooserSortColumn> sortColumn = Signal.of(FileChooserSortColumn.NAME);
    /// Active sort direction flag ({@code false} = ascending, {@code true} = descending).
    private final BooleanSignal sortDescending = Signal.ofBoolean(false);
    /// Save-mode filename text.
    private final Signal<String> fileName;
    /// Whether the inline path editor replaces the breadcrumb bar.
    private final BooleanSignal editingPath = Signal.ofBoolean(false);
    /// Draft path text inside the inline path editor.
    private final Signal<String> pathDraft = Signal.of("");
    /// Whether the inline new-folder strip is visible.
    private final BooleanSignal creatingDirectory = Signal.ofBoolean(false);
    /// Draft name inside the inline new-folder input.
    private final Signal<String> newDirectoryName = Signal.of("");
    /// Active error banner message, or {@code null}.
    private final Signal<@Nullable String> errorMessage = Signal.of(null);
    /// Pending overwrite target awaiting confirmation dialog decision, or {@code null}.
    private final Signal<@Nullable Path> pendingOverwrite = Signal.of(null);
    /// Derived boolean driving the overwrite confirmation {@link DialogWidget}.
    private final ReadableBooleanSignal overwriteVisible;
    /// Monotonic history revision so navigation button enablement updates cleanly.
    private final IntSignal historyRevision = Signal.ofInt(0);
    /// Selected single entry (or first selected entry) driving optional preview pane.
    private final ReadableSignal<@Nullable FileEntry> previewEntry;
    /// Derived boolean reporting whether the primary confirm button should be enabled.
    private final ReadableBooleanSignal canConfirmSignal;
    /// Latest-request-wins async directory enumeration task.
    private @Nullable RestartableTask<@Unmodifiable List<FileEntry>> listTask;
    /// Optional mounted path editor used for focus on {@code Ctrl+L}.
    private @Nullable TextFieldWidget pathField;
    /// Optional mounted filename editor used in save mode.
    private @Nullable TextFieldWidget fileNameField;
    /// Cached mount flag for syncing controller state only after mount.
    private boolean mountedControllerAttached;
    /// Active directory-creation background task, if any.
    private @Nullable UITask<Path> createDirTask;
    /// Guard preventing duplicate {@link #loadDirectory} from both initial mount and explicit pre-mount navigation.
    private boolean initialLoadTriggered;

    /// Constructs a file chooser widget.
    private FileChooserWidget(
            FileChooserOptions options,
            Consumer<@Unmodifiable List<Path>> onConfirm,
            Runnable onCancel
    ) {
        this.options = Objects.requireNonNull(options, "options");
        this.onConfirm = Objects.requireNonNull(onConfirm, "onConfirm");
        this.onCancel = Objects.requireNonNull(onCancel, "onCancel");
        this.filterChoices = buildFilterChoices(options);
        this.currentDir = Signal.of(resolveInitialDirectory(options, fileSystem));
        this.showHiddenFiles = Signal.ofBoolean(options.showHiddenFiles());
        this.fileName = Signal.of(options.defaultFileName() == null ? "" : options.defaultFileName());
        this.selection = new SelectionModel<>(
                options.mode() == FileDialogMode.OPEN_MULTIPLE ? SelectionMode.MULTIPLE : SelectionMode.SINGLE);
        this.proxy = SortFilterProxy.of(rawEntries);
        this.proxy.searchable(FileEntry::name);
        updateProxyFilter();
        updateProxyComparator();
        this.overwriteVisible = Signal.computedBoolean(() -> pendingOverwrite.get() != null);
        this.previewEntry = Signal.computed(() -> {
            Set<Object> keys = selection.selectedKeys().get();
            if (keys.isEmpty()) return null;
            Object first = keys.iterator().next();
            for (FileEntry entry : proxy.itemsSignal().get()) {
                if (entry.path().equals(first)) return entry;
            }
            return null;
        });
        this.canConfirmSignal = Signal.computedBoolean(this::computeCanConfirm);
        semanticName(options.title());
        onKey(EventPhase.AT_TARGET, this::handleKey);
        onKey(EventPhase.BUBBLING, this::handleKey);
    }

    /// Creates a file chooser widget from {@link FileChooserOptions}.
    public static FileChooserWidget of(
            FileChooserOptions options,
            Consumer<@Unmodifiable List<Path>> onConfirm,
            Runnable onCancel
    ) {
        return new FileChooserWidget(options, onConfirm, onCancel);
    }

    /// Installs a custom {@link FileSystemSource} before mounting.
    public FileChooserWidget fileSystem(FileSystemSource source) {
        checkBeforeMount();
        this.fileSystem = Objects.requireNonNull(source, "fileSystem");
        this.currentDir.set(resolveInitialDirectory(options, source));
        return this;
    }

    /// Attaches an optional {@link FileChooserController} before mounting.
    public FileChooserWidget controller(@Nullable FileChooserController nextController) {
        checkBeforeMount();
        this.controller = nextController;
        return this;
    }

    /// Builds unique filter choices preserving order and optional "All files" fallback.
    private static @Unmodifiable List<FilterChoice> buildFilterChoices(FileChooserOptions options) {
        var list = new ArrayList<FilterChoice>();
        var filters = options.filters();
        for (int i = 0; i < filters.size(); i++) {
            FileFilter f = filters.get(i);
            list.add(new FilterChoice(i, f.description(), f));
        }
        if (options.allowAllFilesFilter() || filters.isEmpty()) {
            list.add(new FilterChoice(filters.size(), "All files", null));
        }
        return List.copyOf(list);
    }

    /// Resolves the initial directory from options, falling back to the filesystem default when invalid.
    private static Path resolveInitialDirectory(FileChooserOptions options, FileSystemSource source) {
        @Nullable Path requested = options.initialDirectory();
        if (requested != null) {
            Path normalized = requested.toAbsolutePath().normalize();
            if (source.isWithinRoot(normalized)) {
                return normalized;
            }
        }
        return source.defaultDirectory().toAbsolutePath().normalize();
    }

    /// Returns the currently displayed directory.
    public Path currentDirectory() {
        return currentDir.peek();
    }

    /// Returns the currently visible filtered and sorted entries.
    public @Unmodifiable List<FileEntry> visibleEntries() {
        return proxy.items();
    }

    /// Returns the currently selected entries in visible order.
    public @Unmodifiable List<FileEntry> selectedEntries() {
        Set<Object> keys = selection.selectedKeys().peek();
        if (keys.isEmpty()) return List.of();
        var result = new ArrayList<FileEntry>();
        for (FileEntry entry : proxy.items()) {
            if (keys.contains(entry.path())) {
                result.add(entry);
            }
        }
        return List.copyOf(result);
    }

    /// Selects {@code path} as the sole selected entry.
    public void selectSingle(Path path) {
        selection.selectSingle(Objects.requireNonNull(path, "path").toAbsolutePath().normalize());
    }

    /// Replaces selection with {@code paths} (selecting only the first when in single-selection mode).
    public void selectAll(List<Path> paths) {
        Objects.requireNonNull(paths, "paths");
        var normalized = new ArrayList<Object>(paths.size());
        for (Path path : paths) {
            normalized.add(Objects.requireNonNull(path, "path").toAbsolutePath().normalize());
        }
        selection.selectAll(normalized);
    }

    /// Clears all selected entries.
    public void clearSelection() {
        selection.clear();
    }

    /// Returns the current inline error message, or {@code null} when clear.
    public @Nullable String errorMessage() {
        return errorMessage.peek();
    }

    /// Returns whether a directory enumeration is currently running.
    public boolean isLoading() {
        return listTask != null && listTask.runningSignal().peek();
    }

    /// Returns the current save-mode filename text.
    public String fileName() {
        return fileName.peek();
    }

    /// Updates the save-mode filename text.
    public void setFileName(String value) {
        fileName.set(Objects.requireNonNull(value, "fileName"));
    }

    /// Returns whether the overwrite confirmation dialog is currently displayed.
    public boolean isOverwritePromptVisible() {
        return pendingOverwrite.peek() != null;
    }

    /// Confirms the pending overwrite target when {@link #isOverwritePromptVisible()} is true.
    public void confirmOverwriteReplace() {
        @Nullable Path target = pendingOverwrite.peek();
        if (target == null) return;
        pendingOverwrite.set(null);
        onConfirm.accept(List.of(target));
    }

    /// Dismisses the pending overwrite confirmation dialog without leaving the chooser.
    public void dismissOverwritePrompt() {
        pendingOverwrite.set(null);
    }

    /// Changes the active sort column and direction and re-sorts reactively.
    public void sortBy(FileChooserSortColumn column, boolean descending) {
        Objects.requireNonNull(column, "column");
        sortColumn.set(column);
        sortDescending.set(descending);
        updateProxyComparator();
    }

    /// Activates an entry: directories navigate into themselves, files confirm immediately in open/save modes.
    public void activateEntry(FileEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (entry.directory()) {
            navigateTo(entry.path());
            return;
        }
        if (options.mode() == FileDialogMode.SELECT_DIRECTORY) {
            return;
        }
        if (options.mode() == FileDialogMode.SAVE_FILE) {
            fileName.set(entry.name());
        }
        selection.selectSingle(entry.path());
        confirm();
    }

    /// Rebuilds the active predicate instance so {@link SortFilterProxy} recomputes deltas.
    private void updateProxyFilter() {
        boolean showHidden = showHiddenFiles.peek();
        boolean dirOnly = options.mode() == FileDialogMode.SELECT_DIRECTORY;
        @Nullable FileFilter activeFilter = activeFilter();
        Predicate<FileEntry> predicate = entry -> {
            if (!showHidden && entry.hidden()) return false;
            if (entry.directory()) return true;
            if (dirOnly) return false;
            return activeFilter == null || entry.matchesFilter(activeFilter);
        };
        proxy.filter(predicate);
    }

    /// Rebuilds the active directory-first comparator instance.
    private void updateProxyComparator() {
        FileChooserSortColumn col = sortColumn.peek();
        boolean descending = sortDescending.peek();
        Comparator<FileEntry> comparator = (a, b) -> {
            if (a.directory() != b.directory()) {
                return a.directory() ? -1 : 1;
            }
            int cmp = switch (col) {
                case NAME -> a.name().compareToIgnoreCase(b.name());
                case SIZE -> Long.compare(a.sizeBytes(), b.sizeBytes());
                case MODIFIED -> compareNullableInstant(a.lastModified(), b.lastModified());
                case TYPE -> compareNullableString(a.extension(), b.extension());
            };
            if (descending) cmp = -cmp;
            if (cmp != 0) return cmp;
            return a.name().compareToIgnoreCase(b.name());
        };
        proxy.sortBy(comparator);
    }

    /// Compares optional timestamps placing missing values last before direction reversal.
    private static int compareNullableInstant(@Nullable Instant a, @Nullable Instant b) {
        if (a == null && b == null) return 0;
        if (a == null) return 1;
        if (b == null) return -1;
        return a.compareTo(b);
    }

    /// Compares optional extensions case-insensitively placing missing extensions first.
    private static int compareNullableString(@Nullable String a, @Nullable String b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        return a.compareToIgnoreCase(b);
    }

    /// Returns the currently selected {@link FileFilter}, or {@code null} for "All files".
    private @Nullable FileFilter activeFilter() {
        if (filterChoices.isEmpty()) return null;
        int idx = Math.clamp(activeFilterIndex.peek(), 0, filterChoices.size() - 1);
        return filterChoices.get(idx).filter();
    }

    /// Computes whether the primary confirm button should be enabled.
    private boolean computeCanConfirm() {
        // Subscribe to relevant signals.
        var mode = options.mode();
        var selectedKeys = selection.selectedKeys().get();
        var items = proxy.itemsSignal().get();
        var name = fileName.get();
        if (mode == FileDialogMode.SELECT_DIRECTORY) {
            return true;
        }
        if (mode == FileDialogMode.SAVE_FILE) {
            return LocalFileSystemSource.isValidDirectoryName(name.strip());
        }
        if (selectedKeys.isEmpty()) return false;
        for (FileEntry entry : items) {
            if (selectedKeys.contains(entry.path()) && !entry.directory()) {
                return true;
            }
        }
        return false;
    }

    /// Current theme shortcut.
    private Theme theme() {
        return Theme.from(environment());
    }

    /// Starts asynchronous loading for {@code target}, updating history stacks when requested.
    private void loadDirectory(Path target, boolean pushBack, boolean clearForward) {
        Path normalized = target.toAbsolutePath().normalize();
        if (!fileSystem.isWithinRoot(normalized)) {
            errorMessage.set("Directory is outside permitted root");
            return;
        }
        Path previous = currentDir.peek();
        if (pushBack && !previous.equals(normalized)) {
            backStack.push(previous);
        }
        if (clearForward) {
            forwardStack.clear();
        }
        currentDir.set(normalized);
        pathDraft.set(normalized.toString());
        editingPath.set(false);
        creatingDirectory.set(false);
        newDirectoryName.set("");
        errorMessage.set(null);
        pendingOverwrite.set(null);
        selection.clear();
        historyRevision.inc();
        if (listTask == null) return;
        listTask.restart(ctx -> {
            ctx.cancellation().throwIfCancelled();
            return fileSystem.listDirectory(normalized, ctx.cancellation());
        });
    }

    /// Releases transient task handles on unmount.
    @Override
    protected void onUnmount() {
        if (createDirTask != null) {
            createDirTask.cancel();
            createDirTask = null;
        }
        initialLoadTriggered = false;
        mountedControllerAttached = false;
        super.onUnmount();
    }

    /// Builds the full responsive chooser tree and binds reactive controller mirroring.
    @Override
    protected Widget build(BuildContext cx) {
        if (controller != null) {
            var ctrl = controller;
            MountId attachedId = mountId();
            cx.postEffect(() -> {
                if (!isMounted() || !Objects.equals(mountId(), attachedId)) return;
                ctrl.attach(this, this);
                mountedControllerAttached = true;
            });
            // Capture active mount generation before TreeReconciler advances mountId during dispose.
            cx.scope().onDispose(() -> {
                mountedControllerAttached = false;
                ctrl.detach(this, attachedId);
            });
        }
        var task = cx.<@Unmodifiable List<FileEntry>>restartableTask();
        this.listTask = task;

        // Apply async directory enumeration results safely during POST_COMMIT_EFFECTS.
        cx.postEffect(() -> {
            UITaskState state = task.stateSignal().get();
            if (state == UITaskState.SUCCEEDED) {
                @Nullable List<FileEntry> loaded = task.valueSignal().peek();
                rawEntries.set(loaded == null ? List.of() : List.copyOf(loaded));
                errorMessage.set(null);
            } else if (state == UITaskState.FAILED) {
                rawEntries.set(List.of());
                errorMessage.set(formatError(task.exceptionSignal().peek()));
            }
            if (mountedControllerAttached && controller != null) {
                controller.updateLoading(state == UITaskState.RUNNING);
                controller.updateErrorMessage(errorMessage.peek());
            }
        });

        // Synchronize save-mode filename whenever the user picks a single file in the table.
        if (options.mode() == FileDialogMode.SAVE_FILE) {
            cx.postWatch(selection.selectedKeys(), (_, keys) -> {
                if (keys.size() != 1) return;
                Object key = keys.iterator().next();
                for (FileEntry entry : proxy.items()) {
                    if (entry.path().equals(key) && !entry.directory()) {
                        fileName.set(entry.name());
                        break;
                    }
                }
            });
        }

        // Mirror key state signals to an attached controller during POST_COMMIT_EFFECTS.
        cx.postEffect(() -> {
            Path dir = currentDir.get();
            String query = searchQuery.get();
            boolean hidden = showHiddenFiles.get();
            String err = errorMessage.get();
            boolean loading = task.runningSignal().get();
            historyRevision.get();
            boolean confirmEnabled = canConfirmSignal.get();
            var selected = selectedEntries();
            if (mountedControllerAttached && controller != null) {
                controller.updateCurrentDirectory(dir);
                controller.updateSearchQuery(query);
                controller.updateShowHiddenFiles(hidden);
                controller.updateErrorMessage(err);
                controller.updateLoading(loading);
                controller.updateSelectedEntries(selected);
                controller.updateNavigation(
                        !backStack.isEmpty(),
                        !forwardStack.isEmpty(),
                        fileSystem.parentOf(dir) != null,
                        confirmEnabled);
            }
        });

        // Keep selection consistent with filtered rows during POST_COMMIT_EFFECTS.
        cx.postEffect(() -> {
            var visible = proxy.itemsSignal().get();
            if (selection.selectedKeys().peek().isEmpty()) return;
            var valid = new java.util.HashSet<Object>(visible.size());
            for (FileEntry entry : visible) valid.add(entry.path());
            selection.retainExisting(valid);
        });

        var header = buildHeader();
        var newFolderStrip = ShowWidget.when(creatingDirectory, this::buildNewFolderStrip);
        var hasError = Signal.computedBoolean(() -> errorMessage.get() != null);
        var errorBanner = ShowWidget.when(hasError, () -> {
            String message = Objects.requireNonNullElse(errorMessage.peek(), "Operation failed");
            var alert = InlineAlertWidget.of(Tone.NEGATIVE, "Unable to open location", message)
                    .action("Retry", this::refresh)
                    .dismissible(() -> errorMessage.set(null));
            alert.testTag("file-chooser-error");
            return alert;
        });

        var body = options.previewBuilder() == null
                ? BreakpointSwitchWidget.ofCompact(600f, compact -> compact ? buildCompactBody() : buildExpandedBody(false))
                : BreakpointSwitchWidget.ofWidth(
                        w -> w < 600f ? 0 : (w < 840f ? 1 : 2),
                        tier -> tier == 0 ? buildCompactBody() : buildExpandedBody(tier == 2));
        var footer = buildFooter();

        var mainColumn = FlexWidget.create(FlexDirection.BLOCK).gap(8).children(
                header,
                newFolderStrip,
                errorBanner,
                FlexLayoutData.grow(1f).applyTo(body),
                footer
        );

        var rootBox = BoxWidget.create().child(mainColumn).style(s -> s
                .paddingInline(12)
                .paddingBlock(10)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(theme().palette().surface())));
        rootBox.testTag("file-chooser-root");

        var overwriteBody = TextWidget.bind(() -> {
            @Nullable Path target = pendingOverwrite.get();
            String leaf = target == null ? "" : leafName(target);
            return "A file named \"" + leaf + "\" already exists. Do you want to replace it?";
        });
        overwriteBody.style(s -> s.fontSize(13).bind(StyleKey.FOREGROUND, () -> theme().palette().textPrimary()));

        var overwriteDialog = DialogWidget.controlled(
                        overwriteVisible,
                        open -> {
                            if (!open) pendingOverwrite.set(null);
                        },
                        "Replace Existing File?",
                        overwriteBody)
                .actions("Replace", "Cancel")
                .confirmRole(ActionRole.DESTRUCTIVE)
                .onConfirm(this::confirmOverwriteReplace);
        overwriteDialog.testTag("file-chooser-overwrite-dialog");

        var rootStack = StackWidget.create().children(rootBox, overwriteDialog);
        cx.postEffect(() -> {
            if (!initialLoadTriggered && isMounted()) {
                initialLoadTriggered = true;
                loadDirectory(currentDir.peek(), false, false);
            }
        });
        return rootStack;
    }

    /// Builds the toolbar containing navigation controls, breadcrumb/path editor, search, and hidden toggle.
    private Widget buildHeader() {
        var backBtn = ActionButtonWidget.of("<", this::goBack)
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET).variant(ControlVariant.SECONDARY);
        backBtn.semanticName("Back");
        backBtn.testTag("file-chooser-back");

        var forwardBtn = ActionButtonWidget.of(">", this::goForward)
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET).variant(ControlVariant.SECONDARY);
        forwardBtn.semanticName("Forward");
        forwardBtn.testTag("file-chooser-forward");

        var upBtn = ActionButtonWidget.of("^", this::goUp)
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET).variant(ControlVariant.SECONDARY);
        upBtn.semanticName("Up");
        upBtn.testTag("file-chooser-up");

        var refreshBtn = ActionButtonWidget.of("Refresh", this::refresh)
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET).variant(ControlVariant.SECONDARY);
        refreshBtn.testTag("file-chooser-refresh");

        var hiddenBtn = ActionButtonWidget.of("Hidden", () -> setShowHiddenFiles(!showHiddenFiles.peek()))
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);
        hiddenBtn.testTag("file-chooser-hidden-toggle");

        var editPathBtn = ActionButtonWidget.of("Path", this::beginPathEdit)
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET).variant(ControlVariant.SECONDARY);
        editPathBtn.testTag("file-chooser-edit-path");

        // Apply initial state before mount, then keep synchronized via phase-safe updates.
        backBtn.disabled(backStack.isEmpty());
        forwardBtn.disabled(forwardStack.isEmpty());
        upBtn.disabled(fileSystem.parentOf(currentDir.peek()) == null);
        boolean initialHidden = showHiddenFiles.peek();
        hiddenBtn.variant(initialHidden ? ControlVariant.ACCENT : ControlVariant.SECONDARY);
        hiddenBtn.controlStyle(initialHidden ? ControlStyle.FILL : ControlStyle.OUTLINE);

        backBtn.attachMountEffect(scope -> scope.watch(() -> {
            historyRevision.get();
            return backStack.isEmpty();
        }, (_, disabled) -> applyUIUpdate(backBtn, () -> backBtn.disabled(disabled))));
        forwardBtn.attachMountEffect(scope -> scope.watch(() -> {
            historyRevision.get();
            return forwardStack.isEmpty();
        }, (_, disabled) -> applyUIUpdate(forwardBtn, () -> forwardBtn.disabled(disabled))));
        upBtn.attachMountEffect(scope -> scope.watch(() -> fileSystem.parentOf(currentDir.get()) == null,
                (_, disabled) -> applyUIUpdate(upBtn, () -> upBtn.disabled(disabled))));
        hiddenBtn.attachMountEffect(scope -> scope.watch(showHiddenFiles::get, (_, showing) -> applyUIUpdate(hiddenBtn, () -> {
            hiddenBtn.variant(showing ? ControlVariant.ACCENT : ControlVariant.SECONDARY);
            hiddenBtn.controlStyle(showing ? ControlStyle.FILL : ControlStyle.OUTLINE);
        })));

        var navItems = new ArrayList<Widget>();
        navItems.add(backBtn);
        navItems.add(forwardBtn);
        navItems.add(upBtn);
        navItems.add(refreshBtn);
        if (options.allowCreateDirectory()) {
            var newFolderBtn = ActionButtonWidget.of("+ Folder", () -> {
                newDirectoryName.set("");
                creatingDirectory.set(!creatingDirectory.peek());
            }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).variant(ControlVariant.SECONDARY);
            newFolderBtn.testTag("file-chooser-new-folder");
            navItems.add(newFolderBtn);
        }
        navItems.add(hiddenBtn);
        navItems.add(editPathBtn);

        if (listTask != null) {
            var loadingIndicator = ShowWidget.when(listTask.runningSignal(), () -> {
                var spinner = SpinnerWidget.create();
                spinner.fixedSize(16, 16);
                spinner.testTag("file-chooser-spinner");
                return spinner;
            });
            navItems.add(loadingIndicator);
        }

        var search = SearchFieldWidget.controlled(searchQuery, this::setSearchQuery)
                .placeholder("Search...")
                .size(ControlSize.S);
        search.testTag("file-chooser-search");

        var titleText = TextWidget.of(options.title());
        titleText.style(s -> s.fontSize(14).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> theme().palette().textPrimary()));

        var topRow = FlexWidget.create(FlexDirection.INLINE).gap(6)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(
                        titleText,
                        FlexLayoutData.grow(1f).applyTo(BoxWidget.create()),
                        search);

        var navRow = FlexWidget.create(FlexDirection.INLINE).gap(4)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(navItems.toArray(Widget[]::new));

        var locationBar = SwitchWidget.of(Signal.computed(editingPath::get),
                editing -> editing ? buildPathEditor() : buildBreadcrumbBar());
        return FlexWidget.create(FlexDirection.BLOCK).gap(6).children(topRow, navRow, locationBar);
    }

    /// Builds the interactive breadcrumb bar derived from the active directory.
    private Widget buildBreadcrumbBar() {
        return SwitchWidget.of(currentDir, dir -> {
            var segments = new ArrayList<Path>();
            @Nullable Path cursor = dir;
            int guard = 0;
            while (cursor != null && guard++ < MAX_BREADCRUMB_DEPTH) {
                segments.add(cursor);
                @Nullable Path parent = fileSystem.parentOf(cursor);
                if (parent == null || parent.equals(cursor)) break;
                cursor = parent;
            }
            Collections.reverse(segments);
            var items = new ArrayList<BreadcrumbItem>(segments.size());
            for (int i = 0; i < segments.size(); i++) {
                Path seg = segments.get(i);
                String label = leafName(seg);
                if (i == segments.size() - 1) {
                    items.add(BreadcrumbItem.current(label));
                } else {
                    items.add(BreadcrumbItem.of(label, () -> navigateTo(seg)));
                }
            }
            var breadcrumb = BreadcrumbWidget.of(items).maxVisible(5);
            breadcrumb.testTag("file-chooser-breadcrumb");
            return BoxWidget.create().child(breadcrumb).style(s -> s
                    .paddingInline(8).paddingBlock(4).borderWidth(1)
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(theme().metrics().radiusSm()))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(theme().palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> theme().palette().borderSubtle()));
        });
    }

    /// Builds the editable text field replacing the breadcrumb bar.
    private Widget buildPathEditor() {
        var field = TextFieldWidget.controlled(pathDraft, pathDraft::set)
                .placeholder("Enter directory path...")
                .size(ControlSize.S)
                .onSubmit(() -> {
                    @Nullable Path resolved = fileSystem.resolveInput(currentDir.peek(), pathDraft.peek());
                    if (resolved == null) {
                        errorMessage.set("Invalid or restricted path: " + pathDraft.peek());
                        return;
                    }
                    navigateTo(resolved);
                });
        field.testTag("file-chooser-path-input");
        this.pathField = field;

        var goBtn = ActionButtonWidget.of("Go", () -> {
            @Nullable Path resolved = fileSystem.resolveInput(currentDir.peek(), pathDraft.peek());
            if (resolved == null) {
                errorMessage.set("Invalid or restricted path: " + pathDraft.peek());
                return;
            }
            navigateTo(resolved);
        }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);

        var doneBtn = ActionButtonWidget.of("Cancel", () -> editingPath.set(false))
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        return FlexWidget.create(FlexDirection.INLINE).gap(6)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexLayoutData.grow(1f).applyTo(field), goBtn, doneBtn);
    }

    /// Builds the inline directory-creation input strip.
    private Widget buildNewFolderStrip() {
        var input = TextFieldWidget.controlled(newDirectoryName, newDirectoryName::set)
                .placeholder("New folder name")
                .size(ControlSize.S)
                .onSubmit(() -> {
                    String name = newDirectoryName.peek();
                    createDirectory(name);
                });
        input.testTag("file-chooser-new-folder-input");

        var createBtn = ActionButtonWidget.of("Create", () -> createDirectory(newDirectoryName.peek()))
                .size(ControlSize.S).variant(ControlVariant.ACCENT);
        var cancelBtn = ActionButtonWidget.of("Cancel", () -> {
            creatingDirectory.set(false);
            newDirectoryName.set("");
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        return FlexWidget.create(FlexDirection.INLINE).gap(6)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexLayoutData.grow(1f).applyTo(input), createBtn, cancelBtn);
    }

    /// Builds the compact single-column body (`< 600dp`, ideal for `320x240` DRM/KMS and TUI screens).
    private Widget buildCompactBody() {
        var items = new ArrayList<Widget>();
        var places = fileSystem.places();
        if (!places.isEmpty()) {
            FilePlace initial = findActivePlace(places, currentDir.peek());
            var selectedPlace = Signal.of(initial);
            var placePicker = ComboBoxWidget.controlled(places, FilePlace::label, selectedPlace, place -> {
                selectedPlace.set(place);
                navigateTo(place.path());
            });
            placePicker.testTag("file-chooser-place-switcher");
            items.add(placePicker);
        }
        items.add(FlexLayoutData.grow(1f).applyTo(buildTable(true)));
        return FlexWidget.create(FlexDirection.BLOCK).gap(6).children(items.toArray(Widget[]::new));
    }

    /// Builds the desktop split-pane body (`>= 600dp`), adding the optional preview pane when {@code showPreview} is true.
    private Widget buildExpandedBody(boolean showPreview) {
        var places = fileSystem.places();
        Widget tableArea = showPreview && options.previewBuilder() != null
                ? buildTableWithPreview()
                : buildTable(false);
        if (places.isEmpty()) {
            return tableArea;
        }
        var sidebar = buildPlacesSidebar(places);
        return SplitPaneWidget.horizontal(sidebar, tableArea).ratio(0.24f);
    }

    /// Pairs the desktop table with the caller-provided reactive preview pane.
    private Widget buildTableWithPreview() {
        var builder = Objects.requireNonNull(options.previewBuilder());
        var previewPane = SwitchWidget.of(previewEntry, entry -> {
            @Nullable var spec = builder.apply(entry);
            if (spec != null) {
                return spec.materialize();
            }
            var hint = TextWidget.of(entry == null ? "Select an item to preview" : entry.name());
            hint.style(s -> s.fontSize(12).bind(StyleKey.FOREGROUND, () -> theme().palette().textSecondary()));
            return BoxWidget.create().child(hint).style(s -> s.paddingInline(12).paddingBlock(12));
        });
        var previewCard = BoxWidget.create().child(previewPane).style(s -> s
                .paddingInline(8).paddingBlock(8).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(theme().metrics().radiusSm()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(theme().palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> theme().palette().borderSubtle()));
        previewCard.testTag("file-chooser-preview");
        return SplitPaneWidget.horizontal(buildTable(false), previewCard).ratio(0.68f);
    }

    /// Builds the quick-access Places sidebar list.
    private Widget buildPlacesSidebar(@Unmodifiable List<FilePlace> places) {
        var buttons = new ArrayList<Widget>(places.size());
        for (FilePlace place : places) {
            var btn = ActionButtonWidget.of(place.label(), () -> navigateTo(place.path()))
                    .size(ControlSize.S)
                    .controlStyle(ControlStyle.QUIET)
                    .variant(ControlVariant.SECONDARY);
            btn.testTag("file-chooser-place-" + place.id());
            Path placePath = place.path().toAbsolutePath().normalize();
            boolean initiallyActive = currentDir.peek().equals(placePath);
            btn.variant(initiallyActive ? ControlVariant.ACCENT : ControlVariant.SECONDARY);
            btn.controlStyle(initiallyActive ? ControlStyle.FILL : ControlStyle.OUTLINE);
            btn.attachMountEffect(scope -> scope.watch(
                    () -> currentDir.get().equals(placePath),
                    (_, active) -> applyUIUpdate(btn, () -> {
                        btn.variant(active ? ControlVariant.ACCENT : ControlVariant.SECONDARY);
                        btn.controlStyle(active ? ControlStyle.FILL : ControlStyle.OUTLINE);
                    })));
            buttons.add(btn);
        }
        var col = FlexWidget.create(FlexDirection.BLOCK).gap(2).children(buttons.toArray(Widget[]::new));
        var box = BoxWidget.create().child(col).style(s -> s
                .paddingInline(6).paddingBlock(6).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(theme().metrics().radiusSm()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(theme().palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> theme().palette().borderSubtle()));
        box.testTag("file-chooser-places");
        return box;
    }

    /// Builds the virtualized entry table for compact or expanded widths.
    private Widget buildTable(boolean compact) {
        var columns = new ArrayList<TableColumn<FileEntry>>();
        columns.add(new TableColumn<>(
                "name", "Name", compact ? 180f : 260f, 80f, 640f, true, null,
                (row, _) -> buildCell(row, entry -> (entry.directory() ? "[DIR] " : "") + entry.name())));
        columns.add(new TableColumn<>(
                "size", "Size", compact ? 64f : 88f, 48f, 180f, true, null,
                (row, _) -> buildCell(row, entry -> entry.directory() ? "--" : FileEntry.formatSize(entry.sizeBytes()))));
        if (!compact) {
            columns.add(new TableColumn<>(
                    "modified", "Modified", 140f, 88f, 260f, true, null,
                    (row, _) -> buildCell(row, entry -> entry.lastModified() == null
                            ? "--" : MODIFIED_FORMAT.format(entry.lastModified()))));
        }
        var table = new VirtualTableWidget<>(proxy, FileEntry::path, columns, compact ? 28f : 30f, selection);
        table.testTag("file-chooser-table");
        return table;
    }

    /// Builds a single table cell handling double-click / platform single-click activation without double-toggling selection.
    private Widget buildCell(
            ReadableSignal<FileEntry> row,
            java.util.function.Function<FileEntry, String> textFn
    ) {
        var label = TextWidget.bind(() -> textFn.apply(row.get()))
                .maxLines(1)
                .overflow(TextOverflow.ELLIPSIS);
        label.style(s -> s.fontSize(12.5f)
                .bind(StyleKey.FOREGROUND, () -> theme().palette().textPrimary()));
        var cell = BoxWidget.create().child(label).style(s -> s.paddingInline(6).paddingBlock(4));
        cell.onPointer(EventPhase.AT_TARGET, route -> {
            if (route.event().action() != PointerAction.DOWN || route.event().button() != 1) return;
            FileEntry entry = row.peek();
            boolean singleClick = environment().get(Environment.PLATFORM_BEHAVIOR).itemActivationPolicy()
                    == ItemActivationPolicy.SINGLE_CLICK;
            int mods = route.event().modifiersMask();
            boolean plainMods = (mods & (KeyEvent.SHIFT | KeyEvent.CTRL | KeyEvent.META)) == 0;
            if (route.clickCount() >= 2
                    || (singleClick && plainMods && entry.directory())) {
                activateEntry(entry);
            }
        });
        return cell;
    }

    /// Builds the footer with optional save filename, filter selector, custom accessory, and platform button bar.
    private Widget buildFooter() {
        var rows = new ArrayList<Widget>();
        if (options.mode() == FileDialogMode.SAVE_FILE) {
            var nameLabel = TextWidget.of("File name:");
            nameLabel.style(s -> s.fontSize(12.5f).bind(StyleKey.FOREGROUND, () -> theme().palette().textSecondary()));
            var nameField = TextFieldWidget.controlled(fileName, value -> {
                fileName.set(value);
                if (errorMessage.peek() != null) errorMessage.set(null);
            }).placeholder("Enter file name...").size(ControlSize.S).onSubmit(this::confirm);
            nameField.testTag("file-chooser-filename");
            this.fileNameField = nameField;
            rows.add(FlexWidget.create(FlexDirection.INLINE).gap(8)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(nameLabel, FlexLayoutData.grow(1f).applyTo(nameField)));
        }

        var actionRow = new ArrayList<Widget>();
        if (!filterChoices.isEmpty()) {
            var selectedChoice = Signal.of(filterChoices.get(Math.clamp(activeFilterIndex.peek(), 0, filterChoices.size() - 1)));
            var filterCombo = ComboBoxWidget.controlled(filterChoices, FilterChoice::label, selectedChoice, choice -> {
                selectedChoice.set(choice);
                setActiveFilterIndex(choice.index());
            });
            filterCombo.testTag("file-chooser-filter");
            actionRow.add(filterCombo);
        }
        if (options.accessoryBuilder() != null) {
            Widget accessory = options.accessoryBuilder().get().materialize();
            accessory.testTag("file-chooser-accessory");
            actionRow.add(accessory);
        }
        actionRow.add(FlexLayoutData.grow(1f).applyTo(BoxWidget.create()));

        String confirmLabel = switch (options.mode()) {
            case OPEN_FILE, OPEN_MULTIPLE -> "Open";
            case SAVE_FILE -> "Save";
            case SELECT_DIRECTORY -> "Select Folder";
        };
        var cantConfirm = Signal.computedBoolean(() -> !canConfirmSignal.get());
        var buttons = ButtonBarWidget.of(
                ButtonBarItem.cancel("Cancel", this::cancel).withId("cancel"),
                ButtonBarItem.primary(confirmLabel, this::confirm).withId("confirm").withDisabled(cantConfirm)
        );
        buttons.testTag("file-chooser-buttons");
        actionRow.add(buttons);

        rows.add(FlexWidget.create(FlexDirection.INLINE).gap(8)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(actionRow.toArray(Widget[]::new)));

        return FlexWidget.create(FlexDirection.BLOCK).gap(6).children(rows.toArray(Widget[]::new));
    }

    /// Picks the place matching {@code dir} or falling back to the first entry.
    private static FilePlace findActivePlace(@Unmodifiable List<FilePlace> places, Path dir) {
        Path normalized = dir.toAbsolutePath().normalize();
        for (FilePlace place : places) {
            if (normalized.equals(place.path().toAbsolutePath().normalize())) return place;
        }
        return places.getFirst();
    }

    /// Opens the inline path editor seeded with the current directory.
    private void beginPathEdit() {
        pathDraft.set(currentDir.peek().toString());
        editingPath.set(true);
    }

    /// Handles navigation, refresh, path edit, hidden toggle, Enter, Backspace, and Escape shortcuts.
    private void handleKey(RoutedEventContext<KeyEvent> route) {
        KeyEvent key = route.event();
        if (key.action() != KeyAction.DOWN || route.isDefaultPrevented()) return;
        int mods = key.modifiersMask();
        int primary = environment().get(Environment.PRIMARY_MODIFIER_MASK);
        boolean hasAlt = (mods & KeyEvent.ALT) != 0;
        boolean hasPrimary = (mods & primary) != 0;
        boolean hasShift = (mods & KeyEvent.SHIFT) != 0;
        @Nullable var focused = runtime().focusManager().currentFocus();
        boolean inTextInput = focused != null && focused.widget() instanceof TextInput;

        PhysicalKey physical = key.physicalKey();
        if (hasAlt && !hasPrimary && physical == PhysicalKey.LEFT) {
            goBack();
            route.preventDefault();
            route.stopPropagation();
        } else if (hasAlt && !hasPrimary && physical == PhysicalKey.RIGHT) {
            goForward();
            route.preventDefault();
            route.stopPropagation();
        } else if (hasAlt && !hasPrimary && physical == PhysicalKey.UP) {
            goUp();
            route.preventDefault();
            route.stopPropagation();
        } else if (hasPrimary && physical == PhysicalKey.L) {
            beginPathEdit();
            route.preventDefault();
            route.stopPropagation();
        } else if ((hasPrimary && physical == PhysicalKey.H)
                || ((mods & KeyEvent.META) != 0 && hasShift && physical == PhysicalKey.PERIOD)) {
            setShowHiddenFiles(!showHiddenFiles.peek());
            route.preventDefault();
            route.stopPropagation();
        } else if (physical == PhysicalKey.F5 || (hasPrimary && physical == PhysicalKey.R)) {
            refresh();
            route.preventDefault();
            route.stopPropagation();
        } else if (physical == PhysicalKey.BACKSPACE && !inTextInput) {
            goUp();
            route.preventDefault();
            route.stopPropagation();
        } else if (physical == PhysicalKey.ESCAPE) {
            if (pendingOverwrite.peek() != null) {
                pendingOverwrite.set(null);
            } else if (creatingDirectory.peek()) {
                creatingDirectory.set(false);
                newDirectoryName.set("");
            } else if (editingPath.peek()) {
                editingPath.set(false);
            } else {
                cancel();
            }
            route.preventDefault();
            route.stopPropagation();
        } else if (physical == PhysicalKey.ENTER && !inTextInput && pendingOverwrite.peek() == null) {
            var selected = selectedEntries();
            if (selected.size() == 1 && selected.getFirst().directory()
                    && options.mode() != FileDialogMode.SELECT_DIRECTORY) {
                navigateTo(selected.getFirst().path());
            } else {
                confirm();
            }
            route.preventDefault();
            route.stopPropagation();
        }
    }

    /// Returns a readable leaf label for a path (falling back to the root string).
    private static String leafName(Path path) {
        @Nullable Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }

    /// Runs a widget mutation immediately in interactive phases, or defers it until after commit.
    private static void applyUIUpdate(Widget target, Runnable action) {
        if (!target.isMounted()) {
            action.run();
            return;
        }
        var phase = target.runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            action.run();
        } else {
            target.runtime().scheduleAfterCommit(() -> {
                if (target.isMounted()) action.run();
            });
        }
    }

    /// Produces a concise error string from an async filesystem failure.
    private static String formatError(@Nullable Throwable error) {
        if (error == null) return "Operation failed";
        @Nullable String msg = error.getMessage();
        return (msg == null || msg.isBlank()) ? error.getClass().getSimpleName() : msg;
    }

    @Override
    public void navigateTo(Path directory) {
        Objects.requireNonNull(directory, "directory");
        loadDirectory(directory, true, true);
    }

    @Override
    public void goBack() {
        if (backStack.isEmpty()) return;
        Path target = backStack.pop();
        forwardStack.push(currentDir.peek());
        loadDirectory(target, false, false);
    }

    @Override
    public void goForward() {
        if (forwardStack.isEmpty()) return;
        Path target = forwardStack.pop();
        backStack.push(currentDir.peek());
        loadDirectory(target, false, false);
    }

    @Override
    public void goUp() {
        @Nullable Path parent = fileSystem.parentOf(currentDir.peek());
        if (parent == null) return;
        loadDirectory(parent, true, true);
    }

    @Override
    public void refresh() {
        loadDirectory(currentDir.peek(), false, false);
    }

    @Override
    public void createDirectory(String name) {
        Objects.requireNonNull(name, "name");
        String trimmed = name.strip();
        if (!LocalFileSystemSource.isValidDirectoryName(trimmed)) {
            errorMessage.set("Invalid folder name: " + name);
            return;
        }
        Path parent = currentDir.peek();
        if (!fileSystem.isWithinRoot(parent)) {
            errorMessage.set("Directory is outside permitted root");
            return;
        }
        @Nullable TaskDispatchers dispatchers = environment().get(TaskDispatchers.KEY);
        if (dispatchers == null) {
            throw new IllegalStateException("No TaskDispatchers configured in Environment (TaskDispatchers.KEY)");
        }
        if (createDirTask != null) {
            createDirTask.cancel();
        }
        var task = UITask.start(runtime(), mountScope(), dispatchers, ctx -> {
            ctx.cancellation().throwIfCancelled();
            return fileSystem.createDirectory(parent, trimmed);
        });
        createDirTask = task;
        task.completion().whenComplete((_, err) -> {
            if (createDirTask == task) createDirTask = null;
            if (!isMounted()) return;
            if (err != null) {
                errorMessage.set(formatError(err));
                return;
            }
            creatingDirectory.set(false);
            newDirectoryName.set("");
            errorMessage.set(null);
            refresh();
        });
    }

    @Override
    public void setSearchQuery(String query) {
        Objects.requireNonNull(query, "query");
        searchQuery.set(query);
        proxy.search(query);
    }

    @Override
    public void setShowHiddenFiles(boolean show) {
        showHiddenFiles.set(show);
        updateProxyFilter();
    }

    @Override
    public void setActiveFilterIndex(int index) {
        int clamped = filterChoices.isEmpty() ? 0 : Math.clamp(index, 0, filterChoices.size() - 1);
        activeFilterIndex.set(clamped);
        updateProxyFilter();
    }

    @Override
    public void confirm() {
        switch (options.mode()) {
            case SELECT_DIRECTORY -> {
                var selected = selectedEntries();
                Path target = (!selected.isEmpty() && selected.getFirst().directory())
                        ? selected.getFirst().path()
                        : currentDir.peek();
                if (!fileSystem.isWithinRoot(target)) {
                    errorMessage.set("Directory is outside permitted root");
                    return;
                }
                onConfirm.accept(List.of(target));
            }
            case OPEN_FILE -> {
                var selected = selectedEntries();
                if (selected.isEmpty()) {
                    errorMessage.set("Select a file to open");
                    return;
                }
                FileEntry entry = selected.getFirst();
                if (entry.directory()) {
                    navigateTo(entry.path());
                    return;
                }
                onConfirm.accept(List.of(entry.path()));
            }
            case OPEN_MULTIPLE -> {
                var selected = selectedEntries();
                if (selected.isEmpty()) {
                    errorMessage.set("Select one or more files");
                    return;
                }
                if (selected.size() == 1 && selected.getFirst().directory()) {
                    navigateTo(selected.getFirst().path());
                    return;
                }
                var paths = new ArrayList<Path>();
                for (FileEntry entry : selected) {
                    if (!entry.directory()) paths.add(entry.path());
                }
                if (paths.isEmpty()) {
                    errorMessage.set("Select one or more files");
                    return;
                }
                onConfirm.accept(List.copyOf(paths));
            }
            case SAVE_FILE -> {
                String raw = fileName.peek().strip();
                if (!LocalFileSystemSource.isValidDirectoryName(raw)) {
                    errorMessage.set("Invalid file name");
                    return;
                }
                String resolvedName = raw;
                if (resolvedName.indexOf('.') < 0) {
                    @Nullable FileFilter filter = activeFilter();
                    if (filter != null && !filter.extensions().isEmpty()) {
                        resolvedName = resolvedName + "." + filter.extensions().getFirst();
                    }
                }
                Path candidate = currentDir.peek().resolve(resolvedName).normalize();
                if (!fileSystem.isWithinRoot(candidate)) {
                    errorMessage.set("Path is outside permitted root");
                    return;
                }
                if (fileSystem.isDirectory(candidate)) {
                    navigateTo(candidate);
                    return;
                }
                if (options.confirmOverwrite() && fileSystem.exists(candidate)) {
                    pendingOverwrite.set(candidate);
                    return;
                }
                onConfirm.accept(List.of(candidate));
            }
        }
    }

    @Override
    public void cancel() {
        onCancel.run();
    }

    @Override
    public void syncControllerState(FileChooserController targetController) {
        targetController.updateCurrentDirectory(currentDir.peek());
        targetController.updateSelectedEntries(selectedEntries());
        targetController.updateSearchQuery(searchQuery.peek());
        targetController.updateShowHiddenFiles(showHiddenFiles.peek());
        targetController.updateLoading(isLoading());
        targetController.updateErrorMessage(errorMessage.peek());
        targetController.updateNavigation(
                !backStack.isEmpty(),
                !forwardStack.isEmpty(),
                fileSystem.parentOf(currentDir.peek()) != null,
                canConfirmSignal.peek());
    }
}
