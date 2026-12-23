package cloud.oruto.platform.linux.internal.xcb;

import cloud.oruto.spi.clipboard.*;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;

/// Hidden selection window. Reads complete on SelectionNotify without a nested event loop.
@NotNullByDefault
final class XcbSelection implements ClipboardCapability {
    /// Routes XDND selection results to the destination window.
    private final XcbHost host;
    /// Native request stream.
    private final XcbApi api;
    /// Input-only selection owner.
    private final int window;
    /// Standard selection and conversion atoms.
    private final int clipboard, utf8, targets, property;
    /// Current local snapshot.
    private DataTransfer data = DataTransfer.empty();
    /// Coalesced pending read.
    private @Nullable CompletableFuture<DataTransfer> pending;

    /// Owns a private requestor even before the first top level is created.
    XcbSelection(XcbHost host) {
        this.host = host;
        api = host.api;
        window = api.id();
        api.request("create_window", 0, window, api.root, 0, 0, 1, 1, 0, 2, 0, 0, MemorySegment.NULL);
        clipboard = api.atom("CLIPBOARD");
        utf8 = api.atom("UTF8_STRING");
        targets = api.atom("TARGETS");
        property = api.atom("_ORUTO_CLIPBOARD");
    }

    /// Claims ownership with CurrentTime.
    @Override public void write(DataTransfer snapshot) {
        data = snapshot;
        api.request("set_selection_owner", window, clipboard, 0);
        api.request("flush");
    }

    /// Queries the selection owner without transferring text.
    private int owner() {
        var r = api.reply("get_selection_owner", api.request("get_selection_owner", clipboard));
        try { return r.get(JAVA_INT, 8); }
        finally { api.free(r); }
    }

    /// Remote owners are requested as UTF-8 text.
    @Override public boolean hasFormat(String mime) {
        int current = owner();
        return current == window ? data.hasMime(mime) : current != 0 && mime.equals(DataTransfer.TEXT_PLAIN);
    }

    /// Coalesces requests until the next selection notification.
    @Override public CompletableFuture<DataTransfer> readAsync() {
        if (pending != null) return pending.copy();
        pending = new CompletableFuture<>();
        api.request("convert_selection", window, clipboard, utf8, property, 0);
        api.request("flush");
        return pending.copy();
    }

    /// Serves TARGETS or UTF8_STRING, declining unsupported formats and oversized requests.
    private void serve(MemorySegment event) {
        int dest = event.get(JAVA_INT, 12), target = event.get(JAVA_INT, 20), prop = event.get(JAVA_INT, 24);
        if (prop == 0) prop = target;
        try (var a = Arena.ofConfined()) {
            var notice = a.allocate(32, 4);
            notice.set(JAVA_BYTE, 0, (byte) 31);
            MemorySegment.copy(event, 4, notice, 4, 4);
            MemorySegment.copy(event, 12, notice, 8, 12);
            try {
                if (target == targets) {
                    var values = data.hasMime(DataTransfer.TEXT_PLAIN) ? a.allocateFrom(JAVA_INT, targets, utf8)
                            : a.allocateFrom(JAVA_INT, targets);
                    api.request("change_property", 0, dest, prop, 4, 32, values.byteSize() / 4, values);
                } else if (target == utf8) {
                    byte @Nullable [] bytes = data.getBytes(DataTransfer.TEXT_PLAIN);
                    if (bytes == null || bytes.length > api.maxBytes) return;
                    api.bytes(dest, prop, utf8, bytes);
                } else return;
                notice.set(JAVA_INT, 20, prop);
            } finally { api.request("send_event", 0, dest, 0, notice); }
        }
    }

    /// Processes selection requests, transfers and ownership changes.
    void event(int type, MemorySegment e) {
        if (type == 29) {
            if (e.get(JAVA_INT, 12) == clipboard) data = DataTransfer.empty();
        } else if (type == 30) {
            if (e.get(JAVA_INT, 8) == window && e.get(JAVA_INT, 16) == clipboard) serve(e);
        } else {
            int dest = e.get(JAVA_INT, 8), prop = e.get(JAVA_INT, 20);
            if (dest == window && e.get(JAVA_INT, 12) == clipboard && pending != null) {
                @Nullable var read = pending;
                pending = null;
                try {
                    read.complete(prop == property ? DataTransfer.ofText(
                            new String(api.property(window, property, utf8, true), StandardCharsets.UTF_8))
                            : DataTransfer.empty());
                } catch (RuntimeException failure) { read.completeExceptionally(failure); }
            } else if (e.get(JAVA_INT, 12) == api.atom("XdndSelection")) {
                @Nullable var target = host.windows.get(dest);
                if (target != null) target.xdnd.finish(prop);
            }
        }
    }

    /// Releases pending readers on disconnect.
    void close() { if (pending != null) pending.complete(DataTransfer.empty()); }
}
