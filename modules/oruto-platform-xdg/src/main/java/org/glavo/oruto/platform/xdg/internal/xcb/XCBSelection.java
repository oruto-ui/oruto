package org.glavo.oruto.platform.xdg.internal.xcb;

import org.glavo.oruto.spi.clipboard.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;

/// Hidden selection window. Reads complete on SelectionNotify without a nested event loop.
@NotNullByDefault
final class XCBSelection implements ClipboardCapability {
    /// Routes XDND selection results to the destination window.
    private final XCBHost host;
    /// Native request stream.
    private final XCBBindings api;
    /// Input-only selection owner.
    private final int window;
    /// Standard selection and conversion atoms.
    private final int clipboard, utf8, targets, property, incr;
    /// Target of a pending ICCCM incremental conversion.
    private int incremental;
    /// Bounded transfer accumulator, released with the final chunk.
    private @Nullable java.io.ByteArrayOutputStream chunks;
    /// Native target atoms in conversion order.
    private final Map<Integer,String> formats = new LinkedHashMap<>();
    /// Remaining targets in the current read.
    private final ArrayDeque<Integer> remaining = new ArrayDeque<>();
    /// Bytes received so far.
    private DataTransfer.Builder received = DataTransfer.builder();
    /// Current local snapshot.
    private DataTransfer data = DataTransfer.empty();
    /// Coalesced pending read.
    private @Nullable CompletableFuture<DataTransfer> pending;
    /// Pending TARGETS-only enumeration request for lazy {@link #readItemsAsync()}.
    private @Nullable CompletableFuture<AsyncDataTransfer> pendingTargets;
    /// Pending single-format lazy read requested via {@link AsyncDataTransferItem#readBytesAsync(String)}.
    private @Nullable CompletableFuture<byte @Nullable []> pendingSingle;
    /// Target atom for {@link #pendingSingle}.
    private int pendingSingleAtom;
    /// Monotonic read token used to ignore stale clipboard timeouts.
    private long readGeneration;
    /// Maximum wait for an unresponsive remote X11 selection owner.
    private static final long READ_TIMEOUT_NANOS = 10_000_000_000L;

    /// Owns a private requestor even before the first top level is created.
    XCBSelection(XCBHost host) {
        this.host = host;
        api = host.api;
        window = api.id();
        api.request("create_window", 0, window, api.root, 0, 0, 1, 1, 0, 2, 0, 1 << 11,
                api.arena.allocateFrom(JAVA_INT,1 << 22));
        incr = api.atom("INCR");
        clipboard = api.atom("CLIPBOARD");
        utf8 = api.atom("UTF8_STRING");
        targets = api.atom("TARGETS");
        formats.put(utf8,DataTransfer.TEXT_PLAIN);
        formats.put(api.atom("text/plain;charset=utf-8"),DataTransfer.TEXT_PLAIN);
        formats.put(api.atom(DataTransfer.TEXT_HTML),DataTransfer.TEXT_HTML);
        formats.put(api.atom(DataTransfer.IMAGE_PNG),DataTransfer.IMAGE_PNG);
        property = api.atom("_ORUTO_CLIPBOARD");
    }

    /// Claims ownership with CurrentTime.
    @Override public void write(DataTransfer snapshot) {
        data = snapshot;
        api.request("set_selection_owner", window, clipboard, 0);
        api.request("flush");
        if (change != null) change.run();
    }

    /// Queries the selection owner without transferring text.
    private int owner() {
        var r = api.reply("get_selection_owner", api.request("get_selection_owner", clipboard));
        try { return r.get(JAVA_INT, 8); }
        finally { api.free(r); }
    }

    /// Remote owners are queried asynchronously during a read.
    @Override public boolean hasFormat(String mime) {
        int current = owner();
        return current == window ? data.hasMime(mime) : current != 0 && formats.containsValue(mime);
    }

    /// Coalesces requests until the next selection notification or timeout.
    @Override public CompletableFuture<DataTransfer> readAsync() {
        if (pending != null) return pending.copy();
        if (owner() == window) return CompletableFuture.completedFuture(data);
        var read = new CompletableFuture<DataTransfer>();
        pending = read;
        long gen = ++readGeneration;
        received = DataTransfer.builder();
        remaining.clear();
        remaining.add(targets);
        host.loop.schedule(System.nanoTime() + READ_TIMEOUT_NANOS, () -> {
            if (gen != readGeneration || pending != read) return;
            pending = null;
            chunks = null;
            remaining.clear();
            read.complete(DataTransfer.empty());
        });
        requestNext();
        return read.copy();
    }

