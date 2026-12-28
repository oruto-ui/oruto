package org.glavo.oruto.platform.android.tests;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.platform.android.AccessibilityUpdate;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.ime.ImeInputOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Recording mock implementation of [AndroidHostBridge] for desktop tests.
@NotNullByDefault
final class MockAndroidHostBridge implements AndroidHostBridge {
    /// Recorded `showSoftKeyboard` requests.
    final CopyOnWriteArrayList<ImeInputOptions> shownKeyboards = new CopyOnWriteArrayList<>();
    /// Count of `hideSoftKeyboard` requests.
    final AtomicInteger hideKeyboardCount = new AtomicInteger();
    /// Recorded `updateImeSelection` tuples.
    final CopyOnWriteArrayList<String> imeSelections = new CopyOnWriteArrayList<>();
    /// Recorded clipboard text writes.
    final CopyOnWriteArrayList<String> writtenClipboard = new CopyOnWriteArrayList<>();
    /// Recorded opened URIs.
    final CopyOnWriteArrayList<URI> openedUris = new CopyOnWriteArrayList<>();
    /// Recorded file dialog requests.
    final CopyOnWriteArrayList<FileDialogRequest> fileDialogs = new CopyOnWriteArrayList<>();
    /// Recorded accessibility update notifications.
    final CopyOnWriteArrayList<AccessibilityUpdate> a11yUpdates = new CopyOnWriteArrayList<>();
    /// Count of `requestFinish` invocations.
    final AtomicInteger finishCount = new AtomicInteger();
    /// Recorded rumble requests.
    final CopyOnWriteArrayList<String> rumbleCalls = new CopyOnWriteArrayList<>();

    /// Return value for [readClipboardText()].
    volatile @Nullable String clipboardToRead;
    /// Return value for [openUri(URI)].
    volatile boolean openUriResult = true;
    /// Return value for [openFileDialog(FileDialogRequest)].
    volatile @Unmodifiable List<Path> dialogResult = List.of();
    /// Reported display density scale.
    volatile float displayScale = 3.0f;
    /// Reported display refresh rate in hertz.
    volatile int refreshRateHz = 60;
    /// Reported system appearance snapshot.
    volatile SystemAppearance appearance = SystemAppearance.DEFAULT;
    /// Return value for [setControllerRumble].
    volatile boolean rumbleResult = true;

    /// Records a soft keyboard display request.
    @Override
    public void showSoftKeyboard(ImeInputOptions options) {
        shownKeyboards.add(options);
    }

    /// Records a soft keyboard dismissal request.
    @Override
    public void hideSoftKeyboard() {
        hideKeyboardCount.incrementAndGet();
    }

    /// Records an IME selection range update.
    @Override
    public void updateImeSelection(int start, int end, int compStart, int compEnd) {
        imeSelections.add(start + ":" + end + ":" + compStart + ":" + compEnd);
    }

    /// Returns a completed future carrying [clipboardToRead].
    @Override
    public CompletableFuture<@Nullable String> readClipboardText() {
        return CompletableFuture.completedFuture(clipboardToRead);
    }

    /// Records a clipboard write.
    @Override
    public void writeClipboardText(String text) {
        writtenClipboard.add(text);
        clipboardToRead = text;
    }

    /// Records an external URI launch request.
    @Override
    public CompletableFuture<Boolean> openUri(URI uri) {
        openedUris.add(uri);
        return CompletableFuture.completedFuture(openUriResult);
    }

    /// Records a file dialog request and returns [dialogResult].
    @Override
    public CompletableFuture<@Unmodifiable List<Path>> openFileDialog(FileDialogRequest request) {
        fileDialogs.add(request);
        return CompletableFuture.completedFuture(dialogResult);
    }

    /// Records an accessibility invalidation notification.
    @Override
    public void updateAccessibilityTree(AccessibilityUpdate update) {
        a11yUpdates.add(update);
    }

    /// Records a finish request.
    @Override
    public void requestFinish() {
        finishCount.incrementAndGet();
    }

    /// Returns the mock display scale.
    @Override
    public float currentDisplayScale() {
        return displayScale;
    }

    /// Returns the mock refresh rate in hertz.
    @Override
    public int currentRefreshRateHz() {
        return refreshRateHz;
    }

    /// Returns the mock system appearance.
    @Override
    public SystemAppearance currentAppearance() {
        return appearance;
    }

    /// Records a controller rumble request.
    @Override
    public boolean setControllerRumble(long controllerId, float lowFrequency, float highFrequency, int durationMillis) {
        rumbleCalls.add(controllerId + ":" + lowFrequency + ":" + highFrequency + ":" + durationMillis);
        return rumbleResult;
    }
}
