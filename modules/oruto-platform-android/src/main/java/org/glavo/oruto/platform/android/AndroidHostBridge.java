package org.glavo.oruto.platform.android;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Outgoing asynchronous bridge connecting [AndroidPlatformHost] to an Android Activity or JNI shell.
/// Implementations must not block the Oruto UI thread waiting on Android's Main thread.
@NotNullByDefault
public interface AndroidHostBridge {
    /// Requests display of the soft keyboard configured for the supplied editor options.
    void showSoftKeyboard(IMEInputOptions options);

    /// Requests dismissal of the soft keyboard.
    void hideSoftKeyboard();

    /// Reports the current UTF-16 selection and composing range to Android's input connection.
    void updateIMESelection(int start, int end, int compStart, int compEnd);

    /// Asynchronously reads plain UTF-8 text from the Android clipboard, completing with null if absent.
    CompletableFuture<@Nullable String> readClipboardText();

    /// Writes plain UTF-8 text to the Android clipboard.
    void writeClipboardText(String text);

    /// Requests opening an external URI via the system handler.
    CompletableFuture<Boolean> openURI(URI uri);

    /// Requests opening a Storage Access Framework picker or save dialog.
    CompletableFuture<@Unmodifiable List<Path>> openFileDialog(FileDialogRequest request);

    /// Publishes an incremental accessibility tree update notification.
    void updateAccessibilityTree(AccessibilityUpdate update);

    /// Requests finishing the hosting Activity when the application asks to exit.
    void requestFinish();

    /// Returns the current display density scale factor.
    float currentDisplayScale();

    /// Returns the active display refresh rate in hertz.
    int currentRefreshRateHz();

    /// Returns whether the active display advertises a wide color gamut (such as Display P3).
    default boolean isWideColorGamut() {
        return false;
    }

    /// Returns the current dark mode, high contrast and reduced motion preferences.
    SystemAppearance currentAppearance();

    /// Returns the current Android `ViewConfiguration`-derived interaction hints.
    default InteractionHints currentInteractionHints() {
        return InteractionHints.DEFAULT;
    }

    /// Requests controller vibration on Android where supported.
    default boolean setControllerRumble(long controllerId, float lowFrequency, float highFrequency, int durationMillis) {
        return false;
    }
}
