package cloud.oruto.font;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Scans direct children of font directories without retaining mappings or loading outlines.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontDirectoryScanner {
    /// No instances.
    private FontDirectoryScanner() { }

    /// Detached metadata for one face in a file.
    @NotNullByDefault
    public record Entry(String familyName, FontStyle style, Path filePath, int faceIndex) { }

    /// Ignores inaccessible files, unsupported fonts and missing directories.
    public static @Unmodifiable List<Entry> scan(Path... directories) {
        var result = new ArrayList<Entry>();
        for (Path dir : directories) {
            if (!Files.isDirectory(dir)) continue;
            try (var files = Files.list(dir)) {
                files.filter(Files::isRegularFile).sorted().forEach(path -> read(path, result));
            } catch (IOException | UncheckedIOException ignored) {
                // Other directories may still be accessible.
            }
        }
        return List.copyOf(result);
    }

    /// Releases the mapping before moving to the next file.
    private static void read(Path path, List<Entry> result) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!(name.endsWith(".ttf") || name.endsWith(".otf") || name.endsWith(".ttc") || name.endsWith(".otc"))) return;
        try (var file = FileChannel.open(path); var arena = Arena.ofConfined()) {
            var data = file.map(FileChannel.MapMode.READ_ONLY, 0, file.size(), arena);
            var fonts = FontCollection.parse(data);
            for (int i = 0; i < fonts.faceCount(); i++) {
                try {
                    long directory = fonts.directory(i);
                    @Nullable MemorySegment names = FontFace.table(data, directory, TableTag.NAME);
                    @Nullable String family = FontFace.name(names, 16);
                    if (family == null) family = FontFace.name(names, 1);
                    if (family == null || family.isBlank()) continue;
                    @Nullable MemorySegment head = FontFace.table(data, directory, TableTag.HEAD);
                    if (head == null) continue;
                    int mac = cloud.oruto.font.internal.Bytes.u16(head, 44);
                    var style = FontFace.style(mac, FontFace.table(data, directory, TableTag.OS2),
                            FontFace.table(data, directory, TableTag.POST));
                    result.add(new Entry(family, style, path, i));
                } catch (FontException ignored) {
                    // One damaged face need not exclude its siblings.
                }
            }
        } catch (IOException | FontException ignored) {
            // Unreadable or malformed file.
        }
    }
}
