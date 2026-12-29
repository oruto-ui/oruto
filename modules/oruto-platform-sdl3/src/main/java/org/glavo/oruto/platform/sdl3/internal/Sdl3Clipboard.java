package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.glavo.oruto.spi.clipboard.*;
import org.jetbrains.annotations.Unmodifiable;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Multi-format clipboard with SDL-managed offer lifetimes.
@NotNullByDefault
final class Sdl3Clipboard implements ClipboardCapability, AutoCloseable {
    /// UTF-8 alias requested by desktop clipboard clients.
    private static final String UTF8 = "text/plain;charset=utf-8";
    /// Bytes retained until SDL releases ownership.
    @NotNullByDefault
    private record Offer(Arena arena, @Unmodifiable Map<String, MemorySegment> payloads) {}

    /// Main-thread dispatcher.
    private final Sdl3PlatformHost host;
    /// Library bindings.
    private final Sdl3Bindings sdl;
    /// Live offers indexed by opaque tokens.
    private final Map<Long, Offer> offers = new ConcurrentHashMap<>();
    /// Next offer token.
    private long sequence;
    /// Data request stub.
    private final MemorySegment data;
    /// Ownership release stub.
    private final MemorySegment cleanup;
    /// Clipboard change receiver.
    private @Nullable Runnable listener;

