package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static org.glavo.oruto.spi.clipboard.DataTransfer.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.util.Objects.requireNonNull;

/// The message-only window owns promises until replacement or destruction.
@NotNullByDefault
public final class Win32Clipboard implements ClipboardCapability {
    /// Platform-thread dispatcher.
    private final Win32EventLoop loop;
    /// Owner HWND.
    private final MemorySegment mailbox;
    /// Unrendered promises by registered format.
    private final Map<Integer, String> delayed = new HashMap<>();
    /// Exact payload lengths for owned custom data, excluding allocator padding.
    private final Map<Integer, Integer> lengths = new HashMap<>();
    /// Snapshot retained only while promises are outstanding.
    private DataTransfer snapshot = DataTransfer.empty();
    /// Reads still waiting for the message pump.
    private final Set<CompletableFuture<DataTransfer>> pending = new HashSet<>();
    /// Rejects access through stale capability references.
    private boolean closed;

    /// Associates this service with the host mailbox.
    Win32Clipboard(Win32EventLoop loop, MemorySegment mailbox) {
        this.loop = loop;
        this.mailbox = mailbox;
    }

    /// Binds an isolated, noninteractive window station in a disposable process before any HWND exists.
    public static void isolateProcess() {
        try (var arena = Arena.ofConfined()) {
            // Use a unique name with CWF_CREATE_ONLY so we never collide with or join an existing station.
            var name = "Oruto-" + ProcessHandle.current().pid() + "-" + System.nanoTime();
            var station = CreateWindowStationW.handle(arena.allocateFrom(name, UTF_16LE), 1, 0x02000000, NULL);
            SetProcessWindowStation.check(station);
            var desktop = CreateDesktopW.handle(arena.allocateFrom("Oruto", UTF_16LE), NULL, NULL, 0, 0x02000000, NULL);
            SetThreadDesktop.check(desktop);
        }
    }

    /// Platform ownership is required for synchronous operations.
    private void check() {
        loop.checkOwner();
        if (closed) throw new IllegalStateException("Closed clipboard");
    }

    /// Native format names for interoperable snapshots.
    private static int format(String mime) {
        if (mime.equals(TEXT_PLAIN)) return 13;
        String name = switch (mime) {
            case TEXT_HTML -> "HTML Format";
            case IMAGE_PNG -> "PNG";
            default -> mime;
        };
        try (var arena = Arena.ofConfined()) {
            int id = RegisterClipboardFormatW.number(arena.allocateFrom(name, UTF_16LE));
            if (id == 0) throw new IllegalArgumentException("Invalid clipboard format");
            return id;
        }
    }

    /// Recognizes only byte-oriented registered formats and Unicode text.
    private static @Nullable String mime(int format, MemorySegment name) {
        if (format == 13) return TEXT_PLAIN;
        if (format < 0xC000) return null;
        int chars = GetClipboardFormatNameW.number(format, name, 256);
        if (chars <= 0) return null;
        String value = new String(name.asSlice(0, chars * 2L).toArray(java.lang.foreign.ValueLayout.JAVA_BYTE), UTF_16LE);
        if (value.equalsIgnoreCase("PNG")) return IMAGE_PNG;
        if (value.equalsIgnoreCase("HTML Format")) return TEXT_HTML;
        return value.contains("/") ? value : null;
    }

    /// Does not force materialization.
    @Override
    public boolean hasFormat(String mimeType) {
        check();
        return IsClipboardFormatAvailable.number(format(mimeType)) != 0 || IMAGE_PNG.equals(mimeType)
                && (IsClipboardFormatAvailable.number(17) != 0 || IsClipboardFormatAvailable.number(8) != 0);
    }

    /// Acquires the clipboard lock with brief retries to tolerate transient cross-process contention.
    private void openClipboard() {
        openWithRetry(() -> OpenClipboard.number(mailbox) != 0);
    }

    /// Bounded backoff for short locks held by clipboard monitors.
    public static void openWithRetry(BooleanSupplier open) {
        for (int delay = 2; !open.getAsBoolean(); delay *= 2) {
            if (delay > 128) throw new IllegalStateException("OpenClipboard failed");
            try {
                Thread.sleep(delay);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while opening the clipboard", interrupted);
            }
        }
    }

