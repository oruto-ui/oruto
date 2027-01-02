package org.glavo.oruto.platform.xdg.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.storage.LocalStorageCapability;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// XDG {@link LocalStorageCapability} delegating interactive pickers to the XDG Document/FileChooser
/// portal (preserving portal-granted mount paths) and resolving {@link WellKnownFolder} via {@code user-dirs.dirs}.
@NotNullByDefault
public final class XDGStorage extends LocalStorageCapability {
    /// Creates an XDG storage capability backed by {@code dialogs}.
    public XDGStorage(FileDialogCapability dialogs) {
        super(dialogs, Thread::startVirtualThread, XDGStorage::resolveWellKnownFolder);
    }

    /// Resolves {@code folder} using {@code $XDG_CONFIG_HOME/user-dirs.dirs} with {@code user.home} fallback.
    private static @Nullable Path resolveWellKnownFolder(WellKnownFolder folder) {
        @Nullable String homeProp = System.getProperty("user.home");
        if (homeProp == null || homeProp.isBlank()) return null;
        Path home = Path.of(homeProp).toAbsolutePath().normalize();
        if (folder == WellKnownFolder.HOME) return home;
        @Nullable String configHome = System.getenv("XDG_CONFIG_HOME");
        Path userDirs = (configHome != null && !configHome.isBlank()
                ? Path.of(configHome)
                : home.resolve(".config")).resolve("user-dirs.dirs");
        if (Files.isRegularFile(userDirs)) {
            try {
                String content = Files.readString(userDirs, StandardCharsets.UTF_8);
                Map<WellKnownFolder, Path> parsed = XDGAsyncTransfer.parseUserDirs(content, home);
                @Nullable Path mapped = parsed.get(folder);
                if (mapped != null) return mapped;
            } catch (IOException | RuntimeException ignored) {
                // Fall back to standard user.home subfolder names.
            }
        }
        return LocalStorageCapability.defaultWellKnownPath(folder);
    }
}
