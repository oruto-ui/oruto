package org.glavo.oruto.platform.xdg.internal.xcb;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.clipboard.PrimarySelectionCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// X11 `PRIMARY` selection (predefined atom `1`) supporting middle-click paste without touching `CLIPBOARD`.
@NotNullByDefault
public final class XCBPrimarySelection implements PrimarySelectionCapability {
    /// X11 predefined atom ID for `XA_PRIMARY`.
    public static final int ATOM_PRIMARY = 1;

    /// Owning XCB host.
    private final XCBHost host;
    /// Native XCB bindings.
    private final XCBBindings api;
    /// Private input-only window owning `PRIMARY`.
    private final int window;
    /// Conversion atoms.
    private final int utf8, property;
    /// Current local primary selection text.
    private @Nullable String localText;
    /// Pending async read from an external owner.
    private @Nullable CompletableFuture<@Nullable String> pending;
    /// Monotonic generation guarding timeout cancellation.
    private long readGeneration;
    /// Timeout for unresponsive remote X11 owners.
    private static final long READ_TIMEOUT_NANOS = 5_000_000_000L;

    /// Creates a primary selection owner attached to {@code host}.
    XCBPrimarySelection(XCBHost host) {
        this.host = host;
        this.api = host.api;
        this.window = api.id();
        api.request("create_window", 0, window, api.root, 0, 0, 1, 1, 0, 2, 0, 1 << 11,
                api.arena.allocateFrom(JAVA_INT, 1 << 22));
        this.utf8 = api.atom("UTF8_STRING");
        this.property = api.atom("_ORUTO_PRIMARY");
    }

    /// Claims ownership of `XA_PRIMARY` with plain UTF-8 text.
    @Override public void writePrimary(String text) {
        Objects.requireNonNull(text, "text");
        localText = text.isEmpty() ? null : text;
        api.request("set_selection_owner", localText == null ? 0 : window, ATOM_PRIMARY, 0);
        api.request("flush");
    }

    /// Queries the current `XA_PRIMARY` owner window.
    private int owner() {
        var r = api.reply("get_selection_owner", api.request("get_selection_owner", ATOM_PRIMARY));
        try {
            return r.get(JAVA_INT, 8);
        } finally {
            api.free(r);
        }
    }

    /// Reads `XA_PRIMARY` asynchronously as UTF-8 text.
    @Override public CompletableFuture<@Nullable String> readPrimaryAsync() {
        if (pending != null) return pending.copy();
        if (owner() == window) return CompletableFuture.completedFuture(localText);
        var read = new CompletableFuture<@Nullable String>();
        pending = read;
        long gen = ++readGeneration;
        host.loop.schedule(System.nanoTime() + READ_TIMEOUT_NANOS, () -> {
            if (gen != readGeneration || pending != read) return;
            pending = null;
            read.complete(null);
        });
        api.request("convert_selection", window, ATOM_PRIMARY, utf8, property, 0);
        api.request("flush");
        return read.copy();
    }

    /// Handles `SelectionClear` (29), `SelectionRequest` (30), and `SelectionNotify` (31) for `XA_PRIMARY`.
    boolean event(int type, MemorySegment e) {
        if (type == 29 && e.get(JAVA_INT, 12) == ATOM_PRIMARY) {
            localText = null;
            return true;
        }
        if (type == 30 && e.get(JAVA_INT, 8) == window && e.get(JAVA_INT, 16) == ATOM_PRIMARY) {
            serve(e);
            return true;
        }
        if (type == 31 && e.get(JAVA_INT, 8) == window && e.get(JAVA_INT, 12) == ATOM_PRIMARY && pending != null) {
            var read = Objects.requireNonNull(pending);
            pending = null;
            int prop = e.get(JAVA_INT, 20);
            if (prop != property) {
                read.complete(null);
                return true;
            }
            try {
                byte[] bytes = api.property(window, property, utf8, true);
                read.complete(bytes.length == 0 ? null : new String(bytes, StandardCharsets.UTF_8));
            } catch (RuntimeException failure) {
                read.complete(null);
            }
            return true;
        }
        return false;
    }

    /// Serves `UTF8_STRING` bytes to a requesting X11 client.
    private void serve(MemorySegment event) {
        int dest = event.get(JAVA_INT, 12), target = event.get(JAVA_INT, 20), prop = event.get(JAVA_INT, 24);
        if (prop == 0) prop = target;
        try (var a = Arena.ofConfined()) {
            var notice = a.allocate(32, 4);
            notice.set(JAVA_BYTE, 0, (byte) 31);
            MemorySegment.copy(event, 4, notice, 4, 4);
            MemorySegment.copy(event, 12, notice, 8, 12);
            if (target == utf8 && localText != null) {
                byte[] bytes = localText.getBytes(StandardCharsets.UTF_8);
                if (bytes.length <= api.maxBytes) {
                    api.bytes(dest, prop, utf8, bytes);
                    notice.set(JAVA_INT, 20, prop);
                }
            }
            api.request("send_event", 0, dest, 0, notice);
            api.request("flush");
        }
    }

    /// Releases pending reads on disconnect.
    void close() {
        if (pending != null) {
            pending.complete(null);
            pending = null;
        }
    }
}