    /// Queries advertised {@code TARGETS} without converting any payload until {@code readBytesAsync(mime)} is called.
    @Override public CompletableFuture<AsyncDataTransfer> readItemsAsync() {
        if (owner() == window) return CompletableFuture.completedFuture(AsyncDataTransfer.fromSnapshot(data));
        if (pending != null || pendingSingle != null) {
            return CompletableFuture.completedFuture(AsyncDataTransfer.empty());
        }
        if (pendingTargets != null) return pendingTargets.copy();
        var read = new CompletableFuture<AsyncDataTransfer>();
        pendingTargets = read;
        long gen = ++readGeneration;
        host.loop.schedule(System.nanoTime() + READ_TIMEOUT_NANOS, () -> {
            if (gen != readGeneration || pendingTargets != read) return;
            pendingTargets = null;
            read.complete(AsyncDataTransfer.empty());
        });
        api.request("convert_selection", window, clipboard, targets, property, 0);
        api.request("flush");
        return read.copy();
    }

    /// Converts a single advertised target atom lazily, honoring ICCCM {@code INCR} and cancellation.
    private CompletableFuture<byte @Nullable []> readSingleTargetAsync(int targetAtom) {
        if (owner() == window) {
            @Nullable String mime = formats.get(targetAtom);
            return CompletableFuture.completedFuture(mime == null ? null : data.getBytes(mime));
        }
        if (pending != null || pendingTargets != null || pendingSingle != null) {
            return CompletableFuture.completedFuture(null);
        }
        var future = new CompletableFuture<byte @Nullable []>();
        pendingSingle = future;
        pendingSingleAtom = targetAtom;
        long gen = ++readGeneration;
        host.loop.schedule(System.nanoTime() + READ_TIMEOUT_NANOS, () -> {
            if (gen != readGeneration || pendingSingle != future) return;
            pendingSingle = null;
            pendingSingleAtom = 0;
            chunks = null;
            future.complete(null);
        });
        api.request("convert_selection", window, clipboard, targetAtom, property, 0);
        api.request("flush");
        return future;
    }

    /// Builds a lazy {@link AsyncDataTransfer} from enumerated target atoms without fetching payloads.
    private AsyncDataTransfer buildLazyFromAtoms(Map<String, Integer> mimeToAtom) {
        return org.glavo.oruto.platform.xdg.internal.XDGAsyncTransfer.buildLazyTransfer(
                mimeToAtom.keySet(),
                mime -> {
                    @Nullable Integer atom = mimeToAtom.get(mime);
                    return atom == null ? CompletableFuture.completedFuture(null) : readSingleTargetAsync(atom);
                },
                null);
    }

    /// Serializes conversions through the private requestor property.
    private void requestNext() {
        api.request("convert_selection",window,clipboard,remaining.removeFirst(),property,0);
        api.request("flush");
    }

