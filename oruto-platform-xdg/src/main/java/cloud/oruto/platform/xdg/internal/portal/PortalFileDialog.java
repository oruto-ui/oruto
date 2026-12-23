package cloud.oruto.platform.xdg.internal.portal;

import cloud.oruto.platform.xdg.internal.XdgUriList;
import cloud.oruto.platform.xdg.internal.dbus.DbusConnection;
import cloud.oruto.platform.xdg.internal.dbus.DbusMessage;
import cloud.oruto.platform.xdg.internal.dbus.DbusValue;
import cloud.oruto.spi.dialog.FileDialogCapability;
import cloud.oruto.spi.dialog.FileDialogMode;
import cloud.oruto.spi.dialog.FileDialogRequest;
import cloud.oruto.spi.surface.NativeHandleCapability;
import cloud.oruto.spi.surface.NativeSurfaceKind;
import cloud.oruto.spi.surface.WindowSurface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static cloud.oruto.platform.xdg.internal.dbus.DbusValue.*;

/// Asynchronous portal requests scoped to one session connection.
@NotNullByDefault
public final class PortalFileDialog implements FileDialogCapability {
    /// Shared portal destination.
    static final String SERVICE = "org.freedesktop.portal.Desktop";
    /// Portal entry point.
    static final String DESKTOP = "/org/freedesktop/portal/desktop";
    /// Request response interface.
    private static final String REQUEST = "org.freedesktop.portal.Request";
    /// Null when the desktop has no session bus.
    private final @Nullable DbusConnection bus;
    /// Includes requests awaiting a response after a successful method return.
    private final Set<CompletableFuture<@Unmodifiable List<Path>>> pending = ConcurrentHashMap.newKeySet();

    /// Cancels outstanding requests when the host disconnects.
    public PortalFileDialog(@Nullable DbusConnection bus) {
        this.bus = bus;
        if (bus != null) bus.disconnected().whenComplete((_, _) ->
                pending.forEach(result -> result.complete(List.of())));
    }

    /// Accepts results only from the service that returned the request handle.
    @Override public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(
            @Nullable WindowSurface owner, FileDialogRequest request) {
        if (bus == null) return CompletableFuture.completedFuture(List.of());
        var result = new CompletableFuture<@Unmodifiable List<Path>>();
        pending.add(result);
        result.whenComplete((_, _) -> pending.remove(result));
        if (bus.disconnected().isDone()) {
            result.complete(List.of());
            return result;
        }
        String token = "oruto_" + UUID.randomUUID().toString().replace("-", "");
        String sender = bus.uniqueName().substring(1).replace('.', '_');
        String predicted = DESKTOP + "/request/" + sender + "/" + token;
        String parent = parentWindow(owner);
        String method = request.mode() == FileDialogMode.SAVE_FILE ? "SaveFile" : "OpenFile";
        var reply = new CompletableFuture<DbusMessage>();
        String rule = "type='signal',sender='" + SERVICE + "',interface='" + REQUEST + "',member='Response'";
        bus.addSignalListener(rule, signal -> {
            if (!REQUEST.equals(signal.iface()) || !"Response".equals(signal.member())) return;
            if (!reply.isDone() && !signal.path().equals(predicted)) return;
            reply.thenAccept(handle -> {
                if (handle.sender().equals(signal.sender()) && handle.body().getFirst().text().equals(signal.path())) {
                    result.complete(paths(signal));
                }
            }).exceptionally(_ -> { result.complete(List.of()); return null; });
        }).thenCompose(remove -> {
            result.whenComplete((_, _) -> remove.run());
            return bus.call(SERVICE, DESKTOP, "org.freedesktop.portal.FileChooser", method,
                    s(parent), s(request.title()), options(request, token));
        }).whenComplete((message, error) -> {
            if (error != null || message.type() != 2 || message.body().size() != 1
                    || !"o".equals(message.body().getFirst().signature())) {
                result.complete(List.of());
            } else {
                reply.complete(message);
            }
        });
        return result;
    }

    /// X11 parents use hexadecimal XIDs. Wayland needs an exported foreign handle.
    private static String parentWindow(@Nullable WindowSurface owner) {
        if (owner == null) return "";
        @Nullable NativeHandleCapability nativeWindow = owner.queryCapability(NativeHandleCapability.class);
        return nativeWindow != null && nativeWindow.nativeSurfaceKind() == NativeSurfaceKind.XCB_WINDOW
                ? "x11:" + Long.toHexString(nativeWindow.nativeHandle()) : "";
    }

    /// Encodes mode flags, NUL-terminated folder bytes and named glob groups.
    private static DbusValue options(FileDialogRequest request, String token) {
        var options = new ArrayList<DbusValue>();
        options.add(entry(s("handle_token"), v(s(token))));
        switch (request.mode()) {
            case OPEN_MULTIPLE -> options.add(entry(s("multiple"), v(b(true))));
            case SELECT_DIRECTORY -> options.add(entry(s("directory"), v(b(true))));
            case SAVE_FILE -> {
                if (request.defaultFileName() != null) {
                    options.add(entry(s("current_name"), v(s(request.defaultFileName()))));
                }
            }
            case OPEN_FILE -> {}
        }
        if (request.initialDirectory() != null) {
            var bytes = new ArrayList<DbusValue>();
            String folder = request.initialDirectory().toAbsolutePath().toString();
            for (byte value : folder.getBytes(StandardCharsets.UTF_8)) bytes.add(y(value & 255));
            bytes.add(y(0));
            options.add(entry(s("current_folder"), v(array("y", bytes))));
        }
        if (!request.filters().isEmpty()) {
            var filters = new ArrayList<DbusValue>();
            for (var filter : request.filters()) {
                var patterns = new ArrayList<DbusValue>();
                for (String extension : filter.extensions()) patterns.add(struct(u(0), s("*." + extension)));
                filters.add(struct(s(filter.description()), array("(us)", patterns)));
            }
            options.add(entry(s("filters"), v(array("(sa(us))", filters))));
        }
        return array("{sv}", options);
    }

    /// A cancelled or malformed response never selects a file.
    private static @Unmodifiable List<Path> paths(DbusMessage signal) {
        var body = signal.body();
        if (body.size() != 2 || body.getFirst().number().intValue() != 0) return List.of();
        for (var option : body.get(1).items()) {
            if (!"uris".equals(option.items().getFirst().text())) continue;
            var uris = option.items().getLast().unwrap().items();
            var paths = new ArrayList<Path>();
            for (var uri : uris) {
                if (uri.text().lines().count() == 1) paths.addAll(XdgUriList.parse(uri.text()));
            }
            return List.copyOf(paths);
        }
        return List.of();
    }
}