    /// Registers two stubs shared by all clipboard writes.
    Sdl3Clipboard(Sdl3PlatformHost host) {
        this.host = host;
        sdl = host.sdl;
        try {
            var lookup = MethodHandles.lookup();
            var provide = FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS);
            var release = FunctionDescriptor.ofVoid(ADDRESS);
            var request = lookup.findVirtual(Sdl3Clipboard.class, "provide", provide.toMethodType());
            var discard = lookup.findVirtual(Sdl3Clipboard.class, "release", release.toMethodType());
            var linker = Linker.nativeLinker();
            data = linker.upcallStub(request.bindTo(this), provide, host.callbacks);
            cleanup = linker.upcallStub(discard.bindTo(this), release, host.callbacks);
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    /// Supplies a borrowed slice and a native size_t.
    private MemorySegment provide(MemorySegment token, MemorySegment mime, MemorySegment size) {
        try {
            @Nullable Offer offer = offers.get(token.address());
            @Nullable MemorySegment bytes = offer == null ? null : offer.payloads.get(Sdl3Bindings.string(mime));
            long n = bytes == null ? 0 : bytes.byteSize();
            if (ADDRESS.byteSize() == 8) size.reinterpret(8).set(JAVA_LONG, 0, n);
            else size.reinterpret(4).set(JAVA_INT, 0, (int) n);
            return bytes == null ? NULL : bytes;
        } catch (Throwable ignored) {
            return NULL;
        }
    }

    /// Removes only the offer corresponding to this callback.
    private void release(MemorySegment token) {
        try {
            @Nullable Offer old = offers.remove(token.address());
            if (old != null) old.arena.close();
        } catch (Throwable ignored) {
            // Exceptions cannot cross the C callback boundary.
        }
    }

    /// Offers native bytes without eagerly sending them to the OS.
    @Override public void write(DataTransfer transfer) {
        host.checkOpen();
        if (transfer.mimeTypes().isEmpty()) {
            sdl.check(sdl.clearClipboardData());
            return;
        }
        var arena = Arena.ofShared();
        var token = MemorySegment.ofAddress(++sequence);
        try {
            var entries = new LinkedHashMap<String, MemorySegment>();
            for (String mime : transfer.mimeTypes()) {
                var bytes = Objects.requireNonNull(transfer.getBytes(mime));
                var buffer = arena.allocate(bytes.length + 1L);
                buffer.asSlice(0, bytes.length).copyFrom(MemorySegment.ofArray(bytes));
                entries.put(mime, buffer.asSlice(0, bytes.length));
            }
            if (entries.containsKey(DataTransfer.TEXT_PLAIN)) entries.put(UTF8, entries.get(DataTransfer.TEXT_PLAIN));
            else if (entries.containsKey(UTF8)) entries.put(DataTransfer.TEXT_PLAIN, entries.get(UTF8));
            var names = arena.allocate(ADDRESS, entries.size());
            int i = 0;
            for (var name : entries.keySet()) names.setAtIndex(ADDRESS, i++, arena.allocateFrom(name));
            offers.put(token.address(), new Offer(arena, Map.copyOf(entries)));
            sdl.check(sdl.setClipboardData(data, cleanup, token, names, entries.size()));
        } catch (Throwable failure) {
            offers.remove(token.address());
            if (arena.scope().isAlive()) arena.close();
            throw failure;
        }
    }

    /// Reads a native size_t without sign extension on ILP32.
    private static long count(MemorySegment value) {
        return ADDRESS.byteSize() == 8 ? value.get(JAVA_LONG, 0) : Integer.toUnsignedLong(value.get(JAVA_INT, 0));
    }

    /// Copies SDL-owned buffers before releasing them.
    private DataTransfer read() {
        var result = DataTransfer.builder();
        boolean plain = false;
        try (var arena = Arena.ofConfined()) {
            var length = arena.allocate(ADDRESS);
            var names = sdl.getClipboardMimeTypes(length);
            try {
                if (names.address() != 0) {
                    int n = Math.toIntExact(count(length));
                    var list = names.reinterpret(n * ADDRESS.byteSize());
                    for (int i = 0; i < n; i++) {
                        var name = list.getAtIndex(ADDRESS, i);
                        String mime = Sdl3Bindings.string(name);
                        if (mime.isBlank()) continue;
                        var bytes = sdl.getClipboardData(name, length);
                        if (bytes.address() == 0) continue;
                        try {
                            long size = count(length);
                            if (size < 0 || size > Integer.MAX_VALUE) continue;
                            byte[] copy = bytes.reinterpret(size).toArray(JAVA_BYTE);
                            result.putBytes(mime, copy);
                            if (mime.equalsIgnoreCase(UTF8) || mime.equalsIgnoreCase(DataTransfer.TEXT_PLAIN)) {
                                result.putBytes(DataTransfer.TEXT_PLAIN, copy);
                                plain = true;
                            }
                        } finally {
                            sdl.free(bytes);
                        }
                    }
                }
            } finally {
                sdl.free(names);
            }
            if (!plain) {
                var fallback = sdl.getClipboardText();
                try {
                    String text = Sdl3Bindings.string(fallback);
                    if (!text.isEmpty()) result.putText(text);
                } finally {
                    sdl.free(fallback);
                }
            }
        }
        return result.build();
    }

    /// Marshals clipboard reads to the event thread.
    @Override public CompletableFuture<DataTransfer> readAsync() { return host.submit(this::read); }

    /// Recognizes both plain-text names.
    @Override public boolean hasFormat(String mime) {
        host.checkOpen();
        try (var a = Arena.ofConfined()) {
            if (sdl.hasClipboardData(a.allocateFrom(mime))) return true;
            if (mime.equalsIgnoreCase(UTF8)) return sdl.hasClipboardData(a.allocateFrom(DataTransfer.TEXT_PLAIN));
            return mime.equalsIgnoreCase(DataTransfer.TEXT_PLAIN) && sdl.hasClipboardData(a.allocateFrom(UTF8));
        }
    }

    /// Replaces the change receiver.
    @Override public void setChangeListener(@Nullable Runnable listener) { this.listener = listener; }

    /// Delivers a native update.
    void changed() { if (listener != null) listener.run(); }

    /// Clears only offers still owned by this host.
    @Override public void close() {
        if (!offers.isEmpty()) sdl.clearClipboardData();
    }

    /// Frees any offers that survived SDL_Quit.
    void dispose() { offers.keySet().forEach(id -> release(MemorySegment.ofAddress(id))); }
}
