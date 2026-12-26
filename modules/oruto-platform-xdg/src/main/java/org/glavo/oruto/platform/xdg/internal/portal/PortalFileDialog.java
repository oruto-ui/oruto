package org.glavo.oruto.platform.xdg.internal.portal;

import org.glavo.oruto.platform.xdg.internal.XdgUriList;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusConnection;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusMessage;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusValue;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;

/// Asynchronous portal requests scoped to one session connection.
@NotNullByDefault
public final class PortalFileDialog implements FileDialogCapability {
    /// Portal destination.
    static final String SERVICE = PortalRequests.SERVICE;
    /// Portal entry point.
    static final String DESKTOP = PortalRequests.DESKTOP;
    /// Pending requests.
    private final PortalRequests requests;

    /// Uses the session bus when available.
    public PortalFileDialog(@Nullable DbusConnection bus) { requests = new PortalRequests(bus); }

    /// Accepts results only from the service that returned the request handle.
    @Override public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(
            @Nullable WindowSurface owner, FileDialogRequest request) {
        String parent = parentWindow(owner);
        String method = request.mode() == FileDialogMode.SAVE_FILE ? "SaveFile" : "OpenFile";
        return requests.invoke("org.freedesktop.portal.FileChooser", method,
                token -> new DbusValue[]{s(parent), s(request.title()), options(request, token)})
                .thenApply(signal -> signal == null ? List.<Path>of() : paths(signal))
                .exceptionally(_ -> List.of());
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
