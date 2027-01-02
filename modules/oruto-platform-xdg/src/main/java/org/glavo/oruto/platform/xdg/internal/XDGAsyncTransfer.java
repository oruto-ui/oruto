package org.glavo.oruto.platform.xdg.internal;

import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.AsyncDataTransferItem;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java helpers for lazy XDG clipboard/DnD MIME mapping and {@code user-dirs.dirs} parsing.
@NotNullByDefault
public final class XDGAsyncTransfer {
    /// Wayland and X11 UTF-8 plain text alias.
    public static final String UTF8_ALIAS = "text/plain;charset=utf-8";

    /// Static helper only.
    private XDGAsyncTransfer() {}

    /// Normalizes common Wayland/X11 MIME aliases to canonical Oruto MIME names.
    public static String normalizeMime(String rawMime) {
        return UTF8_ALIAS.equals(rawMime) ? DataTransfer.TEXT_PLAIN : rawMime;
    }

    /// Builds a lazy single-item {@link AsyncDataTransfer} from advertised raw MIME names without
    /// calling {@code reader} until a caller requests a specific MIME format.
    public static AsyncDataTransfer buildLazyTransfer(
            Set<String> offeredRawMimes,
            Function<String, CompletableFuture<byte @Nullable []>> reader,
            @Nullable Runnable onClose
    ) {
        if (offeredRawMimes.isEmpty()) {
            return AsyncDataTransfer.ofItems(java.util.List.of(), onClose);
        }
        var mimeToRaw = new LinkedHashMap<String, String>();
        for (String raw : offeredRawMimes) {
            if (raw.isBlank() || raw.indexOf('\0') >= 0) continue;
            String canonical = normalizeMime(raw);
            // Prefer exact canonical MIME name if both canonical and alias are offered.
            if (raw.equals(canonical) || !mimeToRaw.containsKey(canonical)) {
                mimeToRaw.put(canonical, raw);
            }
        }
        if (mimeToRaw.isEmpty()) {
            return AsyncDataTransfer.ofItems(java.util.List.of(), onClose);
        }
        @Unmodifiable Map<String, String> immutableMap = Collections.unmodifiableMap(mimeToRaw);
        @Unmodifiable Set<String> mimes = immutableMap.keySet();
        var item = new AsyncDataTransferItem() {
            @Override
            public @Unmodifiable Set<String> mimeTypes() {
                return mimes;
            }

            @Override
            public CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType) {
                @Nullable String raw = immutableMap.get(mimeType);
                if (raw == null) {
                    return CompletableFuture.completedFuture(null);
                }
                return reader.apply(raw);
            }
        };
        return AsyncDataTransfer.ofItems(java.util.List.of(item), onClose);
    }

    /// Parses freedesktop {@code user-dirs.dirs} content into {@link WellKnownFolder} paths.
    public static @Unmodifiable Map<WellKnownFolder, Path> parseUserDirs(String content, Path home) {
        var result = new EnumMap<WellKnownFolder, Path>(WellKnownFolder.class);
        result.put(WellKnownFolder.HOME, home);
        for (String line : content.lines().toList()) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int eq = trimmed.indexOf('=');
            if (eq <= 0) continue;
            String key = trimmed.substring(0, eq).strip();
            String value = trimmed.substring(eq + 1).strip();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            if (value.startsWith("$HOME/")) {
                value = home.resolve(value.substring("$HOME/".length())).toString();
            } else if (value.equals("$HOME")) {
                value = home.toString();
            }
            @Nullable WellKnownFolder folder = switch (key) {
                case "XDG_DESKTOP_DIR" -> WellKnownFolder.DESKTOP;
                case "XDG_DOCUMENTS_DIR" -> WellKnownFolder.DOCUMENTS;
                case "XDG_DOWNLOAD_DIR" -> WellKnownFolder.DOWNLOADS;
                case "XDG_PICTURES_DIR" -> WellKnownFolder.PICTURES;
                case "XDG_MUSIC_DIR" -> WellKnownFolder.MUSIC;
                case "XDG_VIDEOS_DIR" -> WellKnownFolder.VIDEOS;
                default -> null;
            };
            if (folder != null && !value.isBlank()) {
                result.put(folder, Path.of(value).normalize());
            }
        }
        return Collections.unmodifiableMap(result);
    }
}
