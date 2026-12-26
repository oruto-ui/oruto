package org.glavo.oruto.spi.clipboard;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Immutable MIME snapshot. Text formats use UTF-8 without a terminator.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DataTransfer {
    /// Plain Unicode text.
    public static final String TEXT_PLAIN = "text/plain";
    /// HTML fragment without native clipboard headers.
    public static final String TEXT_HTML = "text/html";
    /// URI list.
    public static final String TEXT_URI_LIST = "text/uri-list";
    /// Encoded PNG bytes.
    public static final String IMAGE_PNG = "image/png";
    /// Shared empty snapshot.
    private static final DataTransfer EMPTY = new DataTransfer(Map.of());
    /// Copy-time entries shared by snapshots of an unchanged builder.
    private final @Unmodifiable Map<String, Entry> entries;

    /// Freezes the set of formats.
    private DataTransfer(Map<String, Entry> entries) {
        this.entries = Map.copyOf(entries);
    }

    /// A snapshot without any formats.
    public static DataTransfer empty() {
        return EMPTY;
    }

    /// A plain-text snapshot.
    public static DataTransfer ofText(String text) {
        return builder().putText(text).build();
    }

    /// Starts collecting available formats.
    public static Builder builder() {
        return new Builder();
    }

    /// Formats available without evaluating providers.
    public @Unmodifiable Set<String> mimeTypes() {
        return entries.keySet();
    }

    /// Tests format presence without materializing it.
    public boolean hasMime(String mime) {
        return entries.containsKey(mime);
    }

    /// Whether a platform can defer requesting this format.
    public boolean isLazy(String mime) {
        @Nullable Entry entry = entries.get(mime);
        return entry != null && entry.pending();
    }

    /// Plain text, if available.
    public @Nullable String getText() {
        return decode(TEXT_PLAIN);
    }

    /// HTML fragment, if available.
    public @Nullable String getHtml() {
        return decode(TEXT_HTML);
    }

    /// Decodes one optional text format without allocating a defensive byte copy.
    private @Nullable String decode(String mime) {
        @Nullable Entry entry = entries.get(mime);
        return entry == null ? null : entry.decodeUtf8();
    }

    /// A caller-owned copy, evaluating a delayed entry on its first read.
    public byte @Nullable [] getBytes(String mime) {
        @Nullable Entry entry = entries.get(mime);
        return entry == null ? null : entry.copy();
    }

    /// Materializes each format independently and releases its producer after use.
    @NotNullByDefault
    private static final class Entry {
        /// Delayed producer until first successful read.
        private @Nullable Supplier<byte[]> supplier;
        /// Private frozen data.
        private byte @Nullable @Unmodifiable [] bytes;

        /// Accepts either bytes or a delayed producer.
        Entry(byte @Nullable [] bytes, @Nullable Supplier<byte[]> supplier) {
            this.bytes = bytes;
            this.supplier = supplier;
        }

        /// True while the value is unresolved.
        synchronized boolean pending() {
            return supplier != null;
        }

        /// Decodes the stored payload as UTF-8 without exposing or cloning the backing array.
        synchronized String decodeUtf8() {
            if (supplier != null) {
                bytes = supplier.get().clone();
                supplier = null;
            }
            return new String(Objects.requireNonNull(bytes), UTF_8);
        }

        /// Retains neither caller-owned arrays nor mutable views.
        synchronized byte[] copy() {
            if (supplier != null) {
                byte[] fresh = supplier.get().clone();
                bytes = fresh;
                supplier = null;
                return fresh.clone();
            }
            return Objects.requireNonNull(bytes).clone();
        }
    }

    /// Replacing a format leaves previous snapshots unchanged.
    @NotNullByDefault
    public static final class Builder {
        /// Entries by MIME type.
        private final Map<String, Entry> entries = new LinkedHashMap<>();

        /// Created through the snapshot factory.
        private Builder() {}

        /// Adds plain text.
        public Builder putText(String text) {
            entries.put(TEXT_PLAIN, new Entry(text.getBytes(UTF_8), null));
            return this;
        }

        /// Adds an HTML fragment.
        public Builder putHtml(String html) {
            entries.put(TEXT_HTML, new Entry(html.getBytes(UTF_8), null));
            return this;
        }

        /// Copies the bytes immediately.
        public Builder putBytes(String mime, byte[] bytes) {
            entries.put(valid(mime), new Entry(bytes.clone(), null));
            return this;
        }

        /// Registers a provider capturing immutable copy-time state.
        public Builder putLazy(String mime, Supplier<byte[]> provider) {
            entries.put(valid(mime), new Entry(null, Objects.requireNonNull(provider)));
            return this;
        }

        /// Rejects invalid native format names.
        private static String valid(String mime) {
            if (mime.isBlank() || mime.indexOf('\0') >= 0) throw new IllegalArgumentException("Invalid MIME type");
            return mime;
        }

        /// Builds a reusable snapshot.
        public DataTransfer build() {
            return new DataTransfer(entries);
        }
    }
}
