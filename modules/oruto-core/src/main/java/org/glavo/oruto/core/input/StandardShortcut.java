package org.glavo.oruto.core.input;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Platform-aware semantic shortcuts resolved dynamically against {@link ShortcutPlatform}.
/// Index `0` of {@link #resolve(ShortcutPlatform)} is the primary display shortcut; subsequent entries
/// are valid alternate bindings.
@NotNullByDefault
public enum StandardShortcut {
    /// Undoes the last edit.
    UNDO,
    /// Redoes the last undone edit.
    REDO,
    /// Cuts the current selection to the clipboard.
    CUT,
    /// Copies the current selection to the clipboard.
    COPY,
    /// Pastes from the clipboard.
    PASTE,
    /// Selects all content in the active scope.
    SELECT_ALL,
    /// Deletes the active selection or item.
    DELETE,
    /// Creates a new document or item.
    NEW,
    /// Opens an existing document or item.
    OPEN,
    /// Saves the active document.
    SAVE,
    /// Saves the active document under a new name or location.
    SAVE_AS,
    /// Closes the active document or panel.
    CLOSE,
    /// Exits the application.
    QUIT,
    /// Opens print preview or prints the active document.
    PRINT,
    /// Opens application preferences or settings.
    PREFERENCES,
    /// Opens search within the active view.
    FIND,
    /// Advances to the next search match.
    FIND_NEXT,
    /// Returns to the previous search match.
    FIND_PREVIOUS,
    /// Opens find-and-replace.
    REPLACE,
    /// Reloads or refreshes the active view.
    REFRESH,
    /// Starts inline renaming of the selected item.
    RENAME,
    /// Navigates backward in history.
    BACK,
    /// Navigates forward in history.
    FORWARD,
    /// Zooms in.
    ZOOM_IN,
    /// Zooms out.
    ZOOM_OUT,
    /// Resets zoom to 100%.
    ZOOM_RESET,
    /// Toggles fullscreen mode.
    FULLSCREEN,
    /// Opens documentation or help contents.
    HELP_CONTENTS,
    /// Opens a new tab.
    NEW_TAB,
    /// Closes the current tab.
    CLOSE_TAB,
    /// Selects the next tab.
    NEXT_TAB,
    /// Selects the previous tab.
    PREVIOUS_TAB,
    /// Opens the command palette.
    COMMAND_PALETTE;

