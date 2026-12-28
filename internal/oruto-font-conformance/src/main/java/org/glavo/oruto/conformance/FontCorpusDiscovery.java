package org.glavo.oruto.conformance;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.jetbrains.annotations.*;

/// Opt-in discovery with deterministic sampling across font formats and scripts.
@NotNullByDefault
final class FontCorpusDiscovery {
    /// Prefer common system families when limiting the number of files.
    private static final @Unmodifiable Set<String> REPRESENTATIVE = Set.of("arial", "segoeui", "seguivar",
            "msyh", "consola", "cascadiamono", "cascadiacode", "calibri", "cambria", "bahnschrift",
            "nirmala", "malgun", "yugothr", "simsun", "dejavusans", "liberationsans-regular", "notosans-regular");

    /// No instances.
    private FontCorpusDiscovery() {}

    /// Include cubic outlines before filling the remainder in path order.
    private static int priority(String file) {
        String name = Path.of(file).getFileName().toString().toLowerCase(Locale.ROOT);
        if (REPRESENTATIVE.contains(name.substring(0, name.lastIndexOf('.')))) return 0;
        return name.endsWith(".otf") ? 1 : 2;
    }

    /// Returns absolute paths matching the optional filename expression.
    static @Unmodifiable List<String> discover() throws IOException {
        var roots = new ArrayList<Path>();
        @Nullable var dir = System.getProperty("oruto.conformance.fontDir");
        if (dir != null) roots.add(Path.of(dir).toRealPath());
        if (Boolean.getBoolean("oruto.conformance.systemFonts")) {
            @Nullable var local = System.getenv("LOCALAPPDATA");
            if (local != null) roots.add(Path.of(local, "Microsoft", "Windows", "Fonts"));
            for (String root : List.of(System.getenv().getOrDefault("WINDIR", "C:/Windows") + "/Fonts",
                    "/Library/Fonts", "/System/Library/Fonts", "/usr/share/fonts", "/usr/local/share/fonts",
                    System.getProperty("user.home") + "/.local/share/fonts")) {
                if (Files.isDirectory(Path.of(root))) roots.add(Path.of(root));
            }
        }
        var names = new TreeSet<String>(Comparator.comparingInt(FontCorpusDiscovery::priority)
                .thenComparing(Comparator.naturalOrder()));
        var filter = Pattern.compile(System.getProperty("oruto.conformance.fontFilter", ""), Pattern.CASE_INSENSITIVE);
        int limit = Integer.parseInt(System.getProperty("oruto.conformance.maxFonts", "2147483647"));
        if (limit < 1) throw new IllegalArgumentException("Expected a positive font limit");
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (var files = Files.walk(root)) {
                files.filter(Files::isRegularFile).filter(p -> filter.matcher(p.getFileName().toString()).find())
                        .map(p -> p.toAbsolutePath().normalize().toString())
                        .filter(s -> s.matches("(?i).*\\.(ttf|otf|ttc|otc|woff2?)")).forEach(names::add);
            }
        }
        return names.stream().limit(limit).toList();
    }
}
