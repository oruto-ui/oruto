package org.glavo.oruto.platform.macos.internal;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.AsyncDataTransferItem;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.storage.LocalStorageCapability;
import org.glavo.oruto.spi.storage.StorageItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java UTI-to-MIME mapping and lazy multi-item pasteboard transfer builder for macOS.
@NotNullByDefault
public final class MacOSPasteboardMapper {
    /// UTI for UTF-8 plain text.
    public static final String UTI_UTF8_TEXT = "public.utf8-plain-text";
    /// UTI for HTML fragments.
    public static final String UTI_HTML = "public.html";
    /// UTI for PNG image data.
    public static final String UTI_PNG = "public.png";
    /// UTI for file URL references.
    public static final String UTI_FILE_URL = "public.file-url";

    /// Prefix identifying Base64-encoded macOS security-scoped bookmark tokens.
    public static final String BOOKMARK_PREFIX = "oruto-macos-bookmark-v1:";
    /// `NSURLBookmarkCreationWithSecurityScope` option flag.
    public static final long BOOKMARK_CREATION_SECURITY_SCOPE = 1L << 11;
    /// `NSURLBookmarkResolutionWithSecurityScope` option flag.
    public static final long BOOKMARK_RESOLUTION_SECURITY_SCOPE = 1L << 10;

    /// Static helper only.
    private MacOSPasteboardMapper() {}

    /// Maps an Apple UTI string to a standard Oruto MIME type, or passes through custom MIME-like strings.
    public static @Nullable String utiToMime(String uti) {
        return switch (uti) {
            case UTI_UTF8_TEXT, "NSStringPboardType" -> DataTransfer.TEXT_PLAIN;
            case UTI_HTML, "NSHTMLPboardType" -> DataTransfer.TEXT_HTML;
            case UTI_PNG, "NSPasteboardTypePNG" -> DataTransfer.IMAGE_PNG;
            case UTI_FILE_URL, "NSFilenamesPboardType" -> DataTransfer.TEXT_URI_LIST;
            default -> uti.contains("/") ? uti : null;
        };
    }

    /// Maps an Oruto MIME type back to the preferred Apple UTI string.
    public static String mimeToUTI(String mime) {
        return switch (mime) {
            case DataTransfer.TEXT_PLAIN -> UTI_UTF8_TEXT;
            case DataTransfer.TEXT_HTML -> UTI_HTML;
            case DataTransfer.IMAGE_PNG -> UTI_PNG;
            case DataTransfer.TEXT_URI_LIST -> UTI_FILE_URL;
            default -> mime;
        };
    }

    /// Builds a lazy multi-item {@link AsyncDataTransfer} from per-item UTI lists without invoking {@code reader}.
    public static AsyncDataTransfer buildLazyTransfer(
            @Unmodifiable List<@Unmodifiable List<String>> itemUTIs,
            BiFunction<Integer, String, CompletableFuture<byte @Nullable []>> reader,
            @Nullable Runnable onClose
    ) {
        var items = new ArrayList<AsyncDataTransferItem>(itemUTIs.size());
        for (int index = 0; index < itemUTIs.size(); index++) {
            final int itemIndex = index;
            var mimeToUti = new LinkedHashMap<String, String>();
            for (String uti : itemUTIs.get(index)) {
                @Nullable String mime = utiToMime(uti);
                if (mime != null) {
                    mimeToUti.putIfAbsent(mime, uti);
                }
            }
            if (mimeToUti.isEmpty()) continue;
            @Unmodifiable Map<String, String> immutableMap = Collections.unmodifiableMap(mimeToUti);
            @Unmodifiable Set<String> mimes = immutableMap.keySet();
            items.add(new AsyncDataTransferItem() {
                @Override
                public @Unmodifiable Set<String> mimeTypes() {
                    return mimes;
                }

                @Override
                public CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType) {
                    @Nullable String uti = immutableMap.get(mimeType);
                    if (uti == null) return CompletableFuture.completedFuture(null);
                    return reader.apply(itemIndex, uti);
                }

                @Override
                public CompletableFuture<@Nullable StorageItem> tryAsStorageItemAsync() {
                    if (!mimes.contains(DataTransfer.TEXT_URI_LIST)) {
                        return CompletableFuture.completedFuture(null);
                    }
                    return readBytesAsync(DataTransfer.TEXT_URI_LIST).thenApply(bytes -> {
                        if (bytes == null) return null;
                        String raw = new String(bytes, StandardCharsets.UTF_8).strip();
                        if (!raw.startsWith("file:")) return null;
                        try {
                            Path path = Path.of(URI.create(raw.lines().findFirst().orElse(raw)));
                            return Files.isDirectory(path)
                                    ? LocalStorageCapability.folderOf(path)
                                    : LocalStorageCapability.fileOf(path);
                        } catch (IllegalArgumentException ignored) {
                            return null;
                        }
                    });
                }
            });
        }
        return AsyncDataTransfer.ofItems(items, onClose);
    }

    /// Encodes raw bookmark bytes as a versioned opaque token string.
    public static String encodeBookmark(byte[] bookmarkData) {
        return BOOKMARK_PREFIX + java.util.Base64.getEncoder().encodeToString(bookmarkData);
    }

    /// Decodes a versioned macOS bookmark token, returning {@code null} for foreign or malformed tokens.
    public static byte @Nullable [] decodeBookmark(String token) {
        if (!token.startsWith(BOOKMARK_PREFIX)) return null;
        try {
            return java.util.Base64.getDecoder().decode(token.substring(BOOKMARK_PREFIX.length()));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
