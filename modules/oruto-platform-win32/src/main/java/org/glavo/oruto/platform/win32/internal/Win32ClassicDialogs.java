package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static org.glavo.oruto.platform.win32.internal.Win32Abi.*;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Explorer-style common dialogs for systems without the Common Item Dialog.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Win32ClassicDialogs {
    /// Capacity in UTF-16 code units, including all selected names.
    private static final int CAPACITY = 65_536;

    /// Static dialog helpers only.
    private Win32ClassicDialogs() {}

    /// Encodes description and pattern pairs with a final empty entry.
    public static String filters(@Unmodifiable List<FileFilter> filters) {
        var text = new StringBuilder();
        for (var filter : filters) {
            text.append(filter.description()).append('\0').append("*.")
                    .append(String.join(";*.", filter.extensions())).append('\0');
        }
        return text.append("All Files\0*.*\0\0").toString();
    }

    /// Decodes one absolute path or a directory followed by relative file names.
    public static @Unmodifiable List<Path> parse(String buffer, boolean multiple) {
        int end = buffer.indexOf(0);
        if (end <= 0) return List.of();
        var first = Path.of(buffer.substring(0, end));
        int start = end + 1;
        if (!multiple || start == buffer.length() || buffer.charAt(start) == 0) return List.of(first);
        var paths = new ArrayList<Path>();
        while ((end = buffer.indexOf(0, start)) > start) {
            paths.add(first.resolve(buffer.substring(start, end)));
            start = end + 1;
        }
        return end == start ? List.copyOf(paths) : List.of();
    }

    /// Runs on the same initialized STA as the modern dialogs.
    static @Unmodifiable List<Path> show(MemorySegment owner, FileDialogRequest request, Arena arena) {
        if (request.mode() == FileDialogMode.SELECT_DIRECTORY) return folder(owner, request, arena);
        boolean save = request.mode() == FileDialogMode.SAVE_FILE;
        boolean multiple = request.mode() == FileDialogMode.OPEN_MULTIPLE;
        var call = save ? GetSaveFileNameW : GetOpenFileNameW;
        if (!call.available()) throw new UnsupportedOperationException(call.name());
        var layout = CURRENT.openFile;
        var spec = arena.allocate(layout);
        spec.set(JAVA_INT, 0, (int) layout.byteSize());
        spec.set(ADDRESS, offset(layout, "hwndOwner"), owner);
        spec.set(ADDRESS, offset(layout, "lpstrTitle"), arena.allocateFrom(request.title(), UTF_16LE));
        if (request.initialDirectory() != null) {
            var path = request.initialDirectory().toAbsolutePath().toString();
            spec.set(ADDRESS, offset(layout, "lpstrInitialDir"), arena.allocateFrom(path, UTF_16LE));
        }
        byte @Unmodifiable [] bytes = filters(request.filters()).getBytes(UTF_16LE);
        var filter = arena.allocate(bytes.length, 2);
        filter.copyFrom(MemorySegment.ofArray(bytes));
        spec.set(ADDRESS, offset(layout, "lpstrFilter"), filter);
        spec.set(JAVA_INT, offset(layout, "nFilterIndex"), 1);
        if (!request.filters().isEmpty()) {
            var extension = request.filters().getFirst().extensions().getFirst();
            spec.set(ADDRESS, offset(layout, "lpstrDefExt"), arena.allocateFrom(extension, UTF_16LE));
        }
        var file = arena.allocate(CAPACITY * 2L, 2);
        if (request.defaultFileName() != null) file.setString(0, request.defaultFileName(), UTF_16LE);
        spec.set(ADDRESS, offset(layout, "lpstrFile"), file);
        spec.set(JAVA_INT, offset(layout, "nMaxFile"), CAPACITY);
        int flags = 0x80000 | 0x8 | 0x800; // EXPLORER | NOCHANGEDIR | PATHMUSTEXIST
        flags |= save ? 2 : 0x1000; // OVERWRITEPROMPT or FILEMUSTEXIST
        if (multiple) flags |= 0x200;
        spec.set(JAVA_INT, offset(layout, "Flags"), flags);
        if (call.number(spec) == 0) {
            int error = CommDlgExtendedError.available() ? CommDlgExtendedError.number() : 0;
            if (error != 0) throw new IllegalStateException(call.name() + " failed with code " + error);
            return List.of();
        }
        // A single result may leave part of the initial file name after its terminator.
        int firstLength = file.getString(0, UTF_16LE).length();
        int fileOffset = Short.toUnsignedInt(spec.get(JAVA_SHORT, offset(layout, "nFileOffset")));
        return parse(new String(file.toArray(JAVA_BYTE), UTF_16LE), multiple && fileOffset > firstLength);
    }

    /// Releases the shell item even if its path cannot be converted.
    private static @Unmodifiable List<Path> folder(MemorySegment owner, FileDialogRequest request, Arena arena) {
        if (!SHBrowseForFolderW.available() || !SHGetPathFromIDListW.available())
            throw new UnsupportedOperationException("Folder browser unavailable");
        var layout = CURRENT.browse;
        var spec = arena.allocate(layout);
        var path = arena.allocate(260 * 2, 2);
        spec.set(ADDRESS, offset(layout, "hwndOwner"), owner);
        spec.set(ADDRESS, offset(layout, "pszDisplayName"), path);
        spec.set(ADDRESS, offset(layout, "lpszTitle"), arena.allocateFrom(request.title(), UTF_16LE));
        spec.set(JAVA_INT, offset(layout, "ulFlags"), 0x41); // RETURNONLYFSDIRS | NEWDIALOGSTYLE
        var item = SHBrowseForFolderW.pointer(spec);
        if (item.address() == 0) return List.of();
        try {
            SHGetPathFromIDListW.check(item, path);
            return List.of(Path.of(path.getString(0, UTF_16LE)));
        } finally {
            CoTaskMemFree.invoke(item);
        }
    }
}
