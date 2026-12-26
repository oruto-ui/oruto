package org.glavo.oruto.platform.xdg.internal.a11y;

import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.glavo.oruto.spi.a11y.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.xdg.internal.a11y.AtSpiNode.*;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;

/// Per-surface AT-SPI2 application. Registration never projects the semantic tree.
@NotNullByDefault
public final class XdgAtSpiBridge implements AccessibilityCapability, AutoCloseable {
    /// The platform writer owns all semantic state.
    private final Executor writer;
    /// Dedicated AT-SPI bus, independent of portal traffic.
    private volatile @Nullable DbusConnection bus;
    /// Source of snapshots while the surface is mounted.
    private volatile @Nullable AccessibilityBridgeHandler handler;
    /// Unique names of consumers observing the current projection.
    private final Set<String> clients = new HashSet<>();
    /// Terminal state guards discovery completing after surface teardown.
    private boolean closed;
    /// The bus discovery task, if in progress.
    private @Nullable Thread discovery;
    /// Registry-assigned application ID.
    private int applicationId;
    /// Last advertised keyboard focus.
    private @Nullable Long focus;

    /// Defers bus discovery until a semantic source is installed.
    public XdgAtSpiBridge(Executor writer) {
        this.writer = writer;
    }

    /// Takes ownership of an already authenticated accessibility bus connection.
    public XdgAtSpiBridge(Executor writer, DbusConnection connection) {
        this(writer);
        register(connection);
    }

    /// Swaps the source without activating a new tree.
    @Override public synchronized void setHandler(@Nullable AccessibilityBridgeHandler next) {
        if (closed || handler == next) return;
        detach();
        handler = next;
        if (next != null && bus == null && discovery == null) {
            discovery = Thread.ofVirtual().name("oruto-atspi").unstarted(this::discover);
            discovery.start();
        }
    }

    /// Frees the projection as soon as no clients observe the tree.
    private synchronized void detach() {
        if (clients.isEmpty()) return;
        clients.clear();
        focus = null;
        if (handler != null) handler.onClientDetached();
    }

    /// Resolves the accessibility bus without blocking the platform writer.
    private void discover() {
        try {
            @Nullable String address = System.getenv("AT_SPI_BUS_ADDRESS");
            if (address == null || address.isBlank()) {
                @Nullable String session = System.getenv("DBUS_SESSION_BUS_ADDRESS");
                if (session == null || session.isBlank()) return;
                try (var temporary = DbusConnection.connect(session)) {
                    var reply = temporary.call("org.a11y.Bus", "/org/a11y/bus", "org.a11y.Bus", "GetAddress")
                            .get(5, TimeUnit.SECONDS);
                    if (reply.type() != 2 || reply.body().isEmpty()) return;
                    address = reply.body().getFirst().text();
                }
            }
            if (!address.isBlank()) register(DbusConnection.connect(address));
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException | ExecutionException | TimeoutException | RuntimeException unavailable) {
            // Accessibility services are optional in minimal sessions.
        } finally {
            synchronized (this) { discovery = null; }
        }
    }

    /// Publishes the application root before calling Socket.Embed.
    private void register(DbusConnection connection) {
        synchronized (this) {
            if (closed) {
                connection.close();
                return;
            }
            bus = connection;
        }
        connection.disconnected().whenComplete((ignored, error) -> writer.execute(() -> {
            if (connection != bus) return;
            bus = null;
            detach();
        }));
        connection.registerObjectHandler(PATH, call ->
                CompletableFuture.supplyAsync(() -> dispatch(connection, call), writer));
        connection.addSignalListener("type='signal',sender='org.freedesktop.DBus',interface='org.freedesktop.DBus',"
                + "member='NameOwnerChanged'", event -> {
            if (!event.sender().equals("org.freedesktop.DBus") || !event.member().equals("NameOwnerChanged")
                    || event.body().size() != 3
                    || !event.body().get(0).signature().equals("s")
                    || !event.body().get(2).signature().equals("s")
                    || !event.body().get(2).text().isEmpty()) return;
            writer.execute(() -> {
                synchronized (XdgAtSpiBridge.this) {
                    if (connection != bus || !clients.contains(event.body().getFirst().text())) return;
                    if (clients.size() == 1) detach();
                    else clients.remove(event.body().getFirst().text());
                }
            });
        });
        connection.call(PREFIX + "Registry", ROOT, PREFIX + "Socket", "Embed", struct(s(connection.uniqueName()), o(ROOT)));
    }

