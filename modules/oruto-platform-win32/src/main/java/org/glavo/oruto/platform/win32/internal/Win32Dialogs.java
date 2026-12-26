package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.dialog.*;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static org.glavo.oruto.platform.win32.internal.DialogMethod.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Shell file dialogs run each modal loop on its own platform thread.
@NotNullByDefault
record Win32Dialogs(Win32EventLoop loop) implements FileDialogCapability {
    /// Captures only the validated native owner handle for the STA.
    @Override
    public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(@Nullable WindowSurface owner,
                                                                     FileDialogRequest request) {
        Objects.requireNonNull(request);
        loop.requireOpen();
        long handle = 0;
        if (owner != null) {
            if (!(owner instanceof Win32WindowSurface window) || window.loop != loop) {
                throw new IllegalArgumentException("Foreign dialog owner");
            }
            window.requireLive();
            handle = window.parentNativeHandle();
        }
        var hwnd = MemorySegment.ofAddress(handle);
        var future = new CompletableFuture<@Unmodifiable List<Path>>();
        Thread.ofPlatform().daemon().name("Oruto shell dialog").start(() -> {
            try (var arena = Arena.ofConfined()) {
                check(CoInitializeEx.number(NULL, 6));
                @Unmodifiable List<Path> paths;
                try {
                    paths = show(hwnd, request, arena);
                } finally {
                    CoUninitialize.invoke();
                }
                future.complete(paths);
            } catch (Throwable failure) {
                future.completeExceptionally(failure);
            }
        });
        return future;
    }

    /// Encodes a COM GUID with little-endian integer fields and an ordered byte tail.
    private static MemorySegment guid(Arena arena, String text) {
        var id = UUID.fromString(text);
        var result = arena.allocate(16, 8);
        long high = id.getMostSignificantBits();
        result.set(JAVA_INT, 0, (int) (high >>> 32));
        result.set(JAVA_SHORT, 4, (short) (high >>> 16));
        result.set(JAVA_SHORT, 6, (short) high);
        result.set(JAVA_LONG, 8, Long.reverseBytes(id.getLeastSignificantBits()));
        return result;
    }

    /// Returns selected filesystem items, or an empty list after cancellation.
    private static @Unmodifiable List<Path> show(MemorySegment owner, FileDialogRequest request, Arena arena)
            throws Throwable {
        if (!SHCreateItemFromParsingName.available()) return Win32ClassicDialogs.show(owner, request, arena);
        boolean save = request.mode() == FileDialogMode.SAVE_FILE;
        var cls = guid(arena, save ? "c0b4e2f3-ba21-4773-8dba-335ec946eb8b" : "dc1c5a9c-e88a-4dde-a5a1-60f82a20aef7");
        var iid = guid(arena, save ? "84bccd23-5fde-4cdb-aea4-af64b83d78ab" : "d57c7288-d4ad-4768-be02-9d969532d960");
        var out = arena.allocate(ADDRESS);
        int result = CoCreateInstance.number(cls, NULL, 1, iid, out);
        if (result == 0x80040154) return Win32ClassicDialogs.show(owner, request, arena); // REGDB_E_CLASSNOTREG
        check(result);
        var dialog = out.get(ADDRESS, 0);
        try {
            configure(dialog, request, arena);
            if (SHOW.call(dialog, owner) == 0x800704C7) return List.of();
            if (request.mode() != FileDialogMode.OPEN_MULTIPLE) {
                GET_RESULT.call(dialog, out);
                return List.of(path(out.get(ADDRESS, 0), arena));
            }
            GET_RESULTS.call(dialog, out);
            var items = out.get(ADDRESS, 0);
            try {
                var count = arena.allocate(JAVA_INT);
                GET_COUNT.call(items, count);
                var paths = new ArrayList<Path>();
                for (int index = 0; index < count.get(JAVA_INT, 0); index++) {
                    GET_ITEM.call(items, index, out);
                    paths.add(path(out.get(ADDRESS, 0), arena));
                }
                return List.copyOf(paths);
            } finally {
                RELEASE.call(items);
            }
        } finally {
            RELEASE.call(dialog);
        }
    }

    /// Restricts results to filesystem paths while preserving shell defaults.
    private static void configure(MemorySegment dialog, FileDialogRequest request, Arena arena) throws Throwable {
        var options = arena.allocate(JAVA_INT);
        GET_OPTIONS.call(dialog, options);
        int flags = options.get(JAVA_INT, 0) | 0x40 | 8; // FOS_FORCEFILESYSTEM | FOS_NOCHANGEDIR
        if (request.mode() == FileDialogMode.OPEN_MULTIPLE) flags |= 0x200;
        if (request.mode() == FileDialogMode.SELECT_DIRECTORY) flags |= 0x20;
        SET_OPTIONS.call(dialog, flags);
        SET_TITLE.call(dialog, arena.allocateFrom(request.title(), UTF_16LE));
        if (request.defaultFileName() != null) {
            SET_NAME.call(dialog, arena.allocateFrom(request.defaultFileName(), UTF_16LE));
        }
        if (request.initialDirectory() != null) {
            var out = arena.allocate(ADDRESS);
            var name = arena.allocateFrom(request.initialDirectory().toAbsolutePath().toString(), UTF_16LE);
            check(SHCreateItemFromParsingName.number(name, NULL, guid(arena, "43826d1e-e718-42ee-bc55-a1e261c37bfe"), out));
            var folder = out.get(ADDRESS, 0);
            try {
                SET_FOLDER.call(dialog, folder);
            } finally {
                RELEASE.call(folder);
            }
        }
        var filters = request.filters();
        if (!filters.isEmpty() && request.mode() != FileDialogMode.SELECT_DIRECTORY) {
            var types = arena.allocate(Win32Abi.CURRENT.filter, filters.size());
            long offset = 0;
            for (var filter : filters) {
                types.set(ADDRESS, offset, arena.allocateFrom(filter.description(), UTF_16LE));
                var pattern = "*." + String.join(";*.", filter.extensions());
                types.set(ADDRESS, offset + ADDRESS.byteSize(), arena.allocateFrom(pattern, UTF_16LE));
                offset += Win32Abi.CURRENT.filter.byteSize();
            }
            SET_TYPES.call(dialog, filters.size(), types);
            var firstExtensions = filters.getFirst().extensions();
            if (!firstExtensions.isEmpty()) {
                SET_EXTENSION.call(dialog, arena.allocateFrom(firstExtensions.getFirst(), UTF_16LE));
            }
        }
    }

    /// Consumes a shell item and frees the returned SIGDN_FILESYSPATH string.
    @SuppressWarnings("restricted")
    private static Path path(MemorySegment item, Arena arena) throws Throwable {
        try {
            var out = arena.allocate(ADDRESS);
            DISPLAY_NAME.call(item, 0x80058000, out);
            var text = out.get(ADDRESS, 0);
            try {
                return Path.of(text.reinterpret(65536).getString(0, UTF_16LE));
            } finally {
                CoTaskMemFree.invoke(text);
            }
        } finally {
            RELEASE.call(item);
        }
    }
}
