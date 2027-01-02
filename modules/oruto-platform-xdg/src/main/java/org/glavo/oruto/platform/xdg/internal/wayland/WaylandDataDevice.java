package org.glavo.oruto.platform.xdg.internal.wayland;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.spi.surface.*;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Clipboard and drop offers share a bounded pipe reader outside the display thread.
@NotNullByDefault
final class WaylandDataDevice implements ClipboardCapability {
    /// Wayland text alias.
    private static final String UTF8 = "text/plain;charset=utf-8";
    /// Native display.
    private final WaylandHost host;
    /// Seat data device, if available.
    private final MemorySegment device;
    /// Offers advertised before selection or drag enter.
    private final Map<Long, Set<String>> offers = new HashMap<>();
    /// Current selection.
    private MemorySegment selection = NULL;
    /// Active drag.
    private MemorySegment drag = NULL;
    /// Destination under the drag.
    private @Nullable WaylandSurface target;
    /// Logical position.
    private float x, y;
    /// Drag serial.
    private int serial;
    /// Accepted MIME.
    private @Nullable String accepted;
    /// Negotiated Wayland drag-and-drop action bitmask from wl_data_offer.action.
    private int dndAction;
    /// Most recent publication before the compositor reports new ownership.
    private @Nullable DataTransfer local;

    /// Registers on the seat if data transfer is advertised.
    WaylandDataDevice(WaylandHost host) {
        this.host = host;
        var manager = host.global("wl_data_device_manager");
        var seat = host.global("wl_seat");
        device = manager.address() == 0 || seat.address() == 0 ? NULL
                : host.create(manager, 1, "wl_data_device", seat);
        if (device.address() != 0) host.listen(device, this::event);
    }

    /// Dispatches offers and tracks their distinct drag and selection lifetimes.
    private void event(int op, MemorySegment args) {
        switch (op) {
            case 0 -> {
                var offer = object(args, 0);
                var formats = new LinkedHashSet<String>();
                offers.put(offer.address(), formats);
                host.listen(offer, (event, data) -> {
                    if (event == 0) formats.add(string(data, 0));
                    else if (event == 2 && offer.address() == drag.address()) dndAction = number(data, 0);
                });
            }
            case 1 -> {
                target = host.surfaces.get(object(args, 1).address());
                serial = number(args, 0);
                drag = object(args, 4);
                dndAction = 0;
                move(args, DropAction.ENTER);
            }
            case 2 -> {
                if (target != null) deliver(target, DropAction.LEAVE, x, y, DataTransfer.empty());
                release(drag);
                drag = NULL;
                target = null;
                dndAction = 0;
            }
            case 3 -> move(args, DropAction.OVER);
            case 4 -> drop();
            case 5 -> {
                release(selection);
                selection = object(args, 0);
                local = null;
                if (change != null) change.run();
            }
        }
    }

    /// Invokes a live target on the platform thread.
    private DropEffect deliver(WaylandSurface window, DropAction action, float px, float py, DataTransfer data) {
        return deliver(window, action, px, py, data, null);
    }

    /// Invokes a live target on the platform thread with optional lazy {@link AsyncDataTransfer}.
    private DropEffect deliver(WaylandSurface window, DropAction action, float px, float py, DataTransfer data,
                               @Nullable AsyncDataTransfer asyncData) {
        if (window.isClosed()) return DropEffect.NONE;
        return window.drop(new HostDropEvent(action, px, py, data, host.seat.keyboard.modifiers(), asyncData));
    }

    /// Offers copy semantics for files and text.
    private void move(MemorySegment args, DropAction action) {
        int index = action == DropAction.ENTER ? 2 : 1;
        x = number(args, index) / 256f;
        y = number(args, index + 1) / 256f;
        if (drag.address() == 0 || target == null) return;
        accepted = mime(drag, DataTransfer.TEXT_URI_LIST);
        if (accepted == null) accepted = mime(drag, DataTransfer.TEXT_PLAIN);
        DropEffect effect = deliver(target, action, x, y, DataTransfer.empty(),
                XDGAsyncTransfer.buildLazyTransfer(offers.getOrDefault(drag.address(), Set.of()),
                        raw -> readBytes(drag, raw, new CompletableFuture<>()), null));
        if (effect == DropEffect.NONE) accepted = null;
        if (host.version(device) >= 3) {
            if (accepted == null) host.request(drag, 4, 0, 0);
            else host.request(drag, 4, 3, effect == DropEffect.MOVE ? 2 : 1);
        }
        host.request(drag, 0, serial, accepted == null ? NULL : accepted);
    }

