package org.glavo.oruto.font;

import org.glavo.oruto.font.FontDirectoryScanner.Entry;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Persistent directory index. Missing, incompatible or corrupt files are rebuilt on demand.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontIndexCache {
    /// File signature "OFIX".
    private static final int MAGIC = 0x4F464958;
    /// Increment when the binary layout or metadata interpretation changes.
    private static final int VERSION = 1;
    /// Null disables both reads and writes.
    private final @Nullable Path cacheFile;

    /// The modification time and size cover every face in the same collection.
    @NotNullByDefault
    private record Snapshot(long modifiedNanos, long size, @Unmodifiable List<Entry> entries) {}

    /// Uses a single cache file for a set of scan roots, or scans without caching when null.
    public FontIndexCache(@Nullable Path cacheFile) {
        this.cacheFile = cacheFile == null ? null : cacheFile.toAbsolutePath().normalize();
    }

    /// Per-user system font index, disabled if no home directory is configured.
    public static FontIndexCache systemDefault() {
        @Nullable String home = System.getProperty("user.home");
        return new FontIndexCache(home == null || home.isBlank() ? null : Path.of(home, ".oruto", "font-index.bin"));
    }

    /// Scans to the default depth, preserving the ordering of a fresh scan.
    public @Unmodifiable List<Entry> scan(Path... directories) {
        return scan(FontDirectoryScanner.DEFAULT_MAX_DEPTH, directories);
    }

    /// Reuses unchanged canonical paths and drops absent files from the index.
    public @Unmodifiable List<Entry> scan(int maxDepth, Path... directories) {
        var files = FontDirectoryScanner.files(maxDepth, directories);
        @Nullable Map<Path, Snapshot> previous = cacheFile == null ? null : load(cacheFile);
        var updated = new LinkedHashMap<Path, Snapshot>();
        var result = new ArrayList<Entry>();
        for (var file : files.entrySet()) {
            Path path = file.getKey();
            long modified = file.getValue().lastModifiedTime().to(TimeUnit.NANOSECONDS);
            long size = file.getValue().size();
            @Nullable Snapshot snapshot = previous == null ? null : previous.get(path);
            if (snapshot == null || modified != snapshot.modifiedNanos || size != snapshot.size) {
                @Nullable @Unmodifiable List<Entry> entries = FontDirectoryScanner.read(path);
                if (entries == null) continue;
                snapshot = new Snapshot(modified, size, entries);
            }
            result.addAll(snapshot.entries);
            if (cacheFile != null) updated.put(path, snapshot);
        }
        if (cacheFile != null && !updated.equals(previous)) store(cacheFile, updated);
        return List.copyOf(result);
    }

    /// Verifies the stream checksum before returning any entries.
    private static @Nullable Map<Path, Snapshot> load(Path path) {
        var crc = new CRC32();
        try (var in = new DataInputStream(new CheckedInputStream(
                new BufferedInputStream(Files.newInputStream(path)), crc))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION) return null;
            int count = in.readInt();
            if (count < 0) return null;
            var snapshots = new HashMap<Path, Snapshot>();
            for (int i = 0; i < count; i++) {
                var file = Path.of(in.readUTF());
                long modified = in.readLong(), size = in.readLong();
                int faces = in.readInt();
                if (!file.isAbsolute() || size < 0 || faces < 0) return null;
                var entries = new ArrayList<Entry>();
                for (int j = 0; j < faces; j++) entries.add(readEntry(in, file));
                snapshots.put(file, new Snapshot(modified, size, List.copyOf(entries)));
            }
            int checksum = (int) crc.getValue();
            if (checksum != in.readInt() || in.read() != -1) return null;
            return snapshots;
        } catch (IOException | InvalidPathException ignored) {
            return null;
        }
    }

    /// Decodes one face without opening its font file.
    private static Entry readEntry(DataInputStream in, Path path) throws IOException {
        int index = in.readInt();
        String name = in.readUTF();
        int flags = in.readUnsignedByte();
        var style = new FontStyle(in.readUnsignedShort(), in.readUnsignedShort(),
                (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0);
        long lo = in.readLong(), hi = in.readLong(), pages = in.readLong();
        int count = in.readUnsignedShort();
        var families = new ArrayList<String>();
        for (int i = 0; i < count; i++) families.add(in.readUTF());
        return new Entry(name, style, path, index, lo, hi, pages,
                (flags & 8) != 0, (flags & 16) != 0, (flags & 32) != 0, families);
    }

    /// An interrupted or failed rewrite leaves the original index intact.
    private static void store(Path path, Map<Path, Snapshot> snapshots) {
        @Nullable Path parent = path.getParent();
        if (parent == null) return;
        try {
            Files.createDirectories(parent);
            var temporary = Files.createTempFile(parent, "oruto-font-", ".tmp");
            try {
                var crc = new CRC32();
                try (var out = new DataOutputStream(new CheckedOutputStream(
                        new BufferedOutputStream(Files.newOutputStream(temporary)), crc))) {
                    out.writeInt(MAGIC);
                    out.writeInt(VERSION);
                    out.writeInt(snapshots.size());
                    for (var file : snapshots.entrySet()) {
                        var snapshot = file.getValue();
                        out.writeUTF(file.getKey().toString());
                        out.writeLong(snapshot.modifiedNanos);
                        out.writeLong(snapshot.size);
                        out.writeInt(snapshot.entries.size());
                        for (Entry entry : snapshot.entries) writeEntry(out, entry);
                    }
                    out.writeInt((int) crc.getValue());
                }
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException ignored) {
            // Caching is optional on read-only or non-atomic file systems.
        }
    }

    /// Face flags share a byte. OS/2 weight, width and the name count are unsigned shorts.
    private static void writeEntry(DataOutputStream out, Entry entry) throws IOException {
        out.writeInt(entry.faceIndex());
        out.writeUTF(entry.familyName());
        FontStyle style = entry.style();
        out.writeByte((style.italic() ? 1 : 0) | (style.oblique() ? 2 : 0) | (style.monospace() ? 4 : 0)
                | (entry.variable() ? 8 : 0) | (entry.colorOutlines() ? 16 : 0) | (entry.colorBitmaps() ? 32 : 0));
        out.writeShort(style.weightClass());
        out.writeShort(style.widthClass());
        out.writeLong(entry.unicodeRangeLo());
        out.writeLong(entry.unicodeRangeHi());
        out.writeLong(entry.codePageRange());
        out.writeShort(entry.localizedFamilies().size());
        for (String family : entry.localizedFamilies()) out.writeUTF(family);
    }
}
