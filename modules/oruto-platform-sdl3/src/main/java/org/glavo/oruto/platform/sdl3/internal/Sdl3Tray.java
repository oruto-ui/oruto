package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.glavo.oruto.spi.tray.*;
import org.jetbrains.annotations.Unmodifiable;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Native tray icons and recursive SDL menus.
@NotNullByDefault
final class Sdl3Tray implements TrayCapability, AutoCloseable {
    /// Main thread service owner.
    private final Sdl3PlatformHost host;
    /// Native calls.
    private final Sdl3Bindings sdl;
    /// Registered icons.
    private final Set<Icon> icons = new HashSet<>();
    /// Only enabled commands are registered.
    private final Map<Long, Runnable> actions = new ConcurrentHashMap<>();
    /// Opaque command IDs.
    private long next;
    /// Common callback for every menu.
    private final MemorySegment callback;

    /// Allocates a single command dispatcher.
    Sdl3Tray(Sdl3PlatformHost host) {
        this.host = host;
        sdl = host.sdl;
        var type = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS);
        try {
            var handle = MethodHandles.lookup().findVirtual(Sdl3Tray.class, "clicked", type.toMethodType());
            callback = Linker.nativeLinker().upcallStub(handle.bindTo(this), type, host.callbacks);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    /// Defers application code until SDL has finished dispatching.
    private void clicked(MemorySegment token, MemorySegment entry) {
        try {
            long id = token.address();
            host.loop.post(() -> {
                @Nullable Runnable action = actions.get(id);
                if (action != null) action.run();
            });
        } catch (Throwable ignored) {
            // Never unwind across a native callback.
        }
    }

    /// Returns a handle whose readiness reflects driver support.
    @Override public TrayHandle createTrayIcon(TrayIconSpec spec) {
        host.checkOpen();
        var icon = new Icon();
        try (var a = Arena.ofConfined()) {
            host.withIcon(spec.icon(), image -> icon.tray = sdl.createTray(image, a.allocateFrom(spec.tooltip())));
            if (icon.tray.address() != 0) {
                icons.add(icon);
                icon.setMenu(spec.menu());
            }
            return icon;
        } catch (Throwable error) {
            icon.close();
            throw error;
        }
    }

    /// Destroys all native trays before SDL shutdown.
    @Override public void close() { List.copyOf(icons).forEach(Icon::close); }

    /// One tray and its replaceable menu.
    @NotNullByDefault
    private final class Icon implements TrayHandle {
        /// Native icon handle.
        private MemorySegment tray = NULL;
        /// Root entries own their submenus.
        private final List<MemorySegment> roots = new ArrayList<>();
        /// Action IDs owned by this menu.
        private final List<Long> commands = new ArrayList<>();

        /// Reports unsupported tray drivers.
        @Override public java.util.concurrent.CompletableFuture<Boolean> ready() {
            return java.util.concurrent.CompletableFuture.completedFuture(tray.address() != 0);
        }

        /// Changes the tooltip.
        @Override public void setTooltip(String text) {
            host.checkOpen();
            if (tray.address() == 0) return;
            try (var a = Arena.ofConfined()) { sdl.setTrayTooltip(tray, a.allocateFrom(text)); }
        }

        /// Replaces the native icon.
        @Override public void setIcon(TrayIconImage image) {
            host.checkOpen();
            if (tray.address() != 0) host.withIcon(image, icon -> sdl.setTrayIcon(tray, icon));
        }

        /// Rebuilds a menu while retaining the native tray.
        @Override public void setMenu(@Unmodifiable List<TrayMenuItem> items) {
            host.checkOpen();
            if (tray.address() == 0) return;
            commands.forEach(actions::remove);
            commands.clear();
            roots.forEach(sdl::removeTrayEntry);
            roots.clear();
            if (items.isEmpty()) return;
            var menu = sdl.getTrayMenu(tray);
            if (menu.address() == 0) menu = sdl.require(sdl.createTrayMenu(tray));
            try (var a = Arena.ofConfined()) { populate(a, menu, items, true); }
        }

        /// Adds buttons, checkboxes, separators and nested submenus.
        private void populate(Arena a, MemorySegment menu, @Unmodifiable List<TrayMenuItem> items, boolean root) {
            for (var item : items) {
                MemorySegment entry;
                if (item instanceof TrayMenuItem.Action action) {
                    int flags = action.checked() == null ? 1 : 2;
                    if (!action.enabled()) flags |= 0x80000000;
                    if (Boolean.TRUE.equals(action.checked())) flags |= 0x40000000;
                    entry = sdl.require(sdl.insertTrayEntryAt(menu, -1, a.allocateFrom(action.label()), flags));
                    if (action.enabled()) {
                        long id = ++next;
                        commands.add(id);
                        actions.put(id, action.onAction());
                        sdl.setTrayEntryCallback(entry, callback, MemorySegment.ofAddress(id));
                    }
                } else if (item instanceof TrayMenuItem.Submenu submenu) {
                    entry = sdl.require(sdl.insertTrayEntryAt(menu, -1, a.allocateFrom(submenu.label()), 4));
                } else {
                    entry = sdl.require(sdl.insertTrayEntryAt(menu, -1, NULL, 0));
                }
                if (root) roots.add(entry);
                if (item instanceof TrayMenuItem.Submenu submenu) {
                    populate(a, sdl.require(sdl.createTraySubmenu(entry)), submenu.items(), false);
                }
            }
        }

        /// Revokes all commands before destroying the tray.
        @Override public void close() {
            host.loop.checkThread();
            if (tray.address() == 0) return;
            commands.forEach(actions::remove);
            commands.clear();
            roots.clear();
            sdl.destroyTray(tray);
            tray = NULL;
            icons.remove(this);
        }
    }
}
