package org.glavo.oruto.widgets.filechooser;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Imperative controller exposing reactive state and navigation commands for a mounted {@link FileChooserWidget}.
@NotNullByDefault
public final class FileChooserController {
    /// Target bridge implemented by {@link FileChooserWidget}.
    @NotNullByDefault
    interface Target {
        void navigateTo(Path directory);
        void goBack();
        void goForward();
        void goUp();
        void refresh();
        void createDirectory(String name);
        void setSearchQuery(String query);
        void setShowHiddenFiles(boolean show);
        void setActiveFilterIndex(int index);
        void confirm();
        void cancel();
        void syncControllerState(FileChooserController controller);
    }

    /// Transactional attachment tracker permitting seamless handoff across retiring subtrees.
    private final ControllerAttachment<Target> attachment = new ControllerAttachment<>("FileChooserController");

    /// Stable reactive state signals mirrored from the attached chooser.
    private final Signal<@Nullable Path> currentDirectory = Signal.of(null);
    private final Signal<@Unmodifiable List<FileEntry>> selectedEntries = Signal.of(List.of());
    private final Signal<String> searchQuery = Signal.of("");
    private final BooleanSignal showHiddenFiles = Signal.ofBoolean(false);
    private final BooleanSignal loading = Signal.ofBoolean(false);
    private final Signal<@Nullable String> errorMessage = Signal.of(null);
    private final BooleanSignal canGoBack = Signal.ofBoolean(false);
    private final BooleanSignal canGoForward = Signal.ofBoolean(false);
    private final BooleanSignal canGoUp = Signal.ofBoolean(false);
    private final BooleanSignal canConfirm = Signal.ofBoolean(false);

    /// Creates an unattached controller.
    public FileChooserController() {}

    /// Attaches a mounted chooser target and immediately synchronizes mirrored signals.
    void attach(Widget owner, Target target) {
        attachment.attach(owner, target);
        target.syncControllerState(this);
    }

    /// Detaches only when the caller matches the active owner and mount generation.
    void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Updates mirrored directory state (called by the attached chooser on the UI thread).
    void updateCurrentDirectory(@Nullable Path value) {
        currentDirectory.set(value);
    }

    /// Updates mirrored selection state.
    void updateSelectedEntries(@Unmodifiable List<FileEntry> value) {
        selectedEntries.set(List.copyOf(value));
    }

    /// Updates mirrored search query state.
    void updateSearchQuery(String value) {
        searchQuery.set(value);
    }

    /// Updates mirrored hidden-file visibility state.
    void updateShowHiddenFiles(boolean value) {
        showHiddenFiles.set(value);
    }

    /// Updates mirrored loading flag.
    void updateLoading(boolean value) {
        loading.set(value);
    }

    /// Updates mirrored error message.
    void updateErrorMessage(@Nullable String value) {
        errorMessage.set(value);
    }

    /// Updates mirrored navigation availability flags.
    void updateNavigation(boolean back, boolean forward, boolean up, boolean confirm) {
        Signal.batch(() -> {
            canGoBack.set(back);
            canGoForward.set(forward);
            canGoUp.set(up);
            canConfirm.set(confirm);
        });
    }

    /// Returns whether this controller is currently attached to a live chooser widget.
    public boolean isAttached() {
        return attachment.isAttached();
    }

    /// Current directory displayed by the attached chooser, or {@code null} before attachment.
    public ReadableSignal<@Nullable Path> currentDirectorySignal() { return currentDirectory; }

    /// Selected entries in the attached chooser.
    public ReadableSignal<@Unmodifiable List<FileEntry>> selectedEntriesSignal() { return selectedEntries; }

    /// Active search query text.
    public ReadableSignal<String> searchQuerySignal() { return searchQuery; }

    /// Whether hidden files are visible.
    public ReadableBooleanSignal showHiddenFilesSignal() { return showHiddenFiles; }

    /// Whether a directory enumeration task is active.
    public ReadableBooleanSignal loadingSignal() { return loading; }

    /// Current inline error text, or {@code null} when clear.
    public ReadableSignal<@Nullable String> errorMessageSignal() { return errorMessage; }

    /// Whether navigating back in history is possible.
    public ReadableBooleanSignal canGoBackSignal() { return canGoBack; }

    /// Whether navigating forward in history is possible.
    public ReadableBooleanSignal canGoForwardSignal() { return canGoForward; }

    /// Whether navigating to a parent directory is possible.
    public ReadableBooleanSignal canGoUpSignal() { return canGoUp; }

    /// Whether confirming the current selection or filename is permitted.
    public ReadableBooleanSignal canConfirmSignal() { return canConfirm; }

    /// Returns the attached target or throws when unattached.
    private Target requireTarget() {
        attachment.checkThread();
        var target = attachment.target();
        if (target == null) {
            throw new IllegalStateException("FileChooserController is not attached to a mounted FileChooserWidget");
        }
        return target;
    }

    /// Navigates to {@code directory}, pushing the previous directory onto the back stack.
    public void navigateTo(Path directory) {
        Objects.requireNonNull(directory, "directory");
        requireTarget().navigateTo(directory);
    }

    /// Navigates to the previous directory in history when available.
    public void goBack() {
        requireTarget().goBack();
    }

    /// Navigates to the next directory in history when available.
    public void goForward() {
        requireTarget().goForward();
    }

    /// Navigates to the parent directory when permitted by the filesystem root.
    public void goUp() {
        requireTarget().goUp();
    }

    /// Reloads the current directory asynchronously.
    public void refresh() {
        requireTarget().refresh();
    }

    /// Creates a child directory under the current directory asynchronously.
    public void createDirectory(String name) {
        Objects.requireNonNull(name, "name");
        requireTarget().createDirectory(name);
    }

    /// Updates the case-insensitive search query.
    public void setSearchQuery(String query) {
        Objects.requireNonNull(query, "query");
        requireTarget().setSearchQuery(query);
    }

    /// Updates hidden-file visibility.
    public void setShowHiddenFiles(boolean show) {
        requireTarget().setShowHiddenFiles(show);
    }

    /// Selects the active filter choice index (`0..filters.size()-1`, or `filters.size()` for "All files").
    public void setActiveFilterIndex(int index) {
        requireTarget().setActiveFilterIndex(index);
    }

    /// Attempts to confirm the active selection or save target.
    public void confirm() {
        requireTarget().confirm();
    }

    /// Cancels the chooser and invokes the cancel callback.
    public void cancel() {
        requireTarget().cancel();
    }
}
