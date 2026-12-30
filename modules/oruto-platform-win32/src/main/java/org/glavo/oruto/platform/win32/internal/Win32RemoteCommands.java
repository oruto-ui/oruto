package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java mapping for Windows consumer remote {@code WM_APPCOMMAND} codes.
@NotNullByDefault
public final class Win32RemoteCommands {
    /// Win32 {@code WM_APPCOMMAND} message ID.
    public static final int WM_APPCOMMAND = 0x0319;
    /// {@code APPCOMMAND_BROWSER_BACKWARD}.
    public static final int APPCOMMAND_BROWSER_BACKWARD = 1;
    /// {@code APPCOMMAND_BROWSER_FORWARD}.
    public static final int APPCOMMAND_BROWSER_FORWARD = 2;
    /// {@code APPCOMMAND_MEDIA_CHANNEL_UP}.
    public static final int APPCOMMAND_MEDIA_CHANNEL_UP = 51;
    /// {@code APPCOMMAND_MEDIA_CHANNEL_DOWN}.
    public static final int APPCOMMAND_MEDIA_CHANNEL_DOWN = 52;

    /// Static utility class.
    private Win32RemoteCommands() {}

    /// Extracts the {@code GET_APPCOMMAND_LPARAM(lParam)} identifier and maps known consumer remote actions.
    public static @Nullable UINavigationAction mapAppCommand(long lParam) {
        int cmd = (int) ((lParam >>> 16) & 0x0FFFL);
        return switch (cmd) {
            case APPCOMMAND_BROWSER_BACKWARD -> UINavigationAction.CANCEL;
            case APPCOMMAND_BROWSER_FORWARD -> UINavigationAction.STEP_NEXT;
            case APPCOMMAND_MEDIA_CHANNEL_UP -> UINavigationAction.PAGE_PREV;
            case APPCOMMAND_MEDIA_CHANNEL_DOWN -> UINavigationAction.PAGE_NEXT;
            default -> null;
        };
    }
}