    /// Registry housekeeping (including Application.Id assignment) needs no tree.
    private @Unmodifiable List<DbusValue> application(DbusMessage call) {
        var args = call.body();
        if (call.member().equals("Set") && args.get(1).text().equals("Id")) {
            applicationId = args.get(2).unwrap().number().intValue();
            return List.of();
        }
        var props = Map.of("Id", i(applicationId), "ToolkitName", s("Oruto"), "Version", s("1"),
                "AtspiVersion", s("2.1"));
        return List.of(switch (call.member()) {
            case "GetAll" -> dictionary(props);
            case "Get" -> v(Objects.requireNonNull(props.get(args.get(1).text())));
            case "GetLocale" -> s(Locale.getDefault().toLanguageTag());
            default -> throw new IllegalArgumentException("Unknown application method");
        });
    }

    /// Attaches once, then resolves each object against the latest committed tree.
    private @Unmodifiable List<DbusValue> dispatch(DbusConnection connection, DbusMessage call) {
        @Nullable AccessibilityBridgeHandler activeHandler;
        synchronized (this) {
            if (connection != bus || handler == null) throw new IllegalStateException("Surface unavailable");
            activeHandler = handler;
            if (call.path().equals(ROOT) && (call.iface().equals(PREFIX + "Application")
                    || call.iface().equals("org.freedesktop.DBus.Properties") && !call.body().isEmpty()
                    && call.body().getFirst().text().equals(PREFIX + "Application"))) return application(call);
            if (clients.isEmpty()) activeHandler.onClientAttached();
            clients.add(call.sender());
        }
        var root = Objects.requireNonNull(activeHandler.root());
        var node = call.path().equals(ROOT) ? root : Objects.requireNonNull(
                activeHandler.node(Long.parseUnsignedLong(call.path().substring(PATH.length()))));
        return new AtSpiNode(activeHandler, connection.uniqueName(), node, root.id()).reply(call);
    }

    /// Emits only while a consumer observes the tree. No text values are included.
    @Override public synchronized void notifyTreeUpdated(long commitVersion, @Unmodifiable List<Long> changedIds, @Nullable Long focusedNodeId) {
        if (clients.isEmpty() || handler == null) return;
        @Nullable var connection = bus;
        @Nullable var root = handler.root();
        if (connection == null || root == null) return;
        for (long id : changedIds) {
            connection.signal(path(id, root.id()), PREFIX + "Event.Object", "VisibleDataChanged",
                    s(""), i(0), i(0), v(i(0)), array("{sv}", List.of()));
        }
        if (!Objects.equals(focus, focusedNodeId)) {
            if (focus != null) focused(connection, root.id(), focus, false);
            focus = focusedNodeId;
            if (focus != null) focused(connection, root.id(), focus, true);
        }
    }

    /// Publishes focus acquisition and loss using the standard event tuple.
    private static void focused(DbusConnection connection, long root, long id, boolean value) {
        connection.signal(path(id, root), PREFIX + "Event.Object", "StateChanged",
                s("focused"), i(value ? 1 : 0), i(0), v(i(0)), array("{sv}", List.of()));
    }

    /// Disconnecting the unique name also removes its registry embedding.
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (discovery != null) discovery.interrupt();
        @Nullable var connection = bus;
        bus = null;
        if (connection != null) connection.close();
        detach();
        handler = null;
    }
}
