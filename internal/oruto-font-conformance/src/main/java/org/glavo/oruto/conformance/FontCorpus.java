package org.glavo.oruto.conformance;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.jetbrains.annotations.*;

/// Bundled resources and optional local font directories.
@NotNullByDefault
public final class FontCorpus {
    /// Names retained for reproducible diagnostics.
    public static final @Unmodifiable List<String> BUNDLED = List.of("slice.ttf", "triplets.ttf",
            "slice.woff", "slice.woff2", "collection.woff2", "GallerySansCJK-Regular.ttf",
            "GallerySansArabic-Regular.ttf", "GalleryEmoji-Regular.ttf", "NotoSansMongolian-Regular.ttf");

    /// No instances.
    private FontCorpus() {}

    /// Reads a resource name or an absolute corpus path.
    public static byte[] read(String name) throws IOException {
        if (Path.of(name).isAbsolute()) return Files.readAllBytes(Path.of(name));
        try (var stream = FontCorpus.class.getResourceAsStream("/fonts/" + name)) {
            if (stream == null) throw new NoSuchFileException(name);
            return stream.readAllBytes();
        }
    }

    /// Additional paths in stable order, without following directory symlinks.
    public static @Unmodifiable List<String> external() throws IOException {
        var roots = new ArrayList<Path>();
        @Nullable var dir = System.getProperty("oruto.conformance.fontDir");
        if (dir != null) roots.add(Path.of(dir).toRealPath());
        if (Boolean.getBoolean("oruto.conformance.systemFonts")) {
            for (String root : List.of(System.getenv().getOrDefault("WINDIR", "C:/Windows") + "/Fonts",
                    "/Library/Fonts", "/System/Library/Fonts", "/usr/share/fonts", "/usr/local/share/fonts",
                    System.getProperty("user.home") + "/.local/share/fonts")) {
                if (Files.isDirectory(Path.of(root))) roots.add(Path.of(root));
            }
        }
        var names = new TreeSet<String>();
        for (Path root : roots) {
            try (var files = Files.walk(root)) {
                files.filter(Files::isRegularFile).map(Path::toString)
                        .filter(s -> s.matches("(?i).*\\.(ttf|otf|ttc|otc|woff2?)")).forEach(names::add);
            }
        }
        return List.copyOf(names);
    }
}