    /// Registers lazy formats without evaluating their suppliers.
    @Override
    public void write(DataTransfer data) {
        check();
        var formats = new HashMap<Integer, String>();
        for (String mime : data.mimeTypes()) formats.put(format(mime), mime);
        if (data.hasMime(IMAGE_PNG)) formats.put(17, IMAGE_PNG);
        openClipboard();
        try {
            EmptyClipboard.check();
            reset();
            snapshot = data;
            formats.forEach((id, mime) -> {
                if (data.isLazy(mime)) {
                    SetClipboardData.pointer(id, NULL);
                    if (IsClipboardFormatAvailable.number(id) == 0) throw new IllegalStateException("Delayed format failed");
                    delayed.put(id, mime);
                } else {
                    publish(id, mime);
                }
            });
        } finally {
            if (delayed.isEmpty()) snapshot = DataTransfer.empty();
            CloseClipboard.check();
        }
    }

    /// Transfers ownership of unlocked memory only after a successful publication.
    @SuppressWarnings("restricted")
    private void publish(int id, String mime) {
        byte[] bytes = switch (mime) {
            case TEXT_PLAIN -> (requireNonNull(snapshot.getText()) + '\0').getBytes(UTF_16LE);
            case TEXT_HTML -> CFHTMLCodec.encode(requireNonNull(snapshot.getHTML()));
            default -> requireNonNull(snapshot.getBytes(mime));
        };
        if (id == 17) bytes = CFDIBCodec.encodeDIBV5FromPNG(bytes);
        var handle = GlobalAlloc.handle(0x42, Math.max(1L, bytes.length));
        boolean transferred = false;
        try {
            var destination = GlobalLock.handle(handle);
            try {
                destination.reinterpret(bytes.length).copyFrom(MemorySegment.ofArray(bytes));
            } finally {
                GlobalUnlock.number(handle);
            }
            SetClipboardData.handle(id, handle);
            transferred = true;
            lengths.put(id, bytes.length);
        } finally {
            if (!transferred) GlobalFree.pointer(handle);
        }
    }