    /// Retains the proxy until all dropped bytes have arrived.
    private void drop() {
        if (target == null || accepted == null || drag.address() == 0) {
            release(drag);
            drag = NULL;
            target = null;
            return;
        }
        var dest = target;
        var offer = drag;
        int negotiated = dndAction;
        float px = x, py = y;
        target = null;
        drag = NULL;
        dndAction = 0;
        read(offer, accepted).whenComplete((value, failure) -> host.loop.post(() -> {
            try {
                if (failure == null && !host.closing) {
                    deliver(dest, DropAction.DROP, px, py, value);
                    if (host.version(device) >= 3 && negotiated != 0) host.request(offer, 3);
                }
            } finally {
                if (!host.closing) release(offer);
            }
        }));
    }

    /// Retires an offer.
    private void release(MemorySegment offer) {
        if (offers.remove(offer.address()) != null) host.destroy(offer, 2);
    }

    /// Chooses a standard MIME alias.
    private @Nullable String mime(MemorySegment offer, String mime) {
        var formats = offers.getOrDefault(offer.address(), Set.of());
        if (mime.equals(DataTransfer.TEXT_PLAIN) && formats.contains(UTF8)) return UTF8;
        return formats.contains(mime) ? mime : null;
    }

    /// Exposes the most recent local selection or offered MIME types.
    @Override public boolean hasFormat(String mime) {
        return local != null ? local.hasMime(mime) : mime(selection, mime) != null;
    }

