package org.glavo.oruto.core.host;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageFolderOptions;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageOpenOptions;
import org.glavo.oruto.spi.storage.StorageProperties;
import org.glavo.oruto.spi.storage.StorageSaveOptions;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Deterministic in-memory non-POSIX {@link StorageCapability} for headless tests and virtual hosts.
///
/// Uses {@code mem://} URIs with {@link StorageItem#tryGetLocalPath()} always empty, page-chunked
/// streaming storage (avoiding full-buffer reallocation on multi-MiB writes), configurable picker queues,
/// and revocable opaque bookmark tokens.
@NotNullByDefault
public final class InMemoryStorageCapability implements StorageCapability {
    /// Fixed page size used by {@link PagedContent} so multi-MiB appends never reallocate prior pages.
    private static final int PAGE_SIZE = 64 * 1024;

    /// Root folder node backing the virtual tree.
    private final FolderNode root = new FolderNode("root", "mem://root");
    /// Well-known folders exposed by {@link #wellKnownFolderAsync}.
    private final Map<WellKnownFolder, FolderNode> wellKnown = new EnumMap<>(WellKnownFolder.class);
    /// Active opaque bookmark tokens mapped to tree nodes.
    private final ConcurrentHashMap<String, Node> bookmarks = new ConcurrentHashMap<>();
    /// Queued open-file picker responses (empty list simulates cancellation).
    private final Deque<@Unmodifiable List<StorageFile>> openResponses = new ArrayDeque<>();
    /// Queued save-file picker responses ({@code null} simulates cancellation).
    private final Deque<Optional<StorageFile>> saveResponses = new ArrayDeque<>();
    /// Queued folder picker responses (empty list simulates cancellation).
    private final Deque<@Unmodifiable List<StorageFolder>> folderResponses = new ArrayDeque<>();

    /// Creates an empty in-memory storage tree with standard well-known folders initialized.
    public InMemoryStorageCapability() {
        for (WellKnownFolder folder : WellKnownFolder.values()) {
            String name = switch (folder) {
                case HOME -> "Home";
                case DESKTOP -> "Desktop";
                case DOCUMENTS -> "Documents";
                case DOWNLOADS -> "Downloads";
                case PICTURES -> "Pictures";
                case MUSIC -> "Music";
                case VIDEOS -> "Videos";
            };
            wellKnown.put(folder, root.getOrCreateFolder(name));
        }
    }

    /// Returns the virtual root folder handle.
    public StorageFolder rootFolder() {
        return new InMemoryFolder(root);
    }

    /// Enqueues the result for the next {@link #openFilesAsync} invocation.
    public synchronized void enqueueOpenResult(@Unmodifiable List<StorageFile> files) {
        openResponses.addLast(List.copyOf(Objects.requireNonNull(files, "files")));
    }

    /// Enqueues a cancellation (empty list) for the next {@link #openFilesAsync} invocation.
    public synchronized void enqueueOpenCancel() {
        openResponses.addLast(List.of());
    }

    /// Enqueues the result for the next {@link #saveFileAsync} invocation ({@code null} simulates cancellation).
    public synchronized void enqueueSaveResult(@Nullable StorageFile file) {
        saveResponses.addLast(Optional.ofNullable(file));
    }

    /// Enqueues the result for the next {@link #pickFoldersAsync} invocation.
    public synchronized void enqueueFolderResult(@Unmodifiable List<StorageFolder> folders) {
        folderResponses.addLast(List.copyOf(Objects.requireNonNull(folders, "folders")));
    }

    @Override
    public boolean canOpenFiles() {
        return true;
    }

    @Override
    public boolean canSaveFiles() {
        return true;
    }

    @Override
    public boolean canPickFolders() {
        return true;
    }

    @Override
    public boolean canBookmark() {
        return true;
    }

    @Override
    public synchronized CompletableFuture<@Unmodifiable List<StorageFile>> openFilesAsync(
            @Nullable WindowSurface owner,
            StorageOpenOptions options
    ) {
        Objects.requireNonNull(options, "options");
        @Nullable var next = openResponses.pollFirst();
        return CompletableFuture.completedFuture(next == null ? List.of() : next);
    }

