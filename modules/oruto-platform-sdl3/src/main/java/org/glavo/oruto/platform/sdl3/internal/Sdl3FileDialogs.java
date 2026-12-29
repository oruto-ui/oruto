package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandles;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.spi.dialog.*;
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

/// Nonblocking native dialogs. SDL can invoke the callback on a worker thread.
@NotNullByDefault
public final class Sdl3FileDialogs implements FileDialogCapability, AutoCloseable {
    /// One request keeps its strings reachable even if its host closes.
    @NotNullByDefault
    private record Request(Arena arena, MemorySegment stub, CompletableFuture<@Unmodifiable List<Path>> future) {}

    /// A platform worker may still execute SDL code after the host has quit.
    private static final Map<String, SymbolLookup> WORKER_LIBRARIES = new ConcurrentHashMap<>();
    /// Process-unique tokens for callbacks that outlive a host.
    private static final AtomicLong IDS = new AtomicLong();
    /// Tracks native arguments until SDL returns them.
    private static final Map<Long, Request> REQUESTS = new ConcurrentHashMap<>();
    /// Futures awaiting delivery on this host.
    private final Map<CompletableFuture<@Unmodifiable List<Path>>, CompletableFuture<@Unmodifiable List<Path>>> pending =
            new ConcurrentHashMap<>();
    /// Shared across this host's requests and retained by the native request map.
    private final MemorySegment stub = callback();
    /// Video thread owner.
    private final Sdl3PlatformHost host;

    /// Creates the host-side completion queue.
    Sdl3FileDialogs(Sdl3PlatformHost host) { this.host = host; }

    /// Uses an automatic arena because SDL may call back after host shutdown.
    private static MemorySegment callback() {
        var type = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_INT);
        try {
            var target = MethodHandles.lookup().findStatic(Sdl3FileDialogs.class, "receive", type.toMethodType());
            return Linker.nativeLinker().upcallStub(target, type, Arena.ofAuto());
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    /// Copies the transient, null-terminated list before returning to SDL.
    private static void receive(MemorySegment token, MemorySegment list, int filter) {
        try {
            @Nullable Request request = REQUESTS.remove(token.address());
            if (request == null) return;
            @Unmodifiable List<Path> result;
            try (var arena = request.arena) {
                result = copyPaths(list);
            } catch (Throwable invalid) {
                result = List.of();
            }
            try {
                request.future.complete(result);
            } finally {
                java.lang.ref.Reference.reachabilityFence(request.stub);
            }
        } catch (Throwable ignored) {
            // No Java exception may unwind across SDL's worker stack.
        }
    }

    /// Copies a borrowed null-terminated array of UTF-8 path pointers.
    public static @Unmodifiable List<Path> copyPaths(MemorySegment list) {
        if (list.address() == 0) return List.of();
        var result = new ArrayList<Path>();
        var files = list.reinterpret(Integer.MAX_VALUE);
        for (int i = 0; ; i++) {
            var path = files.getAtIndex(ADDRESS, i);
            if (path.address() == 0) return List.copyOf(result);
            result.add(Path.of(Sdl3Bindings.string(path)));
        }
    }

    /// Normalizes suffixes for SDL_DialogFileFilter.
    public static String pattern(@Unmodifiable List<String> extensions) {
        var parts = new LinkedHashSet<String>();
        for (String extension : extensions) {
            String suffix = extension.strip().replaceFirst("^\\.+", "");
            if (suffix.equals("*")) return "*";
            if (!suffix.isEmpty()) parts.add(suffix);
        }
        return parts.isEmpty() ? "*" : String.join(";", parts);
    }

    /// Routes native completion through the video thread, including synchronous SDL errors.
    @Override public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(
            @Nullable WindowSurface owner, FileDialogRequest request) {
        host.checkOpen();
        var window = NULL;
        if (owner instanceof Sdl3WindowSurface parent && parent.host == host) {
            parent.checkOpen();
            window = parent.window;
        }
        WORKER_LIBRARIES.computeIfAbsent(host.sdl.libraryName, name -> SymbolLookup.libraryLookup(name, Arena.ofAuto()));
        var result = new CompletableFuture<@Unmodifiable List<Path>>();

        var arena = Arena.ofShared();
        var token = MemorySegment.ofAddress(IDS.incrementAndGet());
        var copied = new CompletableFuture<@Unmodifiable List<Path>>();
        pending.put(result, copied);
        copied.thenAccept(paths -> host.loop.post(() -> {
            if (pending.remove(result) != null) result.complete(paths);
        }));
        REQUESTS.put(token.address(), new Request(arena, stub, copied));
        try {
            int count = request.filters().size();
            var filters = count == 0 ? NULL : arena.allocate(Sdl3Layouts.NATIVE.dialogFileFilter, count);
            for (int i = 0; i < count; i++) {
                var f = request.filters().get(i);
                filters.setAtIndex(ADDRESS, 2L * i, arena.allocateFrom(f.description()));
                filters.setAtIndex(ADDRESS, 2L * i + 1, arena.allocateFrom(pattern(f.extensions())));
            }
            @Nullable Path path = request.initialDirectory();
            if (request.defaultFileName() != null) {
                path = path == null ? Path.of(request.defaultFileName()) : path.resolve(request.defaultFileName());
            }
            var location = path == null ? NULL : arena.allocateFrom(path.toString());
            switch (request.mode()) {
                case OPEN_FILE, OPEN_MULTIPLE -> host.sdl.showOpenFileDialog(stub, token, window,
                        filters, count, location, request.mode() == FileDialogMode.OPEN_MULTIPLE);
                case SAVE_FILE -> host.sdl.showSaveFileDialog(stub, token, window, filters, count, location);
                case SELECT_DIRECTORY -> host.sdl.showOpenFolderDialog(stub, token, window, location, false);
            }
        } catch (Throwable failure) {
            if (REQUESTS.remove(token.address()) != null) arena.close();
            pending.remove(result);
            result.completeExceptionally(failure);
        }
        return result;
    }

    /// SDL has no cancellation API. Resolve callers now but retain borrowed arguments until the callback.
    @Override public void close() {
        pending.forEach((future, copied) -> {
            copied.cancel(false);
            future.complete(List.of());
        });
        pending.clear();
    }
}
