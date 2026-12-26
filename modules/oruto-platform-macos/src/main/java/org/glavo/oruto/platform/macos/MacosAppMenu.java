package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.internal.MacosMenuShortcut;
import org.glavo.oruto.spi.host.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.function.Consumer;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;
import static java.lang.foreign.MemorySegment.NULL;

/// Owns an AppKit target for the lifetime of the installed menu.
@NotNullByDefault
@SuppressWarnings("try")
final class MacosAppMenu implements AppMenuCapability {
    /// Owning application thread.
    private final MacosPlatformHost host;
    /// Retained original menu, including standard responder actions.
    private MemorySegment original = NULL;
    /// NSMenuItem targets are non-retaining.
    private MemorySegment target = NULL;
    /// Actions keyed by native sender rather than visible title.
    private final Map<Long, Runnable> actions = new HashMap<>();

    /// Creates a dormant menu owner.
    MacosAppMenu(MacosPlatformHost host) { this.host = host; }

    /// AppKit must be accessed from its event thread.
    private void checkThread() {
        if (!host.loop.isPlatformThread()) throw new IllegalStateException("Expected AppKit thread");
    }

    @Override public void setApplicationMenu(@Unmodifiable List<AppMenu> menus, Consumer<String> trigger) {
        checkThread();
        clearApplicationMenu();
        try (var pool = pool()) {
            original = ptr(ptr(host.loop.app, "mainMenu"), "retain");
            target = ptr(cls("OrutoScreenObserver"), "new");
            MacosClasses.MENUS.put(target.address(), this);
            var bar = ptr(original, "copy");
            try {
                for (long i = number(bar, "numberOfItems") - 1; i > 0; i--) msg("vl", bar, "removeItemAtIndex:", i);
                for (var menu : menus) {
                    var item = ptr(bar, "addItemWithTitle:action:keyEquivalent:", str(menu.title()), NULL, str(""));
                    populate(item, menu.title(), menu.items(), trigger);
                }
                send(host.loop.app, "setMainMenu:", bar);
            } catch (RuntimeException | Error failure) {
                clearApplicationMenu();
                throw failure;
            } finally {
                send(bar, "release");
            }
        }
    }

    /// Attaches a retained submenu before relinquishing temporary ownership.
    private void populate(MemorySegment parent, String title, List<AppMenuItem> items, Consumer<String> trigger) {
        var menu = ptr(ptr(cls("NSMenu"), "alloc"), "initWithTitle:", str(title));
        try {
            set(menu, "setAutoenablesItems:", false);
            for (var entry : items) {
                if (entry.separator()) {
                    send(menu, "addItem:", ptr(cls("NSMenuItem"), "separatorItem"));
                    continue;
                }
                boolean leaf = entry.children().isEmpty();
                var key = MacosMenuShortcut.parse(entry.shortcut());
                var item = ptr(menu, "addItemWithTitle:action:keyEquivalent:", str(entry.label()),
                        leaf ? sel("appMenuAction:") : NULL, str(key.key()));
                msg("vl", item, "setKeyEquivalentModifierMask:", key.modifiers());
                msg("vl", item, "setState:", entry.checked() ? 1L : 0L);
                set(item, "setEnabled:", !entry.disabled());
                if (!leaf) populate(item, entry.label(), entry.children(), trigger);
                else if (!entry.disabled()) {
                    send(item, "setTarget:", target);
                    actions.put(item.address(), () -> trigger.accept(entry.id()));
                }
            }
            send(parent, "setSubmenu:", menu);
        } finally {
            send(menu, "release");
        }
    }

    /// Leaves the Objective-C upcall before invoking application code.
    void dispatch(MemorySegment sender) {
        long id = sender.address();
        @Nullable var action = actions.get(id);
        if (action != null) host.loop.post(() -> {
            if (actions.get(id) == action) action.run();
        });
    }

    @Override public void clearApplicationMenu() {
        checkThread();
        if (original.address() == 0) return;
        try (var pool = pool()) {
            send(host.loop.app, "setMainMenu:", original);
            MacosClasses.MENUS.remove(target.address());
            actions.clear();
            send(target, "release");
            send(original, "release");
            target = original = NULL;
        }
    }
}
