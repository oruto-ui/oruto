package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.glavo.oruto.spi.tray.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;

/// StatusNotifierItem objects with flat com.canonical.dbusmenu menus.
@NotNullByDefault
public final class StatusNotifierTray implements TrayCapability, AutoCloseable {
    /// Item protocol.
    private static final String ITEM = "org.kde.StatusNotifierItem";
    /// Menu protocol.
    private static final String MENU = "com.canonical.dbusmenu";
    /// Session connection.
    private final DbusConnection bus;
    /// Platform dispatcher.
    private final Consumer<Runnable> post;
    /// Active exported paths.
    private final Map<String,Icon> icons = new HashMap<>();
    /// Host lifetime.
    private boolean closed;

    /// Exports items on the existing bus.
    public StatusNotifierTray(DbusConnection bus, Consumer<Runnable> post) {
        this.bus=bus;
        this.post=post;
    }

    /// Registers an object path with the watcher.
    @Override public TrayHandle createTrayIcon(TrayIconSpec spec) {
        if (closed) throw new IllegalStateException("Closed tray");
        String sanitized = spec.id().replaceAll("[^A-Za-z0-9_]", "_");
        if (sanitized.isEmpty()) sanitized = "item";
        String path = "/StatusNotifierItem/" + sanitized;
        if (icons.containsKey(path)) throw new IllegalArgumentException("Duplicate tray path");
        var icon=new Icon(path,spec);
        icons.put(path,icon);
        return icon;
    }

    /// Removes all exports.
    @Override public void close() {
        closed=true;
        List.copyOf(icons.values()).forEach(Icon::close);
    }

    /// Converts the icon once per replacement.
    private static DbusValue pixmap(TrayIconImage image) {
        var bytes=new ArrayList<DbusValue>();
        for (byte value : XDGTrayPixmap.argb(image)) bytes.add(y(value));
        return array("(iiay)",List.of(struct(i(image.width()),i(image.height()),array("y",bytes))));
    }

    /// Wraps property values in D-Bus variants.
    private static DbusValue properties(Map<String,DbusValue> values) {
        return array("{sv}",values.entrySet().stream().map(e -> entry(s(e.getKey()),v(e.getValue()))).toList());
    }

    /// One item and its menu subtree. Bus reads use immutable snapshots.
    @NotNullByDefault
    private final class Icon implements TrayHandle {
        /// Published object path.
        final String path;
        /// Stable item identity.
        final String id;
        /// Activation handler.
        final @Nullable Runnable primary;
        /// Object registration cleanup.
        final Runnable remove;
        /// Watcher reply.
        final CompletableFuture<Boolean> accepted;
        /// Current hover label.
        volatile String tip;
        /// Current pixmap.
        volatile DbusValue image;
        /// Immutable menu snapshot.
        volatile @Unmodifiable List<TrayMenuItem> menu;
        /// Menu layout revision.
        volatile int revision = 1;
        /// Blocks queued events after removal.
        volatile boolean disposed;

        /// Installs handlers before contacting the watcher.
        Icon(String path, TrayIconSpec spec) {
            this.path=path;
            id=spec.id();
            primary=spec.onPrimaryClick();
            tip=spec.tooltip();
            image=pixmap(spec.icon());
            menu=TrayMenuItem.flattened(spec.menu());
            remove=bus.registerObjectHandler(path,call -> CompletableFuture.completedFuture(invoke(call)));
            accepted=bus.call("org.kde.StatusNotifierWatcher","/StatusNotifierWatcher",
                    "org.kde.StatusNotifierWatcher","RegisterStatusNotifierItem",s(path))
                    .orTimeout(5,TimeUnit.SECONDS).handle((reply,error) -> !disposed && error==null && reply.type()==2);
        }

        /// Exported properties.
        private @Unmodifiable Map<String,DbusValue> fields() {
            return Map.of("Category",s("ApplicationStatus"),"Id",s(id),"Title",s(tip),
                    "Status",s(disposed?"Passive":"Active"),"IconPixmap",image,
                    "ToolTip",struct(s(""),image,s(tip),s("")),"ItemIsMenu",b(false),"Menu",o(path+"/Menu"),
                    "IconName",s(""),"WindowId",u(0));
        }

