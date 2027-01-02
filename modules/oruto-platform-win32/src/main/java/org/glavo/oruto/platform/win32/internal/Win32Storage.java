package org.glavo.oruto.platform.win32.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.Optional;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.storage.LocalStorageCapability;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.glavo.oruto.win32.abi.Win32GUID;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static org.glavo.oruto.platform.win32.internal.Call.CoTaskMemFree;
import static org.glavo.oruto.platform.win32.internal.Call.SHGetFolderPathW;
import static org.glavo.oruto.platform.win32.internal.Call.SHGetKnownFolderPath;

/// Win32 {@link LocalStorageCapability} delegating pickers to {@link Win32Dialogs} and resolving
/// well-known folders via {@code SHGetKnownFolderPath} (with {@code SHGetFolderPathW} fallback on XP).
@NotNullByDefault
public final class Win32Storage extends LocalStorageCapability {
    /// Creates a Win32 storage capability backed by {@code dialogs}.
    public Win32Storage(FileDialogCapability dialogs) {
        super(dialogs, Thread::startVirtualThread, Win32Storage::resolveWellKnownFolder);
    }

    /// Returns the Vista+ {@code KNOWNFOLDERID} GUID string for {@code folder}, or {@code null} for {@code HOME}.
    public static @Nullable String knownFolderGUID(WellKnownFolder folder) {
        return switch (folder) {
            case DESKTOP -> "B4BFCC3A-DB2C-424C-B029-7FE99A87C641";
            case DOCUMENTS -> "FDD39AD0-238F-46AF-ADB4-6C85480369C7";
            case DOWNLOADS -> "374DE290-123F-4565-9164-39C4925E467B";
            case PICTURES -> "33E28130-4E1E-4676-835A-98395C3BC3BB";
            case MUSIC -> "4BD8D571-6D19-48D3-BE97-422220080E43";
            case VIDEOS -> "18989B1D-99B5-455B-841C-AB7C74E4DDFC";
            case HOME -> "5E6C858F-0E22-4760-9AFE-EA3317B67173";
        };
    }

    /// Returns the legacy Windows XP {@code CSIDL} constant for {@code folder}, or {@code -1} if unmapped.
    public static int legacyCSIDL(WellKnownFolder folder) {
        return switch (folder) {
            case DESKTOP -> 0x0010;    // CSIDL_DESKTOPDIRECTORY
            case DOCUMENTS -> 0x0005;  // CSIDL_PERSONAL
            case PICTURES -> 0x0027;   // CSIDL_MYPICTURES
            case MUSIC -> 0x000D;      // CSIDL_MYMUSIC
            case VIDEOS -> 0x000E;     // CSIDL_MYVIDEO
            case HOME -> 0x0028;       // CSIDL_PROFILE
            case DOWNLOADS -> -1;
        };
    }

    /// Resolves {@code folder} via Shell APIs, falling back to {@code user.home} defaults.
    @SuppressWarnings("restricted")
    private static @Nullable Path resolveWellKnownFolder(WellKnownFolder folder) {
        @Nullable String guid = knownFolderGUID(folder);
        if (guid != null && SHGetKnownFolderPath.available()) {
            try (var arena = Arena.ofConfined()) {
                var id = Win32GUID.encode(arena, guid);
                var out = arena.allocate(ADDRESS);
                int hr = SHGetKnownFolderPath.number(id, 0, NULL, out);
                if (hr == 0) {
                    var text = out.get(ADDRESS, 0);
                    if (text.address() != 0) {
                        try {
                            return Path.of(text.reinterpret(65536).getString(0, UTF_16LE));
                        } finally {
                            CoTaskMemFree.invoke(text);
                        }
                    }
                }
            } catch (RuntimeException | LinkageError ignored) {
                // Fall through to legacy Shell API or user.home default.
            }
        }
        int csidl = legacyCSIDL(folder);
        if (csidl >= 0 && SHGetFolderPathW.available()) {
            try (var arena = Arena.ofConfined()) {
                var buffer = arena.allocate(260 * 2L, 2);
                int hr = SHGetFolderPathW.number(NULL, csidl, NULL, 0, buffer);
                if (hr == 0) {
                    String path = buffer.getString(0, UTF_16LE);
                    if (!path.isBlank()) {
                        return Path.of(path);
                    }
                }
            } catch (RuntimeException | LinkageError ignored) {
                // Fall through to default resolution.
            }
        }
        return Optional.ofNullable(LocalStorageCapability.defaultWellKnownPath(folder)).orElse(null);
    }
}
