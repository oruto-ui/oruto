package org.glavo.oruto.spi.clipboard;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Multi-item, lazily readable clipboard or drag-and-drop data transfer.
///
/// Closing an instance deterministically releases any underlying native clipboard or drag offer handles.
@NotNullByDefault
public interface AsyncDataTransfer extends AutoCloseable {
    /// Returns the items carried by this transfer in presentation order.
    @Unmodifiable List<AsyncDataTransferItem> items();

    /// Returns the union of advertised MIME types across all items without triggering payload reads.
    default @Unmodifiable Set<String> mimeTypes() {
        var all = new LinkedHashSet<String>();
        for (var item : items()) {
            all.addAll(item.mimeTypes());
        }
        return Collections.unmodifiableSet(all);
    }

    /// Tests whether any item advertises {@code mimeType} without triggering payload reads.
    default boolean hasMime(String mimeType) {
        for (var item : items()) {
            if (item.hasMime(mimeType)) return true;
        }
        return false;
    }

    /// Reads UTF-8 plain text from the first item advertising {@link DataTransfer#TEXT_PLAIN}.
    default CompletableFuture<@Nullable String> readTextAsync() {
        for (var item : items()) {
            if (item.hasMime(DataTransfer.TEXT_PLAIN)) {
                return item.readTextAsync();
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    /// Reads UTF-8 HTML from the first item advertising {@link DataTransfer#TEXT_HTML}.
    default CompletableFuture<@Nullable String> readHTMLAsync() {
        for (var item : items()) {
            if (item.hasMime(DataTransfer.TEXT_HTML)) {
                return item.readHTMLAsync();
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    /// Reads bytes from the first item advertising {@code mimeType}.
    default CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType) {
        for (var item : items()) {
            if (item.hasMime(mimeType)) {
                return item.readBytesAsync(mimeType);
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    /// Releases any native clipboard or drag-and-drop handles held by this transfer.
    @Override
    default void close() {}

    /// Returns an immutable empty transfer with no items.
    static AsyncDataTransfer empty() {
        return EmptyAsyncDataTransfer.INSTANCE;
    }

    /// Wraps an existing {@link DataTransfer} snapshot without eagerly evaluating lazy entries.
    static AsyncDataTransfer fromSnapshot(DataTransfer snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.mimeTypes().isEmpty()) {
            return empty();
        }
        return ofItems(List.of(new SnapshotItem(snapshot)), null);
    }

    /// Constructs a transfer backed by {@code items} and an optional idempotent close hook.
    static AsyncDataTransfer ofItems(@Unmodifiable List<? extends AsyncDataTransferItem> items,
                                     @Nullable Runnable onClose) {
        Objects.requireNonNull(items, "items");
        @Unmodifiable List<AsyncDataTransferItem> copy = List.copyOf(items);
        if (copy.isEmpty() && onClose == null) {
            return empty();
        }
        return new DefaultAsyncDataTransfer(copy, onClose);
    }

    /// Shared empty transfer singleton.
    @NotNullByDefault
    final class EmptyAsyncDataTransfer implements AsyncDataTransfer {
        /// Singleton empty instance.
        static final EmptyAsyncDataTransfer INSTANCE = new EmptyAsyncDataTransfer();

        /// Private singleton constructor.
        private EmptyAsyncDataTransfer() {}

        @Override
        public @Unmodifiable List<AsyncDataTransferItem> items() {
            return List.of();
        }

        @Override
        public @Unmodifiable Set<String> mimeTypes() {
            return Set.of();
        }
    }

    /// Default immutable list-backed transfer with idempotent close handling.
    @NotNullByDefault
    final class DefaultAsyncDataTransfer implements AsyncDataTransfer {
        /// Immutable item list.
        private final @Unmodifiable List<AsyncDataTransferItem> items;
        /// Union of MIME types computed eagerly from metadata only.
        private final @Unmodifiable Set<String> mimeTypes;
        /// Optional release hook executed at most once.
        private final @Nullable Runnable onClose;
        /// Ensures {@link #onClose} runs at most once even under concurrent closes.
        private final AtomicBoolean closed = new AtomicBoolean();

        /// Creates a transfer over {@code items} and {@code onClose}.
        DefaultAsyncDataTransfer(@Unmodifiable List<AsyncDataTransferItem> items, @Nullable Runnable onClose) {
            this.items = items;
            var union = new LinkedHashSet<String>();
            for (var item : items) {
                union.addAll(item.mimeTypes());
            }
            this.mimeTypes = Collections.unmodifiableSet(union);
            this.onClose = onClose;
        }

        @Override
        public @Unmodifiable List<AsyncDataTransferItem> items() {
            return items;
        }

        @Override
        public @Unmodifiable Set<String> mimeTypes() {
            return mimeTypes;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true) && onClose != null) {
                onClose.run();
            }
        }
    }

    /// Single-item wrapper over a {@link DataTransfer} snapshot preserving laziness.
    @NotNullByDefault
    final class SnapshotItem implements AsyncDataTransferItem {
        /// Backing snapshot whose entries are resolved only when requested.
        private final DataTransfer snapshot;

        /// Wraps {@code snapshot}.
        SnapshotItem(DataTransfer snapshot) {
            this.snapshot = snapshot;
        }

        @Override
        public @Unmodifiable Set<String> mimeTypes() {
            return snapshot.mimeTypes();
        }

        @Override
        public boolean hasMime(String mimeType) {
            return snapshot.hasMime(mimeType);
        }

        @Override
        public CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType) {
            if (!snapshot.hasMime(mimeType)) {
                return CompletableFuture.completedFuture(null);
            }
            try {
                return CompletableFuture.completedFuture(snapshot.getBytes(mimeType));
            } catch (Throwable failure) {
                return CompletableFuture.failedFuture(failure);
            }
        }
    }
}