        /// Posts actions only while the icon is live.
        private void fire(@Nullable Runnable task) {
            if (task!=null && !disposed) post.accept(() -> { if (!disposed) task.run(); });
        }

        /// One menu command or separator.
        private DbusValue layout(int index, TrayMenuItem item) {
            var fields=new LinkedHashMap<String,DbusValue>();
            if (item instanceof TrayMenuItem.Action action) {
                fields.put("label",s(action.label()));
                fields.put("enabled",b(action.enabled()));
                if (action.checked()!=null) {
                    fields.put("toggle-type",s("checkmark"));
                    fields.put("toggle-state",i(action.checked()?1:0));
                }
            } else fields.put("type",s("separator"));
            return struct(i(index),properties(fields),array("v",List.of()));
        }

        /// Handles status and menu queries without waiting for the platform thread.
        private @Unmodifiable List<DbusValue> invoke(DbusMessage call) {
            boolean submenu=call.path().equals(path+"/Menu");
            var entries=menu;
            if (call.iface().equals("org.freedesktop.DBus.Properties")) {
                var props=submenu ? Map.of("Version",u(3),"TextDirection",s("ltr"),"Status",s("normal")) : fields();
                if (call.member().equals("GetAll")) return List.of(properties(props));
                if (call.member().equals("Get")) {
                    @Nullable var value = props.get(call.body().get(1).text());
                    if (value == null) return List.of();
                    return List.of(v(value));
                }
            }
            if (submenu && MENU.equals(call.iface())) {
                switch (call.member()) {
                    case "GetLayout" -> {
                        var children=new ArrayList<DbusValue>();
                        for (int j=0;j<entries.size();j++) children.add(v(layout(j+1,entries.get(j))));
                        return List.of(u(revision),struct(i(0),properties(Map.of("children-display",s("submenu"))),
                                array("v",children)));
                    }
                    case "AboutToShow" -> { return List.of(b(false)); }
                    case "Event" -> {
                        int n=call.body().getFirst().number().intValue()-1;
                        if (n>=0 && n<entries.size() && "clicked".equals(call.body().get(1).text())
                                && entries.get(n) instanceof TrayMenuItem.Action action && action.enabled()) fire(action.onAction());
                    }
                }
            } else if (ITEM.equals(call.iface()) && path.equals(call.path())) {
                switch (call.member()) {
                    case "Activate","SecondaryActivate" -> fire(primary);
                    case "ContextMenu" -> bus.signal(path+"/Menu",MENU,"ItemActivationRequested",i(0),u(0));
                }
            }
            return List.of();
        }

        /// True once the watcher accepts.
        @Override public CompletableFuture<Boolean> ready() { return accepted.copy(); }
        /// Updates title and tooltip.
        @Override public void setTooltip(String value) {
            if (disposed) return;
            tip=value;
            bus.signal(path,ITEM,"NewToolTip");
            bus.signal(path,ITEM,"NewTitle");
        }
        /// Replaces the exported image.
        @Override public void setIcon(TrayIconImage value) {
            if (disposed) return;
            image=pixmap(value);
            bus.signal(path,ITEM,"NewIcon");
        }
        /// Invalidates the menu layout.
        @Override public void setMenu(@Unmodifiable List<TrayMenuItem> items) {
            if (disposed) return;
            menu=TrayMenuItem.flattened(items);
            bus.signal(path+"/Menu",MENU,"LayoutUpdated",u(++revision),i(0));
        }
        /// Retires the item before removing its path.
        @Override public void close() {
            if (disposed) return;
            disposed=true;
            accepted.complete(false);
            icons.remove(path);
            remove.run();
            if (!bus.disconnected().isDone()) bus.signal(path,ITEM,"NewStatus",s("Passive"));
        }
    }
}