    /// Serves advertised MIME representations, declining unsupported formats and oversized requests.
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
                    var atoms = formats.entrySet().stream().filter(e -> data.hasMime(e.getValue()))
                            .mapToInt(Map.Entry::getKey).toArray();
                    var values = a.allocateFrom(JAVA_INT,java.util.stream.IntStream.concat(
                            java.util.stream.IntStream.of(targets),Arrays.stream(atoms)).toArray());
                    api.request("change_property", 0, dest, prop, 4, 32, values.byteSize() / 4, values);
                } else if (formats.containsKey(target)) {
                    byte @Nullable [] bytes = data.getBytes(formats.get(target));
                    if (bytes == null || bytes.length > 16 << 20) return;
                    if (bytes.length <= api.maxBytes) api.bytes(dest, prop, target, bytes);
                    else {
                        var source = a.allocateFrom(JAVA_BYTE,bytes);
                        for (int start=0; start<bytes.length; start+=api.maxBytes) {
                            int n = Math.min(api.maxBytes,bytes.length-start);
                            api.request("change_property",start == 0 ? 0 : 2,dest,prop,target,8,n,source.asSlice(start,n));
                        }
                    }
                } else return;
                notice.set(JAVA_INT, 20, prop);
            } finally { api.request("send_event", 0, dest, 0, notice); }
        }
    }

    /// Processes selection requests, transfers and ownership changes.
    void event(int type, MemorySegment e) {
        if (type == 29) {
            if (e.get(JAVA_INT, 12) == clipboard) {
                data = DataTransfer.empty();
                // With XFIXES the same transition also generates SelectionNotify.
                if (change != null && firstEvent == 0) change.run();
            }
        } else if (type == 30) {
            if (e.get(JAVA_INT, 8) == window && e.get(JAVA_INT, 16) == clipboard) serve(e);
        } else {
            int dest = e.get(JAVA_INT, 8), prop = e.get(JAVA_INT, 20);
            if (dest == window && e.get(JAVA_INT, 12) == clipboard && pendingTargets != null) {
                var read = java.util.Objects.requireNonNull(pendingTargets);
                pendingTargets = null;
                try {
                    var mimeToAtom = new LinkedHashMap<String, Integer>();
                    if (e.get(JAVA_INT, 16) == targets && prop == property) {
                        var atoms = java.nio.ByteBuffer.wrap(api.property(window, property, 4, true))
                                .order(java.nio.ByteOrder.nativeOrder());
                        while (atoms.remaining() >= 4) {
                            int atom = atoms.getInt();
                            @Nullable String mime = formats.get(atom);
                            if (mime != null) mimeToAtom.putIfAbsent(mime, atom);
                        }
                    } else {
                        mimeToAtom.put(DataTransfer.TEXT_PLAIN, utf8);
                    }
                    read.complete(buildLazyFromAtoms(mimeToAtom));
                } catch (RuntimeException failure) {
                    read.completeExceptionally(failure);
                }
            } else if (dest == window && e.get(JAVA_INT, 12) == clipboard && pendingSingle != null) {
                var read = java.util.Objects.requireNonNull(pendingSingle);
                if (read.isCancelled()) {
                    pendingSingle = null;
                    pendingSingleAtom = 0;
                    chunks = null;
                    return;
                }
                try {
                    int target = e.get(JAVA_INT, 16);
                    if (prop == property && target == pendingSingleAtom) {
                        var payload = api.property(window, property, target, true);
                        if (payload.length == 0 && api.property(window, property, incr, true).length >= 4) {
                            incremental = target;
                            chunks = new java.io.ByteArrayOutputStream();
                            api.request("flush");
                            return;
                        }
                        pendingSingle = null;
                        pendingSingleAtom = 0;
                        read.complete(payload);
                    } else {
                        pendingSingle = null;
                        pendingSingleAtom = 0;
                        read.complete(null);
                    }
                } catch (RuntimeException failure) {
                    pendingSingle = null;
                    pendingSingleAtom = 0;
                    read.completeExceptionally(failure);
                }
            } else if (dest == window && e.get(JAVA_INT, 12) == clipboard && pending != null) {
                var read = java.util.Objects.requireNonNull(pending);
                try {
                    int target = e.get(JAVA_INT,16);
                    if (target == targets) {
                        if (prop == property) {
                            var atoms = java.nio.ByteBuffer.wrap(api.property(window,property,4,true))
                                    .order(java.nio.ByteOrder.nativeOrder());
                            var seen = new HashSet<String>();
                            while (atoms.remaining() >= 4) {
                                int atom = atoms.getInt();
                                if (formats.containsKey(atom) && seen.add(formats.get(atom))) remaining.add(atom);
                            }
                        } else remaining.add(utf8);
                    } else if (prop == property && formats.containsKey(target)) {
                        var payload = api.property(window,property,target,true);
                        if (payload.length == 0 && api.property(window,property,incr,true).length >= 4) {
                            incremental = target;
                            chunks = new java.io.ByteArrayOutputStream();
                            api.request("flush");
                            return;
                        }
                        received.putBytes(formats.get(target),payload);
                    }
                    if (!remaining.isEmpty()) { requestNext(); return; }
                    pending = null;
                    read.complete(received.build());
                } catch (RuntimeException failure) {
                    pending = null;
                    read.completeExceptionally(failure);
                }
            } else if (e.get(JAVA_INT, 12) == api.atom("XdndSelection")) {
                @Nullable var target = host.windows.get(dest);
                if (target != null) target.xdnd.finish(prop);
            }
        }
    }

    /// Deleting each INCR property acknowledges the chunk to the external owner.
    void propertyChanged(MemorySegment event) {
        if (chunks == null || event.get(JAVA_INT,4) != window
                || event.get(JAVA_INT,8) != property || event.get(JAVA_BYTE,16) != 0) return;
        if (pendingSingle != null) {
            var read = java.util.Objects.requireNonNull(pendingSingle);
            if (read.isCancelled()) {
                pendingSingle = null;
                pendingSingleAtom = 0;
                chunks = null;
                return;
            }
            try {
                var bytes = api.property(window, property, incremental, true);
                if (chunks.size() + bytes.length > 32 << 20) throw new IllegalStateException("Clipboard payload too large");
                if (bytes.length != 0) {
                    chunks.writeBytes(bytes);
                    return;
                }
                byte[] done = chunks.toByteArray();
                chunks = null;
                pendingSingle = null;
                pendingSingleAtom = 0;
                read.complete(done);
            } catch (RuntimeException failure) {
                pendingSingle = null;
                pendingSingleAtom = 0;
                chunks = null;
                read.completeExceptionally(failure);
            }
            return;
        }
        if (pending == null) return;
        var read = java.util.Objects.requireNonNull(pending);
        try {
            var bytes = api.property(window,property,incremental,true);
            if (chunks.size()+bytes.length > 32 << 20) throw new IllegalStateException("Clipboard image too large");
            if (bytes.length != 0) {
                chunks.writeBytes(bytes);
                return;
            }
            received.putBytes(formats.get(incremental),chunks.toByteArray());
            chunks = null;
            if (!remaining.isEmpty()) { requestNext(); return; }
            pending = null;
            read.complete(received.build());
        } catch (RuntimeException failure) {
            pending = null;
            chunks = null;
            read.completeExceptionally(failure);
        }
    }

    /// Releases pending readers on disconnect.
    void close() {
        setChangeListener(null);
        if (pending != null) pending.complete(DataTransfer.empty());
        if (pendingTargets != null) pendingTargets.complete(AsyncDataTransfer.empty());
        if (pendingSingle != null) pendingSingle.complete(null);
        pending = null;
        pendingTargets = null;
        pendingSingle = null;
        chunks = null;
    }

    /// Optional platform callback.
    private @Nullable Runnable change;
    /// XCB extension descriptor, retained by the connection arena.
    private MemorySegment fixes = MemorySegment.NULL;
    /// Event base, or zero on servers without XFIXES.
    private int firstEvent;

    /// Probe only on first use. QueryVersion replies are discarded by libxcb.
    @Override @SuppressWarnings("restricted")
    public void setChangeListener(@Nullable Runnable next) {
        if ((change == null) != (next == null)) {
            if (next != null && fixes.address() == 0) {
                fixes = api.arena.allocate(16, 8);
                fixes.set(ADDRESS, 0, api.arena.allocateFrom("XFIXES"));
                var ext = api.x.p("xcb_get_extension_data", api.connection, fixes);
                if (ext.address() != 0 && ext.reinterpret(32).get(JAVA_BYTE, 8) != 0) {
                    firstEvent = Byte.toUnsignedInt(ext.reinterpret(32).get(JAVA_BYTE, 10));
                    requestFixes(0, 5, 0);
                }
            }
            if (firstEvent != 0) {
                requestFixes(2, window, clipboard, next == null ? 0 : 1);
                api.request("flush");
            }
        }
        change = next;
    }

    /// Encodes QueryVersion and SelectSelectionInput with libxcb's reserved iovec prefix.
    private void requestFixes(int opcode, int... words) {
        try (var arena = Arena.ofConfined()) {
            var bytes = arena.allocate(4L + words.length * 4L, 4);
            for (int i = 0; i < words.length; i++) bytes.setAtIndex(JAVA_INT, i + 1, words[i]);
            var request = arena.allocate(24, 8);
            request.set(JAVA_LONG, 0, 1);
            request.set(ADDRESS, 8, fixes);
            request.set(JAVA_BYTE, 16, (byte) opcode);
            request.set(JAVA_BYTE, 17, (byte) (opcode == 0 ? 0 : 1));
            var iov = arena.allocate(48, 8).asSlice(32);
            iov.set(ADDRESS, 0, bytes);
            iov.set(JAVA_LONG, 8, bytes.byteSize());
            api.request("send_request", opcode == 0 ? 4 : 0, iov, request);
        }
    }

    /// Ignore the echo of our local write and unrelated selections.
    boolean notification(int type, MemorySegment event) {
        if (firstEvent == 0 || type != firstEvent) return false;
        if (change != null && event.get(JAVA_INT, 4) == window && event.get(JAVA_INT, 12) == clipboard
                && event.get(JAVA_INT, 8) != window) change.run();
        return true;
    }
}