    @Override
    public synchronized CompletableFuture<@Nullable StorageFile> saveFileAsync(
            @Nullable WindowSurface owner,
            StorageSaveOptions options
    ) {
        Objects.requireNonNull(options, "options");
        @Nullable var next = saveResponses.pollFirst();
        return CompletableFuture.completedFuture(next == null ? null : next.orElse(null));
    }

    @Override
    public synchronized CompletableFuture<@Unmodifiable List<StorageFolder>> pickFoldersAsync(
            @Nullable WindowSurface owner,
            StorageFolderOptions options
    ) {
        Objects.requireNonNull(options, "options");
        @Nullable var next = folderResponses.pollFirst();
        return CompletableFuture.completedFuture(next == null ? List.of() : next);
    }

    @Override
    public CompletableFuture<@Nullable StorageFolder> wellKnownFolderAsync(WellKnownFolder folder) {
        Objects.requireNonNull(folder, "folder");
        @Nullable FolderNode node = wellKnown.get(folder);
        return CompletableFuture.completedFuture(node == null ? null : new InMemoryFolder(node));
    }

    @Override
    public CompletableFuture<@Nullable StorageItem> openBookmarkAsync(String bookmarkToken) {
        Objects.requireNonNull(bookmarkToken, "bookmarkToken");
        @Nullable Node node = bookmarks.get(bookmarkToken);
        if (node == null) return CompletableFuture.completedFuture(null);
        return CompletableFuture.completedFuture(wrap(node));
    }

    @Override
    public CompletableFuture<Void> releaseBookmarkAsync(String bookmarkToken) {
        Objects.requireNonNull(bookmarkToken, "bookmarkToken");
        bookmarks.remove(bookmarkToken);
        return CompletableFuture.completedFuture(null);
    }

    /// Saves an opaque bookmark token for {@code node}.
    private String saveBookmark(Node node) {
        String token = "oruto-mem-v1:" + UUID.randomUUID();
        bookmarks.put(token, node);
        return token;
    }

    /// Wraps an internal tree node as its public {@link StorageItem} handle.
    private StorageItem wrap(Node node) {
        return node instanceof FolderNode folder ? new InMemoryFolder(folder) : new InMemoryFile((FileNode) node);
    }

    /// Validates a single child name.
    private static boolean isValidName(String name) {
        return !name.isBlank()
                && !name.equals(".")
                && !name.equals("..")
                && name.indexOf(0) < 0
                && name.indexOf('/') < 0
                && name.indexOf('\\') < 0;
    }

    /// Percent-encodes a single URI path segment.
    private static String encodeSegment(String name) {
        return name.replace("%", "%25").replace(" ", "%20").replace("#", "%23").replace("?", "%3F");
    }

    /// Common base node in the in-memory tree.
    @NotNullByDefault
    private abstract static sealed class Node permits FileNode, FolderNode {
        /// Display name of this node.
        final String name;
        /// Stable logical {@code mem://} URI.
        final URI uri;
        /// Last modification epoch milliseconds.
        volatile long lastModified = System.currentTimeMillis();

        /// Initializes node metadata.
        Node(String name, String rawURI) {
            this.name = name;
            this.uri = URI.create(rawURI);
        }
    }

    /// File node backed by chunked pages for copy-free streaming growth.
    @NotNullByDefault
    private static final class FileNode extends Node {
        /// Backing paged byte buffer.
        final PagedContent content = new PagedContent();

        /// Creates an empty file node.
        FileNode(String name, String rawURI) {
            super(name, rawURI);
        }
    }

    /// Folder node holding child entries in insertion order.
    @NotNullByDefault
    private static final class FolderNode extends Node {
        /// Direct child nodes keyed by leaf name.
        final Map<String, Node> children = new LinkedHashMap<>();

        /// Creates an empty folder node.
        FolderNode(String name, String rawURI) {
            super(name, rawURI);
        }

