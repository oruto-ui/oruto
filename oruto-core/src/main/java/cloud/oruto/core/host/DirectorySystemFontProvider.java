package cloud.oruto.core.host;

import cloud.oruto.font.FontDirectoryScanner;
import cloud.oruto.spi.font.*;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Adapts a detached font index to the host discovery SPI.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DirectorySystemFontProvider implements SystemFontProvider {
    /// Immutable directory snapshot.
    private final @Unmodifiable List<SystemFontDescriptor> fonts;

    /// Faces indexed by normalized family.
    private final @Unmodifiable Map<String, @Unmodifiable List<SystemFontDescriptor>> families;

    /// Scans once, retaining only metadata.
    public DirectorySystemFontProvider(Path... paths) {
        fonts = FontDirectoryScanner.scan(paths).stream().map(e -> new SystemFontDescriptor(
                e.familyName(), Math.clamp(e.style().weightClass(), 1, 1000), e.style().italic(),
                e.style().monospace(), e.filePath(), e.faceIndex())).toList();
        var index = new LinkedHashMap<String, List<SystemFontDescriptor>>();
        for (var font : fonts) index.computeIfAbsent(key(font.familyName()), k -> new ArrayList<>()).add(font);
        index.replaceAll((k, group) -> List.copyOf(group));
        families = Collections.unmodifiableMap(index);
    }

    /// All discovered faces.
    public @Unmodifiable List<SystemFontDescriptor> availableFonts() { return fonts; }

    /// Locale-independent normalized family key.
    private static String key(String name) {
        return Normalizer.normalize(name.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /// Finds a face of the same family, favoring the requested slant.
    public @Nullable SystemFontDescriptor match(String family, int weight, boolean italic) {
        String target = key(family);
        return families.getOrDefault(target, List.of()).stream()
                .min(Comparator.comparingInt((SystemFontDescriptor f) -> f.italic() == italic ? 0 : 1)
                        .thenComparingLong(f -> Math.abs((long) f.weight() - weight))).orElse(null);
    }

    /// Regional CJK preferences precede other CJK variants. Emoji follow text families.
    public @Unmodifiable List<SystemFontDescriptor> defaultFallbackChain(Locale locale) {
        String region = switch (locale.getLanguage()) {
            case "ja" -> "jp";
            case "ko" -> "kr";
            case "zh" -> locale.getScript().equals("Hant") || locale.getScript().isEmpty() &&
                    Set.of("TW", "HK", "MO").contains(locale.getCountry()) ? "tc" : "sc";
            default -> "latin";
        };
        return families.keySet().stream().map(f -> Objects.requireNonNull(match(f, 400, false)))
                .sorted(Comparator.comparingInt(f -> rank(key(f.familyName()), region))).toList();
    }

    /// Maps common Windows, Apple and Noto family names to script groups.
    private static int rank(String name, String region) {
        if (name.contains("emoji")) return 5;
        String script;
        if (name.contains("yahei") || name.contains("simsun") || name.contains(" sc")) script = "sc";
        else if (name.contains("jhenghei") || name.contains("mingliu") || name.contains(" tc")) script = "tc";
        else if (name.contains("meiryo") || name.contains("yu gothic") || name.contains(" jp")) script = "jp";
        else if (name.contains("malgun") || name.contains(" kr")) script = "kr";
        else if (name.equals("segoe ui") || name.equals("arial") || name.equals("noto sans")) script = "latin";
        else return 4;
        return script.equals(region) ? 0 : script.equals("latin") ? 1 : 2;
    }
}