    /// Posts reads so native delayed rendering occurs on the owning message thread.
    @Override
    public synchronized CompletableFuture<DataTransfer> readAsync() {
        var future = new CompletableFuture<DataTransfer>();
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("Closed clipboard"));
        pending.add(future);
        try {
            loop.post(() -> {
                synchronized (this) {
                    pending.remove(future);
                }
                try {
                    if (!future.isCancelled()) future.complete(read());
                } catch (Throwable failure) {
                    future.completeExceptionally(failure);
                }
            });
        } catch (RuntimeException failure) {
            pending.remove(future);
            future.completeExceptionally(failure);
        }
        return future;
    }

    /// Copies native data before releasing the clipboard lock.
    private DataTransfer read() {
        check();
        openClipboard();
        try (var arena = Arena.ofConfined()) {
            var builder = DataTransfer.builder();
            boolean png = false;
            var name = arena.allocate(512, 2);
            for (int id = EnumClipboardFormats.number(0); id != 0; id = EnumClipboardFormats.number(id)) {
                @Nullable String mime = mime(id, name);
                if (mime == null) continue;
                var handle = GetClipboardData.pointer(id);
                if (handle.address() == 0) continue;
                byte[] bytes = copy(handle, id);
                png |= IMAGE_PNG.equals(mime);
                switch (mime) {
                    case TEXT_PLAIN -> {
                        int end = 0;
                        while (end + 1 < bytes.length && (bytes[end] != 0 || bytes[end + 1] != 0)) end += 2;
                        builder.putText(new String(bytes, 0, end, UTF_16LE));
                    }
                    case TEXT_HTML -> {
                        try {
                            builder.putHTML(CFHTMLCodec.decode(bytes));
                        } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {
                            // Ignore malformed HTML Format headers from external clipboard owners.
                        }
                    }
                    default -> builder.putBytes(mime, bytes);
                }
            }
            if (!png) {
                byte @Nullable [] encoded = bitmapPNG();
                if (encoded != null) builder.putBytes(IMAGE_PNG, encoded);
            }
            return builder.build();
        } finally {
            CloseClipboard.check();
        }
    }

    /// Reads just the native bitmap representation, even when registered PNG is available.
    public byte @Nullable [] readBitmapPNG() {
        check();
        openClipboard();
        try { return bitmapPNG(); }
        finally { CloseClipboard.check(); }
    }

    /// Prefers explicit V5 alpha masks to a legacy DIB.
    private byte @Nullable [] bitmapPNG() {
        for (int id : new int[]{17, 8}) {
            var bitmap = GetClipboardData.pointer(id);
            if (bitmap.address() == 0) continue;
            byte @Nullable [] encoded = CFDIBCodec.decodeDIBToPNG(copy(bitmap, id));
            if (encoded != null) return encoded;
        }
        return null;
    }

    /// Locks only for the duration of a bounded copy.
    @SuppressWarnings("restricted")
    private byte[] copy(MemorySegment handle, int id) {
        if (GetClipboardOwner.pointer().address() != mailbox.address()) reset();
        int size = Math.toIntExact(GlobalSize.result(handle));
        int length = Math.min(size, lengths.getOrDefault(id, size));
        if (length == 0) return new byte[0];
        var pointer = GlobalLock.handle(handle);
        try {
            return pointer.reinterpret(length).toArray(java.lang.foreign.ValueLayout.JAVA_BYTE);
        } finally {
            GlobalUnlock.number(handle);
        }
    }

    /// WM_RENDERFORMAT arrives with the clipboard already open by the reader.
    boolean dispatch(int message, long wParam, long lParam) {
        switch (message) {
            case 0x030d -> { // WM_CHANGECBCHAIN
                if (wParam != 0 && nextViewer.address() == wParam) nextViewer = MemorySegment.ofAddress(lParam);
                else forward(message, wParam, lParam);
            }
            case 0x0308, 0x031d -> {
                if (message == 0x0308) forward(message, wParam, lParam);
                try {
                    if (changeListener != null) changeListener.run();
                } catch (Throwable failure) {
                    loop.report(failure);
                }
            }
            case 0x0305 -> {
                if (GetClipboardOwner.pointer().address() == mailbox.address()) render((int) wParam);
            }
            case 0x0306 -> {
                if (!delayed.isEmpty() && OpenClipboard.number(mailbox) != 0) {
                    try {
                        if (GetClipboardOwner.pointer().address() == mailbox.address()) {
                            for (int id : Set.copyOf(delayed.keySet())) render(id);
                        }
                    } finally {
                        CloseClipboard.check();
                    }
                }
            }
            case 0x0307 -> reset();
            default -> { return false; }
        }
        return true;
    }

    /// A failing producer must not prevent other formats from completing.
    private void render(int id) {
        @Nullable String mime = delayed.get(id);
        if (mime == null) return;
        try {
            publish(id, mime);
            delayed.remove(id);
            if (delayed.isEmpty()) snapshot = DataTransfer.empty();
        } catch (Throwable failure) {
            loop.report(failure);
        }
    }

    /// Drops outstanding suppliers on ownership loss.
    private void reset() {
        snapshot = DataTransfer.empty();
        lengths.clear();
        delayed.clear();
    }

    /// Completes queued reads even if the pump shut down before executing them.
    synchronized void close() {
        closed = true;
        reset();
        for (var future : pending) future.completeExceptionally(new IllegalStateException("Closed clipboard"));
        pending.clear();
    }

    /// Delivers a clipboard notification through the native mailbox without changing any data.
    public void notifyChange() {
        check();
        SendMessageW.result(mailbox, 0x031d, 0L, 0L);
    }

    /// Next legacy viewer, or NULL for the final viewer and modern listeners.
    private MemorySegment nextViewer = NULL;

    /// Passes legacy notifications down the chain before invoking application code.
    private void forward(int message, long wParam, long lParam) {
        if (nextViewer.address() != 0 && nextViewer.address() != mailbox.address())
            SendMessageW.result(nextViewer, message, wParam, lParam);
    }

    /// Active mailbox subscription.
    private @Nullable Runnable changeListener;
    /// Registers only across null-to-live transitions.
    @Override public void setChangeListener(@Nullable Runnable listener) {
        check();
        if ((changeListener == null) != (listener == null)) {
            if (AddClipboardFormatListener.available() && RemoveClipboardFormatListener.available()) {
                if (listener == null) RemoveClipboardFormatListener.check(mailbox);
                else AddClipboardFormatListener.check(mailbox);
            } else if (listener != null) {
                nextViewer = SetClipboardViewer.pointer(mailbox);
            } else {
                ChangeClipboardChain.number(mailbox, nextViewer);
                nextViewer = NULL;
            }
        }
        changeListener = listener;
    }
}