        /// Returns the child folder with {@code childName}, creating it if absent.
        synchronized FolderNode getOrCreateFolder(String childName) {
            @Nullable Node existing = children.get(childName);
            if (existing instanceof FolderNode folder) return folder;
            var created = new FolderNode(childName, uri + "/" + encodeSegment(childName));
            children.put(childName, created);
            lastModified = System.currentTimeMillis();
            return created;
        }
    }

    /// Page-allocated byte store supporting concurrent snapshots without whole-buffer reallocation.
    @NotNullByDefault
    private static final class PagedContent {
        /// Ordered 64 KiB pages.
        private final List<byte[]> pages = new ArrayList<>();
        /// Current total byte count.
        private long size;

        /// Returns the current byte length.
        synchronized long size() {
            return size;
        }

        /// Clears all pages and resets size to zero.
        synchronized void truncate() {
            pages.clear();
            size = 0L;
        }

        /// Appends a slice of bytes into page buffers.
        synchronized void append(byte[] b, int off, int len) {
            int remaining = len;
            int srcPos = off;
            while (remaining > 0) {
                int pageOffset = (int) (size % PAGE_SIZE);
                if (pageOffset == 0) {
                    pages.add(new byte[PAGE_SIZE]);
                }
                byte[] page = pages.getLast();
                int toCopy = Math.min(remaining, PAGE_SIZE - pageOffset);
                System.arraycopy(b, srcPos, page, pageOffset, toCopy);
                srcPos += toCopy;
                remaining -= toCopy;
                size += toCopy;
            }
        }

        /// Copies bytes starting at {@code position} into {@code dest}, returning bytes read or {@code -1} at EOF.
        synchronized int readAt(long position, byte[] dest, int off, int len) {
            if (position >= size) return -1;
            int available = (int) Math.min(len, size - position);
            int remaining = available;
            long cursor = position;
            int dstPos = off;
            while (remaining > 0) {
                int pageIndex = (int) (cursor / PAGE_SIZE);
                int pageOffset = (int) (cursor % PAGE_SIZE);
                byte[] page = pages.get(pageIndex);
                int toCopy = Math.min(remaining, PAGE_SIZE - pageOffset);
                System.arraycopy(page, pageOffset, dest, dstPos, toCopy);
                cursor += toCopy;
                dstPos += toCopy;
                remaining -= toCopy;
            }
            return available;
        }
    }

    /// Non-POSIX handle to a {@link FileNode}.
    @NotNullByDefault
    private final class InMemoryFile implements StorageFile {
        /// Backing file node.
        private final FileNode node;

        /// Wraps {@code node}.
        InMemoryFile(FileNode node) {
            this.node = node;
        }

        @Override
        public String name() {
            return node.name;
        }

        @Override
        public URI uri() {
            return node.uri;
        }

        @Override
        public Optional<Path> tryGetLocalPath() {
            return Optional.empty();
        }

        @Override
        public boolean canBookmark() {
            return true;
        }

        @Override
        public CompletableFuture<@Nullable String> saveBookmarkAsync() {
            return CompletableFuture.completedFuture(saveBookmark(node));
        }

        @Override
        public CompletableFuture<StorageProperties> propertiesAsync() {
            return CompletableFuture.completedFuture(
                    new StorageProperties(node.content.size(), node.lastModified, true, true));
        }

        @Override
        public CompletableFuture<InputStream> openReadAsync() {
            return CompletableFuture.completedFuture(new InputStream() {
                /// Current read cursor.
                private long position;
                /// Single-byte scratch array for {@link #read()}.
                private final byte[] one = new byte[1];

                @Override
                public int read() {
                    int n = node.content.readAt(position, one, 0, 1);
                    if (n <= 0) return -1;
                    position++;
                    return one[0] & 0xFF;
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    Objects.checkFromIndexSize(off, len, b.length);
                    if (len == 0) return 0;
                    int n = node.content.readAt(position, b, off, len);
                    if (n > 0) position += n;
                    return n;
                }
            });
        }