    /// Returns the ordered non-empty list of valid accelerators for {@code platform}.
    public @Unmodifiable List<KeyboardAccelerator> resolve(ShortcutPlatform platform) {
        Objects.requireNonNull(platform, "platform");
        int mod = platform.primaryModifierMask();
        int modShift = mod | KeyEvent.SHIFT;
        int modAlt = mod | KeyEvent.ALT;
        return switch (this) {
            case UNDO -> List.of(KeyboardAccelerator.of(PhysicalKey.Z, mod));
            case REDO -> switch (platform) {
                case WINDOWS -> List.of(
                        KeyboardAccelerator.of(PhysicalKey.Y, KeyEvent.CTRL),
                        KeyboardAccelerator.of(PhysicalKey.Z, KeyEvent.CTRL | KeyEvent.SHIFT));
                case MACOS -> List.of(KeyboardAccelerator.of(PhysicalKey.Z, KeyEvent.META | KeyEvent.SHIFT));
                case LINUX -> List.of(
                        KeyboardAccelerator.of(PhysicalKey.Z, KeyEvent.CTRL | KeyEvent.SHIFT),
                        KeyboardAccelerator.of(PhysicalKey.Y, KeyEvent.CTRL));
            };
            case CUT -> List.of(KeyboardAccelerator.of(PhysicalKey.X, mod));
            case COPY -> List.of(KeyboardAccelerator.of(PhysicalKey.C, mod));
            case PASTE -> List.of(KeyboardAccelerator.of(PhysicalKey.V, mod));
            case SELECT_ALL -> List.of(KeyboardAccelerator.of(PhysicalKey.A, mod));
            case DELETE -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.BACKSPACE, KeyEvent.META),
                            KeyboardAccelerator.of(PhysicalKey.DELETE))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.DELETE));
            case NEW -> List.of(KeyboardAccelerator.of(PhysicalKey.N, mod));
            case OPEN -> List.of(KeyboardAccelerator.of(PhysicalKey.O, mod));
            case SAVE -> List.of(KeyboardAccelerator.of(PhysicalKey.S, mod));
            case SAVE_AS -> List.of(KeyboardAccelerator.of(PhysicalKey.S, modShift));
            case CLOSE, CLOSE_TAB -> List.of(KeyboardAccelerator.of(PhysicalKey.W, mod));
            case QUIT -> switch (platform) {
                case WINDOWS -> List.of(
                        KeyboardAccelerator.of(PhysicalKey.F4, KeyEvent.ALT),
                        KeyboardAccelerator.of(PhysicalKey.Q, KeyEvent.CTRL));
                case MACOS -> List.of(KeyboardAccelerator.of(PhysicalKey.Q, KeyEvent.META));
                case LINUX -> List.of(KeyboardAccelerator.of(PhysicalKey.Q, KeyEvent.CTRL));
            };
            case PRINT -> List.of(KeyboardAccelerator.of(PhysicalKey.P, mod));
            case PREFERENCES -> List.of(KeyboardAccelerator.of(PhysicalKey.COMMA, mod));
            case FIND -> List.of(KeyboardAccelerator.of(PhysicalKey.F, mod));
            case FIND_NEXT -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.G, KeyEvent.META))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.F3),
                            KeyboardAccelerator.of(PhysicalKey.G, KeyEvent.CTRL));
            case FIND_PREVIOUS -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.G, KeyEvent.META | KeyEvent.SHIFT))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.F3, KeyEvent.SHIFT),
                            KeyboardAccelerator.of(PhysicalKey.G, KeyEvent.CTRL | KeyEvent.SHIFT));
            case REPLACE -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.F, modAlt))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.H, KeyEvent.CTRL));
            case REFRESH -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.R, KeyEvent.META))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.F5),
                            KeyboardAccelerator.of(PhysicalKey.R, KeyEvent.CTRL));
            case RENAME -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.ENTER))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.F2));
            case BACK -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.BRACKET_LEFT, KeyEvent.META),
                            KeyboardAccelerator.of(PhysicalKey.BROWSER_BACK))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.LEFT, KeyEvent.ALT),
                            KeyboardAccelerator.of(PhysicalKey.BROWSER_BACK));
            case FORWARD -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.BRACKET_RIGHT, KeyEvent.META),
                            KeyboardAccelerator.of(PhysicalKey.BROWSER_FORWARD))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.RIGHT, KeyEvent.ALT),
                            KeyboardAccelerator.of(PhysicalKey.BROWSER_FORWARD));
            case ZOOM_IN -> List.of(
                    KeyboardAccelerator.of(PhysicalKey.EQUAL, mod),
                    KeyboardAccelerator.of(PhysicalKey.NUMPAD_ADD, mod));
            case ZOOM_OUT -> List.of(
                    KeyboardAccelerator.of(PhysicalKey.MINUS, mod),
                    KeyboardAccelerator.of(PhysicalKey.NUMPAD_SUBTRACT, mod));
            case ZOOM_RESET -> List.of(
                    KeyboardAccelerator.of(PhysicalKey.DIGIT_0, mod),
                    KeyboardAccelerator.of(PhysicalKey.NUMPAD_0, mod));
            case FULLSCREEN -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.F, KeyEvent.CTRL | KeyEvent.META))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.F11));
            case HELP_CONTENTS -> platform == ShortcutPlatform.MACOS
                    ? List.of(KeyboardAccelerator.of(PhysicalKey.SLASH, KeyEvent.META | KeyEvent.SHIFT))
                    : List.of(KeyboardAccelerator.of(PhysicalKey.F1));
            case NEW_TAB -> List.of(KeyboardAccelerator.of(PhysicalKey.T, mod));
            case NEXT_TAB -> List.of(KeyboardAccelerator.of(PhysicalKey.TAB, KeyEvent.CTRL));
            case PREVIOUS_TAB -> List.of(KeyboardAccelerator.of(PhysicalKey.TAB, KeyEvent.CTRL | KeyEvent.SHIFT));
            case COMMAND_PALETTE -> List.of(
                    KeyboardAccelerator.of(PhysicalKey.P, modShift),
                    KeyboardAccelerator.of(PhysicalKey.K, mod));
        };
    }

    /// Returns the primary display accelerator for {@code platform}.
    public KeyboardAccelerator primary(ShortcutPlatform platform) {
        return resolve(platform).getFirst();
    }
}
