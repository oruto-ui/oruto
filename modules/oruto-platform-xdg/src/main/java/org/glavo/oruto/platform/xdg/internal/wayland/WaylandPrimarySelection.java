package org.glavo.oruto.platform.xdg.internal.wayland;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.clipboard.PrimarySelectionCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;
import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.number;
import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.object;
import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.string;

/// Optional Wayland primary selection (`zwp_primary_selection_device_manager_v1`, middle-click paste).
@NotNullByDefault
public final class WaylandPrimarySelection implements PrimarySelectionCapability {
    /// Wire name of the optional Wayland primary selection global.
    public static final String GLOBAL_NAME = "zwp_primary_selection_device_manager_v1";
    /// Preferred UTF-8 plain text MIME type.
    private static final String UTF8_MIME = "text/plain;charset=utf-8";
    /// Maximum UTF-8 bytes accepted from a remote primary selection owner.
    private static final int MAX_BYTES = 1 << 20;

    /// Owning Wayland display host.
    private final WaylandHost host;
    /// Bound `zwp_primary_selection_device_v1` proxy.
    private final MemorySegment device;
    /// MIME sets advertised by pending offers.
    private final Map<Long, Set<String>> offers = new HashMap<>();
    /// Current compositor-advertised primary selection offer.
    private MemorySegment selection = NULL;
    /// Locally owned primary selection source.
    private MemorySegment ownedSource = NULL;
    /// Last published local text for zero-roundtrip reads.
    private @Nullable String localText;

    /// Creates a primary selection handler when the manager and seat globals are both available.
    WaylandPrimarySelection(WaylandHost host, MemorySegment manager, MemorySegment seat) {
        this.host = host;
        this.device = host.create(manager, 1, "zwp_primary_selection_device_v1", seat);
        host.listen(device, this::onEvent);
    }

    /// Dispatches `data_offer` and `selection` events from the compositor.
    private void onEvent(int op, MemorySegment args) {
        if (op == 0) {
            var offer = object(args, 0);
            var formats = new LinkedHashSet<String>();
            offers.put(offer.address(), formats);
            host.listen(offer, (event, data) -> {
                if (event == 0) formats.add(string(data, 0));
            });
        } else if (op == 1) {
            if (selection.address() != 0) {
                offers.remove(selection.address());
                host.destroy(selection, 1);
            }
            selection = object(args, 0);
            localText = null;
        }
    }

    /// Publishes plain UTF-8 text to the Wayland primary selection.
    @Override public void writePrimary(String text) {
        Objects.requireNonNull(text, "text");
        var manager = host.global(GLOBAL_NAME);
        if (manager.address() == 0 || device.address() == 0) return;
        if (ownedSource.address() != 0) {
            host.destroy(ownedSource, 1);
            ownedSource = NULL;
        }
        if (text.isEmpty()) {
            localText = null;
            host.request(device, 0, NULL, host.seat.serial);
            return;
        }
        localText = text;
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        var source = host.create(manager, 0, "zwp_primary_selection_source_v1");
        ownedSource = source;
        host.listen(source, (op, args) -> {
            if (op == 0) {
                int fd = number(args, 1);
                host.transfers.execute(() -> writeAll(fd, utf8));
            } else if (op == 1 && source.address() == ownedSource.address()) {
                ownedSource = NULL;
                localText = null;
                host.destroy(source, 1);
            }
        });
        host.request(source, 0, UTF8_MIME);
        host.request(source, 0, "text/plain");
        host.request(device, 0, source, host.seat.serial);
    }

    /// Asynchronously reads the current Wayland primary selection text.
    @Override public CompletableFuture<@Nullable String> readPrimaryAsync() {
        if (localText != null) return CompletableFuture.completedFuture(localText);
        if (selection.address() == 0) return CompletableFuture.completedFuture(null);
        var mimes = offers.get(selection.address());
        if (mimes == null || mimes.isEmpty()) return CompletableFuture.completedFuture(null);
        String chosen = mimes.contains(UTF8_MIME) ? UTF8_MIME
                : mimes.contains("text/plain") ? "text/plain" : null;
        if (chosen == null) return CompletableFuture.completedFuture(null);
        try (var scratch = Arena.ofConfined()) {
            var pipe = scratch.allocate(8, 4);
            if (!host.libc.pipe(pipe)) return CompletableFuture.completedFuture(null);
            int reader = pipe.get(JAVA_INT, 0);
            int writer = pipe.get(JAVA_INT, 4);
            try {
                host.request(selection, 0, chosen, writer);
                return CompletableFuture.supplyAsync(() -> readAll(reader), host.transfers);
            } catch (RuntimeException failure) {
                host.libc.i("close", reader);
                return CompletableFuture.completedFuture(null);
            } finally {
                host.libc.i("close", writer);
            }
        }
    }

    /// Reads up to {@link #MAX_BYTES} bytes from a non-blocking pipe descriptor.
    private @Nullable String readAll(int fd) {
        try (var arena = Arena.ofConfined()) {
            var poll = arena.allocate(8, 4);
            poll.set(JAVA_INT, 0, fd);
            poll.set(JAVA_SHORT, 4, (short) 1);
            var block = arena.allocate(4096, 1);
            var out = new ByteArrayOutputStream();
            while (out.size() < MAX_BYTES) {
                int ready = host.libc.i("poll", poll, 1L, 200);
                if (ready <= 0) break;
                int n = (int) host.libc.l("read", fd, block, block.byteSize());
                if (n <= 0) break;
                out.writeBytes(block.asSlice(0, n).toArray(JAVA_BYTE));
            }
            return out.size() == 0 ? null : out.toString(StandardCharsets.UTF_8);
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Writes UTF-8 bytes to the compositor-supplied pipe descriptor and closes it.
    private void writeAll(int fd, byte[] bytes) {
        try (var arena = Arena.ofConfined()) {
            var poll = arena.allocate(8, 4);
            poll.set(JAVA_INT, 0, fd);
            poll.set(JAVA_SHORT, 4, (short) 4);
            var data = arena.allocateFrom(JAVA_BYTE, bytes);
            int at = 0;
            while (at < bytes.length) {
                int ready = host.libc.i("poll", poll, 1L, 200);
                if (ready <= 0) break;
                long n = host.libc.l("write", fd, data.asSlice(at), Math.min(4096, bytes.length - at));
                if (n <= 0) break;
                at += (int) n;
            }
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Releases bound proxies during display teardown.
    void close() {
        if (ownedSource.address() != 0) {
            host.destroy(ownedSource, 1);
            ownedSource = NULL;
        }
        if (selection.address() != 0) {
            host.destroy(selection, 1);
            selection = NULL;
        }
        offers.clear();
        if (device.address() != 0) {
            host.destroy(device, 1);
        }
    }
}