        @Override
        public CompletableFuture<OutputStream> openWriteAsync(StorageWriteMode mode) {
            Objects.requireNonNull(mode, "mode");
            if (mode == StorageWriteMode.TRUNCATE) {
                node.content.truncate();
                node.lastModified = System.currentTimeMillis();
            }
            return CompletableFuture.completedFuture(new OutputStream() {
                /// Single-byte scratch array for {@link #write(int)}.
                private final byte[] one = new byte[1];
                /// Marks this stream closed.
                private volatile boolean closed;

                @Override
                public void write(int b) throws IOException {
                    if (closed) throw new IOException("Stream closed");
                    one[0] = (byte) b;
                    node.content.append(one, 0, 1);
                    node.lastModified = System.currentTimeMillis();
                }

                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    if (closed) throw new IOException("Stream closed");
                    Objects.checkFromIndexSize(off, len, b.length);
                    if (len == 0) return;
                    node.content.append(b, off, len);
                    node.lastModified = System.currentTimeMillis();
                }

                @Override
                public void close() {
                    closed = true;
                }
            });
        }
    }

    /// Non-POSIX handle to a {@link FolderNode}.
    @NotNullByDefault
    private final class InMemoryFolder implements StorageFolder {
        /// Backing folder node.
        private final FolderNode node;

        /// Wraps {@code node}.
        InMemoryFolder(FolderNode node) {
            this.node = node;
        }

        @Override
        public String name() {
            return node.name;
        }

        @Override
        public URI uri() {
            return node.uri;
        }

        @Override
        public Optional<Path> tryGetLocalPath() {
            return Optional.empty();
        }

        @Override
        public boolean canBookmark() {
            return true;
        }

        @Override
        public CompletableFuture<@Nullable String> saveBookmarkAsync() {
            return CompletableFuture.completedFuture(saveBookmark(node));
        }

        @Override
        public CompletableFuture<StorageProperties> propertiesAsync() {
            return CompletableFuture.completedFuture(new StorageProperties(-1L, node.lastModified, true, true));
        }

        @Override
        public CompletableFuture<@Unmodifiable List<StorageItem>> listChildrenAsync() {
            var items = new ArrayList<StorageItem>();
            synchronized (node) {
                for (Node child : node.children.values()) {
                    items.add(wrap(child));
                }
            }
            return CompletableFuture.completedFuture(List.copyOf(items));
        }

        @Override
        public CompletableFuture<@Nullable StorageFile> createFileAsync(String name) {
            Objects.requireNonNull(name, "name");
            if (!isValidName(name)) return CompletableFuture.completedFuture(null);
            synchronized (node) {
                @Nullable Node existing = node.children.get(name);
                if (existing instanceof FolderNode) return CompletableFuture.completedFuture(null);
                if (existing instanceof FileNode file) return CompletableFuture.completedFuture(new InMemoryFile(file));
                var created = new FileNode(name, node.uri + "/" + encodeSegment(name));
                node.children.put(name, created);
                node.lastModified = System.currentTimeMillis();
                return CompletableFuture.completedFuture(new InMemoryFile(created));
            }
        }

        @Override
        public CompletableFuture<@Nullable StorageFolder> createFolderAsync(String name) {
            Objects.requireNonNull(name, "name");
            if (!isValidName(name)) return CompletableFuture.completedFuture(null);
            synchronized (node) {
                @Nullable Node existing = node.children.get(name);
                if (existing instanceof FileNode) return CompletableFuture.completedFuture(null);
                if (existing instanceof FolderNode folder) {
                    return CompletableFuture.completedFuture(new InMemoryFolder(folder));
                }
                var created = new FolderNode(name, node.uri + "/" + encodeSegment(name));
                node.children.put(name, created);
                node.lastModified = System.currentTimeMillis();
                return CompletableFuture.completedFuture(new InMemoryFolder(created));
            }
        }

        @Override
        public CompletableFuture<@Nullable StorageItem> getChildAsync(String name) {
            Objects.requireNonNull(name, "name");
            if (!isValidName(name)) return CompletableFuture.completedFuture(null);
            synchronized (node) {
                @Nullable Node child = node.children.get(name);
                return CompletableFuture.completedFuture(child == null ? null : wrap(child));
            }
        }
    }
}
