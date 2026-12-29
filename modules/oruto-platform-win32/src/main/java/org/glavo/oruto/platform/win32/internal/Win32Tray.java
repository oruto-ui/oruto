package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.tray.*;

import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.win32.internal.Call.*;

/// Shell notification icons owned by a platform mailbox.
@NotNullByDefault
final class Win32Tray implements TrayCapability, AutoCloseable {
    /// Private shell callback.
    static final int MESSAGE = 0x8019;
    /// Callback owner.
    private final MemorySegment mailbox;
    /// Live icons by uID.
    private final Map<Integer, Icon> icons = new HashMap<>();
    /// Next ID.
    private int sequence;
    /// Host lifetime.
    private boolean closed;

    /// Uses legacy callback semantics so wParam is the complete icon ID.
    Win32Tray(MemorySegment mailbox) {
        this.mailbox = mailbox;
    }

    /// Converts straight RGBA to premultiplied BGRA.
    @SuppressWarnings("restricted")
    static MemorySegment createIcon(TrayIconImage image) {
        try (var a = Arena.ofConfined()) {
            int w = image.width(), h = image.height();
            var info = a.allocate(40, 4);
            info.set(JAVA_INT, 0, 40);
            info.set(JAVA_INT, 4, w);
            info.set(JAVA_INT, 8, -h);
            info.set(JAVA_SHORT, 12, (short) 1);
            info.set(JAVA_SHORT, 14, (short) 32);
            var out = a.allocate(ADDRESS);
            var bitmap = CreateDIBSection.handle(NULL, info, 0, out, NULL, 0);
            MemorySegment mask = NULL;
            try {
                var rgba = image.rgba8Pixels();
                var bits = out.get(ADDRESS, 0).reinterpret(rgba.length);
                for (int i = 0; i < rgba.length; i += 4) {
                    int alpha = rgba[i + 3] & 255;
                    for (int j = 0; j < 3; j++)
                        bits.set(JAVA_BYTE, i + j, (byte) (((rgba[i + 2 - j] & 255) * alpha + 127) / 255));
                    bits.set(JAVA_BYTE, i + 3, (byte) alpha);
                }
                mask = CreateBitmap.handle(w, h, 1, 1, a.allocate(((w + 15L) / 16) * 2 * h));
                var layout = Win32Abi.CURRENT.icon;
                var spec = a.allocate(layout);
                spec.set(JAVA_INT, 0, 1);
                spec.set(ADDRESS, Win32Abi.offset(layout, "hbmMask"), mask);
                spec.set(ADDRESS, Win32Abi.offset(layout, "hbmColor"), bitmap);
                return CreateIconIndirect.handle(spec);
            } finally {
                if (mask.address() != 0) DeleteObject.number(mask);
                DeleteObject.number(bitmap);
            }
        }
    }

    /// A missing Explorer shell reports an unavailable handle.
    @Override
    public TrayHandle createTrayIcon(TrayIconSpec spec) {
        if (closed) throw new IllegalStateException("Closed tray");
        var icon = new Icon(++sequence, spec);
        if (icon.installed) icons.put(icon.id, icon);
        return icon;
    }

    /// Dispatches only to live shell entries.
    void dispatch(int id, int message) {
        @Nullable var icon = icons.get(id);
        if (icon == null) return;
        switch (message) {
            case 0x202 -> {
                if (icon.primary != null) icon.primary.run();
            }
            case 0x205, 0x7b -> popup(icon.items);
        }
    }

    /// Runs the native tracking loop and releases the menu before application code.
    private void popup(@Unmodifiable List<TrayMenuItem> items) {
        if (items.isEmpty()) return;
        int command;
        try (var a = Arena.ofConfined()) {
            var menu = CreatePopupMenu.handle();
            try {
                for (int i = 0; i < items.size(); i++) {
                    if (items.get(i) instanceof TrayMenuItem.Action action) {
                        int flags = (action.enabled() ? 0 : 1) | (Boolean.TRUE.equals(action.checked()) ? 8 : 0);
                        AppendMenuW.check(menu, flags, i + 1L, a.allocateFrom(action.label(), java.nio.charset.StandardCharsets.UTF_16LE));
                    } else AppendMenuW.check(menu, 0x800, 0L, NULL);
                }
                var point = a.allocate(8, 4);
                GetCursorPos.exactCheck(point);
                SetForegroundWindow.number(mailbox);
                command = TrackPopupMenuEx.number(menu, 0x102, point.get(JAVA_INT, 0), point.get(JAVA_INT, 4), mailbox, NULL);
                PostMessageW.exactInt(mailbox, 0, 0L, 0L);
            } finally {
                DestroyMenu.number(menu);
            }
        }
        if (!closed && command > 0 && command <= items.size()
                && items.get(command - 1) instanceof TrayMenuItem.Action action && action.enabled())
            action.onAction().run();
    }

    /// Removes every icon before the mailbox disappears.
    @Override
    public void close() {
        closed = true;
        List.copyOf(icons.values()).forEach(Icon::close);
    }

    /// Owns exactly one private HICON after successful addition.
    @NotNullByDefault
    private final class Icon implements TrayHandle {
        /// Shell identifier.
        final int id;
        /// Primary command.
        final @Nullable Runnable primary;
        /// Context menu snapshot.
        @Unmodifiable
        List<TrayMenuItem> items;
        /// Current tooltip.
        String tip;
        /// Private image.
        MemorySegment handle;
        /// Shell acceptance.
        boolean installed;
        /// Keep the record size accepted at installation for modifications and removal.
        private boolean fullSize = true;

        /// Adds the initial image.
        Icon(int id, TrayIconSpec spec) {
            this.id = id;
            primary = spec.onPrimaryClick();
            items = TrayMenuItem.flattened(spec.menu());
            tip = spec.tooltip();
            handle = createIcon(spec.icon());
            try {
                installed = notifyShell(0, handle, tip);
            } finally {
                if (!installed) DestroyIcon.number(handle);
            }
        }

        /// Publishes one state change.
        private boolean notifyShell(int op, MemorySegment image, String text) {
            try (var a = Arena.ofConfined()) {
                var data = Win32TrayLayout.pack(a, mailbox, id, MESSAGE, image, text, fullSize);
                if (Shell_NotifyIconW.number(op, data) != 0) return true;
                if (op != 0 || !fullSize) return false;
                fullSize = false;
                data.set(JAVA_INT, 0, Win32Abi.CURRENT.traySize(false));
                return Shell_NotifyIconW.number(op, data) != 0;
            }
        }

        /// Explorer availability.
        @Override
        public CompletableFuture<Boolean> ready() {
            return CompletableFuture.completedFuture(installed);
        }

        /// Updates the hover text.
        @Override
        public void setTooltip(String text) {
            if (installed && notifyShell(1, handle, text)) tip = text;
        }

        /// Transfers ownership only after acceptance.
        @Override
        public void setIcon(TrayIconImage image) {
            if (!installed) return;
            var next = createIcon(image);
            try {
                if (notifyShell(1, next, tip)) {
                    var old = handle;
                    handle = next;
                    next = old;
                }
            } finally {
                DestroyIcon.number(next);
            }
        }

        /// Updates the next popup.
        @Override
        public void setMenu(@Unmodifiable List<TrayMenuItem> menu) {
            items = TrayMenuItem.flattened(menu);
        }

        /// Releases native state once.
        @Override
        public void close() {
            if (!installed) return;
            installed = false;
            icons.remove(id);
            try {
                notifyShell(2, handle, tip);
            } finally {
                DestroyIcon.number(handle);
            }
        }
    }
}