    /// Reads each supported representation, falling back to the first offered type.
    @Override public CompletableFuture<DataTransfer> readAsync() {
        if (local != null) return CompletableFuture.completedFuture(local);
        var combined = CompletableFuture.completedFuture(DataTransfer.builder());
        boolean requested = false;
        for (String key : java.util.List.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML,
                DataTransfer.TEXT_URI_LIST, DataTransfer.IMAGE_PNG)) {
            @Nullable String offered = mime(selection,key);
            if (offered == null) continue;
            requested = true;
            combined = combined.thenCombine(read(selection,offered), (builder, part) -> {
                byte @Nullable [] bytes = part.getBytes(key);
                return bytes == null ? builder : builder.putBytes(key,bytes);
            });
        }
        if (requested) return combined.thenApply(DataTransfer.Builder::build);
        @Nullable String type = offers.getOrDefault(selection.address(), Set.of()).stream().findFirst().orElse(null);
        if (type == null) return CompletableFuture.completedFuture(DataTransfer.empty());
        return read(selection, type);
    }

    /// Enumerates offered MIME types immediately and opens a pipe strictly when a caller reads a format.
    @Override public CompletableFuture<AsyncDataTransfer> readItemsAsync() {
        if (local != null) return CompletableFuture.completedFuture(AsyncDataTransfer.fromSnapshot(local));
        if (selection.address() == 0) return CompletableFuture.completedFuture(AsyncDataTransfer.empty());
        var offer = selection;
        Set<String> offered = Set.copyOf(offers.getOrDefault(offer.address(), Set.of()));
        return CompletableFuture.completedFuture(XDGAsyncTransfer.buildLazyTransfer(offered, raw -> {
            var future = new CompletableFuture<byte @Nullable []>();
            if (host.closing || offer.address() != selection.address()) {
                future.complete(null);
                return future;
            }
            return readBytes(offer, raw, future);
        }, null));
    }

    /// Sends one pipe end to the source and reads raw bytes for a single MIME type on a background worker.
    private CompletableFuture<byte @Nullable []> readBytes(MemorySegment offer, String type,
                                                           CompletableFuture<byte @Nullable []> target) {
        try (var scratch = Arena.ofConfined()) {
            var pipe = scratch.allocate(8, 4);
            if (!host.libc.pipe(pipe)) {
                target.complete(null);
                return target;
            }
            int reader = pipe.get(JAVA_INT, 0), writer = pipe.get(JAVA_INT, 4);
            try {
                host.request(offer, 1, type, writer);
                host.transfers.execute(() -> {
                    if (target.isCancelled()) {
                        host.libc.i("close", reader);
                        return;
                    }
                    try {
                        target.complete(receiveBytes(reader, target));
                    } catch (Throwable failure) {
                        target.completeExceptionally(failure);
                    }
                });
                return target;
            } catch (Throwable failure) {
                host.libc.i("close", reader);
                target.completeExceptionally(failure);
                return target;
            } finally {
                host.libc.i("close", writer);
            }
        }
    }

    /// Receives bounded raw bytes with timeout and cancellation support.
    private byte @Nullable [] receiveBytes(int fd, CompletableFuture<?> cancellation) {
        try (var scratch = Arena.ofConfined()) {
            var data = new ByteArrayOutputStream();
            var block = scratch.allocate(8192);
            var poll = scratch.allocate(8, 4);
            poll.set(JAVA_INT, 0, fd);
            poll.set(JAVA_SHORT, 4, (short) 1);
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (!host.closing && !cancellation.isCancelled() && System.nanoTime() < deadline && data.size() <= (32 << 20)) {
                int ready = host.libc.i("poll", poll, 1L, 200);
                if (ready == 0) continue;
                if (ready < 0) {
                    if (XDGCall.errno() == 4) continue;
                    break;
                }
                int n = (int) host.libc.l("read", fd, block, block.byteSize());
                if (n < 0) {
                    if (XDGCall.errno() == 4) continue;
                    break;
                }
                if (n == 0) return data.toByteArray();
                data.writeBytes(block.asSlice(0, n).toArray(JAVA_BYTE));
            }
            return null;
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Sends one pipe end to the source and reads on a worker.
    private CompletableFuture<DataTransfer> read(MemorySegment offer, String type) {
        try (var scratch = Arena.ofConfined()) {
            var pipe = scratch.allocate(8, 4);
            if (!host.libc.pipe(pipe)) return CompletableFuture.completedFuture(DataTransfer.empty());
            int reader = pipe.get(JAVA_INT, 0), writer = pipe.get(JAVA_INT, 4);
            try {
                host.request(offer, 1, type, writer);
                return CompletableFuture.supplyAsync(() -> receive(reader, type), host.transfers);
            } catch (Throwable failure) {
                host.libc.i("close", reader);
                throw failure;
            } finally {
                host.libc.i("close", writer);
            }
        }
    }

    /// Receives a bounded snapshot with a deadline on stalled transfers.
    private DataTransfer receive(int fd, String type) {
        try (var scratch = Arena.ofConfined()) {
            var data = new ByteArrayOutputStream();
            var block = scratch.allocate(8192);
            var poll = scratch.allocate(8, 4);
            poll.set(JAVA_INT, 0, fd);
            poll.set(JAVA_SHORT, 4, (short) 1);
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (!host.closing && System.nanoTime() < deadline && data.size() <= (32 << 20)) {
                int ready = host.libc.i("poll", poll, 1L, 200);
                if (ready == 0) continue;
                if (ready < 0) {
                    if (XDGCall.errno() == 4) continue;
                    break;
                }
                int n = (int) host.libc.l("read", fd, block, block.byteSize());
                if (n < 0) {
                    if (XDGCall.errno() == 4) continue;
                    break;
                }
                if (n == 0) return DataTransfer.builder().putBytes(type.equals(UTF8) ? DataTransfer.TEXT_PLAIN : type,
                        data.toByteArray()).build();
                data.writeBytes(block.asSlice(0, n).toArray(JAVA_BYTE));
            }
            return DataTransfer.empty();
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Publishes a source backed by the immutable transfer.
    @Override public void write(DataTransfer value) {
        local = value;
        if (device.address() == 0 || host.seat.serial == 0) {
            if (change != null) change.run();
            return;
        }
        var source = host.create(host.global("wl_data_device_manager"), 0, "wl_data_source");
        host.listen(source, (op, a) -> {
            if (op == 2) host.destroy(source, 1);
            if (op == 1) {
                String type = string(a, 0);
                int fd = number(a, 1);
                host.transfers.execute(() -> send(value, type, fd));
            }
        });
        for (String type : value.mimeTypes()) host.request(source, 0, type);
        if (value.hasMime(DataTransfer.TEXT_PLAIN)) host.request(source, 0, UTF8);
        host.request(device, 1, source, host.seat.serial);
        if (change != null) change.run();
    }

    /// Writes at most PIPE_BUF bytes per readiness check.
    private void send(DataTransfer value, String type, int fd) {
        try (var scratch = Arena.ofConfined()) {
            byte @Nullable [] bytes = value.getBytes(type.equals(UTF8) ? DataTransfer.TEXT_PLAIN : type);
            if (bytes == null || bytes.length == 0) return;
            var data = scratch.allocateFrom(JAVA_BYTE, bytes);
            var poll = scratch.allocate(8, 4);
            poll.set(JAVA_INT, 0, fd);
            poll.set(JAVA_SHORT, 4, (short) 4);
            long deadline = System.nanoTime() + 10_000_000_000L;
            for (long at = 0; !host.closing && at < bytes.length && System.nanoTime() < deadline;) {
                int ready = host.libc.i("poll", poll, 1L, 200);
                if (ready == 0) continue;
                if (ready < 0) {
                    if (XDGCall.errno() == 4) continue;
                    break;
                }
                long n = host.libc.l("write", fd, data.asSlice(at), Math.min(4096, bytes.length - at));
                if (n < 0 && XDGCall.errno() == 4) continue;
                if (n <= 0) break;
                at += n;
            }
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Existing selection callbacks require no additional protocol requests.
    private @Nullable Runnable change;
    /// Replaces the optional observer.
    @Override public void setChangeListener(@Nullable Runnable listener) { change = listener; }
}
