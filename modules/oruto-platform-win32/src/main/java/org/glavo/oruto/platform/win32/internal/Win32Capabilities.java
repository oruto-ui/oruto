package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.SystemPowerCapability;
import org.glavo.oruto.spi.shortcut.GlobalShortcutCapability;
import org.glavo.oruto.spi.tray.TrayCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/// Desktop services scoped to a Win32 event loop and its private mailbox.
@NotNullByDefault
final class Win32Capabilities {
    /// Platform thread and display topology.
    private final Win32EventLoop loop;
    /// Message-only destination for service notifications.
    private final MemorySegment mailbox;
    /// Native storage shared with the owning event loop.
    private final Arena arena;
    /// Power notifications remain inactive until observed.
    private final Win32Power power;
    /// Lazily allocated XInput state.
    private @Nullable Win32Controllers controllers;
    /// Optional desktop integrations.
    private @Nullable Win32Tray tray;
    /// Global reservations.
    private @Nullable Win32GlobalShortcuts shortcuts;
    /// Installed only on the first clipboard request.
    private @Nullable Win32Clipboard clipboard;
    /// Preferences are queried only when requested by the host application.
    private @Nullable Win32Appearance appearance;
    /// Interaction preferences are queried only when requested by the host application.
    private @Nullable Win32InteractionHints interactionHints;

    /// Retains native resources owned by the pump.
    Win32Capabilities(Win32EventLoop loop, MemorySegment mailbox, Arena arena) {
        this.loop = loop;
        this.mailbox = mailbox;
        this.arena = arena;
        this.power = new Win32Power(loop);
    }

    /// Indicates whether the mailbox is subscribed to gamepad HID collections.
    boolean gamepadHIDRegistered() { return controllers != null && controllers.hid.registered(); }

    /// Controller service sharing the mailbox.
    ControllerCapability controllers() {
        loop.requireOpen();
        if (controllers == null) controllers = new Win32Controllers(loop, mailbox, arena);
        return controllers;
    }

    /// Host-scoped notification icons.
    TrayCapability tray() {
        loop.requireOpen();
        if (tray == null) tray = new Win32Tray(mailbox);
        return tray;
    }

    /// Host-scoped global keys.
    GlobalShortcutCapability shortcuts() {
        loop.requireOpen();
        if (shortcuts == null) shortcuts = new Win32GlobalShortcuts(mailbox);
        return shortcuts;
    }

    /// Returns the shared preferences snapshot and change notifications.
    SystemAppearanceCapability appearance() {
        loop.requireOpen();
        if (appearance == null) appearance = new Win32Appearance();
        return appearance;
    }

    /// Returns the shared interaction preferences snapshot and change notifications.
    InteractionHintsCapability interactionHints() {
        loop.requireOpen();
        if (interactionHints == null) interactionHints = new Win32InteractionHints(loop.displays);
        return interactionHints;
    }

    /// Refreshes preferences once even when several HWNDs receive the same broadcast.
    void refreshAppearance() {
        if (appearance != null) appearance.refresh();
        if (interactionHints != null) interactionHints.refresh();
    }

    /// Returns an asynchronous shell dialog launcher.
    FileDialogCapability dialogs() {
        loop.requireOpen();
        return new Win32Dialogs(loop);
    }

    /// Cached Win32 handle-based storage capability.
    private @Nullable Win32Storage storage;

    /// Returns the Win32 storage capability backed by Shell dialogs and known folders.
    org.glavo.oruto.spi.storage.StorageCapability storage() {
        loop.requireOpen();
        if (storage == null) storage = new Win32Storage(dialogs());
        return storage;
    }

    /// Resolves the optional service on the UI thread.
    ClipboardCapability clipboard() {
        loop.requireOpen();
        if (clipboard == null) clipboard = new Win32Clipboard(loop, mailbox);
        return clipboard;
    }

    /// Supplies the host power service.
    SystemPowerCapability power() {
        loop.requireOpen();
        return power;
    }

    /// Handles a power status change on the broadcast window.
    void refreshPower() {
        power.refresh();
    }

    /// Routes service messages, including delayed clipboard rendering during shutdown.
    boolean dispatch(int message, long wParam, long lParam) {
        if (!loop.isClosed()) {
            if (controllers != null && (message == 0xfe || message == 0xff))
                controllers.hid.dispatch(message, wParam, lParam);
            if (message == 0x0113 && wParam == Win32Controllers.TIMER && controllers != null) {
                controllers.poll();
                return true;
            }
            if (message == Win32Tray.MESSAGE && tray != null) {
                tray.dispatch((int) wParam, (int) lParam);
                return true;
            }
            if (message == 0x0312 && shortcuts != null) {
                shortcuts.trigger((int) wParam);
                return true;
            }
        }
        return clipboard != null && clipboard.dispatch(message, wParam, lParam);
    }

    /// Stops callbacks before user windows begin closing.
    void detachListeners() {
        if (controllers != null) controllers.setListener(null);
        power.setListener(null);
        if (clipboard != null) clipboard.setChangeListener(null);
        loop.displays.setListener(null);
        if (appearance != null) appearance.setListener(null);
        if (interactionHints != null) interactionHints.setListener(null);
    }

    /// Removes desktop registrations while the mailbox still exists.
    void releaseRegistrations() {
        if (tray != null) tray.close();
        if (shortcuts != null) shortcuts.close();
    }

    /// Releases clipboard data after the mailbox has handled its final messages.
    void closeClipboard() {
        if (clipboard != null) clipboard.close();
    }
}
