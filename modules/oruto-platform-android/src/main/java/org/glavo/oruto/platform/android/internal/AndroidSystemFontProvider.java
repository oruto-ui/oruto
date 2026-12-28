package org.glavo.oruto.platform.android.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.font.SystemFontDescriptor;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Zero-reflection font provider parsing Android `fonts.xml` and indexing `/system/fonts`.
@NotNullByDefault
public final class AndroidSystemFontProvider implements SystemFontProvider {
    /// Regions defaulting to Traditional Chinese glyph forms.
    private static final @Unmodifiable Set<String> TRADITIONAL_ZH_REGIONS = Set.of("TW", "HK", "MO");
    /// Primary catalog supporting canonical, generic, and alias lookups.
    private final SystemFontCatalog catalog;
    /// Fallback descriptors tagged with BCP 47 language tags in document order.
    private final @Unmodifiable List<FallbackEntry> fallbacks;

    /// Parsed fallback face paired with its declared language tags.
    @NotNullByDefault
    private record FallbackEntry(SystemFontDescriptor descriptor, @Unmodifiable List<String> langTags) {}

    /// Parsed alias declaration optionally overriding font weight.
    @NotNullByDefault
    private record AliasSpec(String name, String target, int weight) {}

    /// Parsed `<family>` block prior to alias expansion.
    @NotNullByDefault
    private record FamilySpec(@Nullable String name, @Unmodifiable List<String> langTags,
                              @Unmodifiable List<FontSpec> fonts) {}

    /// Parsed `<font>` entry inside a `<family>` element.
    @NotNullByDefault
    private record FontSpec(String fileName, int weight, boolean italic, int faceIndex, boolean variable) {}

    /// Constructs a provider from pre-parsed catalog and locale-tagged fallback entries.
    private AndroidSystemFontProvider(SystemFontCatalog catalog, @Unmodifiable List<FallbackEntry> fallbacks) {
        this.catalog = catalog;
        this.fallbacks = fallbacks;
    }

    /// Discovers Android system fonts using `/system/etc/fonts.xml`, `/product/etc/fonts.xml`, or directory fallback.
    public static AndroidSystemFontProvider systemDefault() {
        var fontDir = Path.of("/system/fonts");
        for (var xmlPath : List.of(Path.of("/system/etc/fonts.xml"), Path.of("/product/etc/fonts.xml"))) {
            try {
                if (Files.isRegularFile(xmlPath)) {
                    String xml = Files.readString(xmlPath, StandardCharsets.UTF_8);
                    var parsed = parseFontsXml(xml, fontDir, true);
                    if (!parsed.availableFonts().isEmpty()) return parsed;
                }
            } catch (IOException ignored) {
                // Fall back to alternate configuration or directory scan.
            }
        }
        return scanDirectory(fontDir);
    }

    /// Parses an Android `fonts.xml` document with zero reflection.
    public static AndroidSystemFontProvider parseFontsXml(String xml, Path fontDirectory, boolean requireExistingFiles) {
        var families = new ArrayList<FamilySpec>();
        var aliases = new ArrayList<AliasSpec>();
        parseXml(xml, families, aliases);

        var namedFaces = new LinkedHashMap<String, List<SystemFontDescriptor>>();
        var allDescriptors = new ArrayList<SystemFontDescriptor>();
        var fallbackEntries = new ArrayList<FallbackEntry>();
        var aliasMap = new LinkedHashMap<String, List<String>>();
        for (var alias : aliases) {
            aliasMap.computeIfAbsent(normalizeKey(alias.name()), ignored -> new ArrayList<>()).add(alias.target());
        }

        for (var family : families) {
            String familyName = deriveFamilyName(family);
            boolean monoFamily = isMonospace(familyName, family.fonts());
            boolean colorFamily = isEmoji(familyName, family.fonts());
            var builtForFamily = new ArrayList<SystemFontDescriptor>();
            for (var font : family.fonts()) {
                var path = fontDirectory.resolve(font.fileName());
                if (requireExistingFiles && !Files.isRegularFile(path)) continue;
                var faceAliases = new LinkedHashSet<String>();
                if (family.name() != null && normalizeKey(family.name()).equals("sans-serif")) {
                    faceAliases.add("system-ui");
                }
                boolean mono = monoFamily || isMonospaceFile(font.fileName());
                boolean color = colorFamily || isEmojiFile(font.fileName());
                if (color) {
                    faceAliases.add("emoji");
                    if (font.fileName().toLowerCase(Locale.ROOT).contains("notocoloremoji")) {
                        faceAliases.add("Noto Color Emoji");
                    }
                }
                @Nullable String readableAlias = readableFamilyAlias(font.fileName());
                if (readableAlias != null && !normalizeKey(readableAlias).equals(normalizeKey(familyName))) {
                    faceAliases.add(readableAlias);
                }
                for (var alias : aliases) {
                    if (family.name() != null && normalizeKey(alias.target()).equals(normalizeKey(family.name()))) {
                        if (alias.weight() == 0 || alias.weight() == font.weight()) {
                            faceAliases.add(alias.name());
                        }
                    }
                }
                var descriptor = new SystemFontDescriptor(
                        familyName,
                        Math.clamp(font.weight(), 1, 1000),
                        font.italic(),
                        mono,
                        path,
                        Math.max(0, font.faceIndex()),
                        0L, 0L, 0L,
                        font.variable(),
                        false,
                        color,
                        List.copyOf(faceAliases));
                allDescriptors.add(descriptor);
                builtForFamily.add(descriptor);
                if (family.name() == null || color) {
                    fallbackEntries.add(new FallbackEntry(descriptor, family.langTags()));
                }
            }
            if (family.name() != null && !builtForFamily.isEmpty()) {
                namedFaces.put(normalizeKey(family.name()), builtForFamily);
            }
        }

        // Expand alias chains (including weight-targeted aliases such as sans-serif-medium).
        for (var alias : aliases) {
            @Nullable var resolved = resolveAliasFamily(alias, aliases, namedFaces);
            if (resolved == null || resolved.isEmpty() || alias.weight() <= 0) continue;
            int targetWeight = Math.clamp(alias.weight(), 1, 1000);
            for (boolean slant : new boolean[]{false, true}) {
                boolean exactPresent = resolved.stream().anyMatch(f ->
                        f.italic() == slant && f.weight() == targetWeight && f.aliases().contains(alias.name()));
                if (exactPresent) continue;
                @Nullable SystemFontDescriptor closest = null;
                long bestDiff = Long.MAX_VALUE;
                for (var face : resolved) {
                    if (face.italic() != slant) continue;
                    long diff = Math.abs((long) face.weight() - targetWeight);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        closest = face;
                    }
                }
                if (closest == null) continue;
                allDescriptors.add(new SystemFontDescriptor(
                        alias.name(), targetWeight, closest.italic(), closest.monospace(),
                        closest.filePath(), closest.faceIndex(), 0L, 0L, 0L,
                        closest.variable(), closest.colorOutlines(), closest.colorBitmaps(), List.of()));
            }
        }

        var links = new LinkedHashMap<String, List<String>>();
        if (namedFaces.containsKey("sans-serif")) {
            links.put("system-ui", List.of("sans-serif", "Roboto"));
            links.put("sans-serif", List.of("sans-serif", "Roboto"));
        }
        if (namedFaces.containsKey("serif")) {
            links.put("serif", List.of("serif", "Noto Serif"));
        }
        if (namedFaces.containsKey("monospace")) {
            links.put("monospace", List.of("monospace", "Droid Sans Mono", "Roboto Mono"));
        }
        links.put("emoji", List.of("Noto Color Emoji"));
        aliasMap.forEach((k, v) -> links.putIfAbsent(k, List.copyOf(v)));

        return new AndroidSystemFontProvider(new SystemFontCatalog(allDescriptors, links), List.copyOf(fallbackEntries));
    }

    /// Scans a font directory directly when `fonts.xml` is absent.
    public static AndroidSystemFontProvider scanDirectory(Path directory) {
        var descriptors = new ArrayList<SystemFontDescriptor>();
        if (Files.isDirectory(directory)) {
            try (var stream = Files.list(directory)) {
                var files = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> {
                            String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                            return lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc");
                        })
                        .sorted()
                        .toList();
                for (var file : files) {
                    String fileName = file.getFileName().toString();
                    String base = stripExtension(fileName);
                    int weight = inferWeight(base);
                    boolean italic = base.toLowerCase(Locale.ROOT).contains("italic");
                    boolean mono = isMonospaceFile(fileName);
                    boolean color = isEmojiFile(fileName);
                    String family = inferFamilyFromFile(base);
                    var aliases = new ArrayList<String>();
                    if (normalizeKey(family).equals("roboto")) {
                        aliases.add("sans-serif");
                        aliases.add("system-ui");
                    } else if (mono) {
                        aliases.add("monospace");
                    } else if (color) {
                        aliases.add("emoji");
                    }
                    descriptors.add(new SystemFontDescriptor(
                            family, weight, italic, mono, file, 0,
                            0L, 0L, 0L, false, false, color, List.copyOf(aliases)));
                }
            } catch (IOException ignored) {
                // Return partial or empty snapshot cleanly.
            }
        }
        var links = Map.<String, List<String>>of(
                "system-ui", List.of("Roboto", "sans-serif"),
                "sans-serif", List.of("Roboto"),
                "serif", List.of("Noto Serif"),
                "monospace", List.of("Droid Sans Mono", "Roboto Mono"),
                "emoji", List.of("Noto Color Emoji"));
        var fallbackEntries = descriptors.stream()
                .map(d -> new FallbackEntry(d, List.of()))
                .toList();
        return new AndroidSystemFontProvider(new SystemFontCatalog(descriptors, links), fallbackEntries);
    }

    /// Returns all discovered font faces in deterministic order.
    @Override
    public @Unmodifiable List<SystemFontDescriptor> availableFonts() {
        return catalog.availableFonts();
    }

    /// Finds the nearest weight matching slant for a family or alias name.
    @Override
    public @Nullable SystemFontDescriptor match(String familyName, int weight, boolean italic) {
        return catalog.match(familyName, weight, italic);
    }

    /// Returns a locale-ordered fallback chain placing primary UI first, locale matches next, and emoji last.
    @Override
    public @Unmodifiable List<SystemFontDescriptor> defaultFallbackChain(Locale locale) {
        var result = new LinkedHashSet<SystemFontDescriptor>();
        @Nullable var primary = catalog.match("sans-serif", 400, false);
        if (primary == null) primary = catalog.match("system-ui", 400, false);
        if (primary != null) result.add(primary);

        var preferredTags = preferredLangTags(locale);
        for (var tag : preferredTags) {
            for (var entry : fallbacks) {
                if (entry.descriptor().isColor()) continue;
                if (entry.langTags().stream().anyMatch(t -> matchesLangTag(t, tag))) {
                    result.add(entry.descriptor());
                }
            }
        }
        for (var entry : fallbacks) {
            if (!entry.descriptor().isColor()) {
                result.add(entry.descriptor());
            }
        }
        for (var font : catalog.availableFonts()) {
            if (!font.isColor()) result.add(font);
        }
        for (var font : catalog.availableFonts()) {
            if (font.isColor()) result.add(font);
        }
        return List.copyOf(result);
    }

    /// Returns host alias fallback links.
    @Override
    public @Unmodifiable Map<String, @Unmodifiable List<String>> familyFallbackLinks() {
        return catalog.familyFallbackLinks();
    }

    /// Returns preferred names for CSS generic families.
    @Override
    public @Unmodifiable List<String> genericFamilyFallbacks(String genericFamily, Locale locale) {
        return catalog.genericFamilyFallbacks(genericFamily, locale);
    }

    /// Streaming zero-reflection XML parser collecting `<family>`, `<font>`, `<axis>`, and `<alias>` entries.
    private static void parseXml(String xml, List<FamilySpec> families, List<AliasSpec> aliases) {
        int pos = 0;
        int len = xml.length();
        boolean inFamily = false;
        @Nullable String familyName = null;
        var familyLangs = new ArrayList<String>();
        var familyFonts = new ArrayList<FontSpec>();

        boolean inFont = false;
        int fontWeight = 400;
        boolean fontItalic = false;
        int fontIndex = 0;
        boolean fontVariable = false;
        var fontText = new StringBuilder();

        while (pos < len) {
            int open = xml.indexOf('<', pos);
            if (open < 0) {
                if (inFont) fontText.append(xml, pos, len);
                break;
            }
            if (inFont && open > pos) {
                fontText.append(xml, pos, open);
            }
            if (xml.startsWith("<!--", open)) {
                int end = xml.indexOf("-->", open + 4);
                pos = end < 0 ? len : end + 3;
                continue;
            }
            if (xml.startsWith("<?", open)) {
                int end = xml.indexOf("?>", open + 2);
                pos = end < 0 ? len : end + 2;
                continue;
            }
            if (xml.startsWith("<![CDATA[", open)) {
                int end = xml.indexOf("]]>", open + 9);
                if (end < 0) break;
                if (inFont) fontText.append(xml, open + 9, end);
                pos = end + 3;
                continue;
            }
            if (xml.startsWith("<!", open)) {
                int end = findTagClose(xml, open + 2);
                pos = end < 0 ? len : end + 1;
                continue;
            }
            int close = findTagClose(xml, open + 1);
            if (close < 0) break;
            String rawTag = xml.substring(open + 1, close).strip();
            pos = close + 1;
            if (rawTag.isEmpty()) continue;

            if (rawTag.startsWith("/")) {
                String tagName = rawTag.substring(1).strip().toLowerCase(Locale.ROOT);
                if (tagName.equals("font") && inFont) {
                    String fileName = decodeEntities(fontText.toString()).strip();
                    if (!fileName.isEmpty()) {
                        familyFonts.add(new FontSpec(fileName, fontWeight, fontItalic, fontIndex, fontVariable));
                    }
                    inFont = false;
                    fontText.setLength(0);
                } else if (tagName.equals("family") && inFamily) {
                    if (!familyFonts.isEmpty()) {
                        families.add(new FamilySpec(familyName, List.copyOf(familyLangs), List.copyOf(familyFonts)));
                    }
                    inFamily = false;
                    familyName = null;
                    familyLangs.clear();
                    familyFonts.clear();
                }
                continue;
            }

            boolean selfClosing = rawTag.endsWith("/");
            String body = selfClosing ? rawTag.substring(0, rawTag.length() - 1).strip() : rawTag;
            int nameEnd = 0;
            while (nameEnd < body.length() && !Character.isWhitespace(body.charAt(nameEnd))) nameEnd++;
            String tagName = body.substring(0, nameEnd).toLowerCase(Locale.ROOT);
            var attrs = parseAttributes(body.substring(nameEnd));

            switch (tagName) {
                case "family" -> {
                    inFamily = !selfClosing;
                    familyName = attrs.get("name");
                    familyLangs.clear();
                    @Nullable String langAttr = attrs.get("lang");
                    if (langAttr != null && !langAttr.isBlank()) {
                        for (String part : langAttr.split(",")) {
                            String trimmed = part.strip();
                            if (!trimmed.isEmpty()) familyLangs.add(trimmed);
                        }
                    }
                    familyFonts.clear();
                }
                case "font" -> {
                    if (!inFamily || selfClosing) continue;
                    inFont = true;
                    fontWeight = parseIntOrDefault(attrs.get("weight"), 400);
                    fontItalic = "italic".equalsIgnoreCase(attrs.get("style"));
                    fontIndex = parseIntOrDefault(attrs.get("index"), 0);
                    fontVariable = false;
                    fontText.setLength(0);
                }
                case "axis" -> {
                    if (inFont) fontVariable = true;
                }
                case "alias" -> {
                    @Nullable String name = attrs.get("name");
                    @Nullable String to = attrs.get("to");
                    if (name != null && !name.isBlank() && to != null && !to.isBlank()) {
                        aliases.add(new AliasSpec(name.strip(), to.strip(),
                                parseIntOrDefault(attrs.get("weight"), 0)));
                    }
                }
                default -> {}
            }
        }
    }

    /// Finds the closing `>` of a tag while ignoring `>` inside quoted attribute values.
    private static int findTagClose(String xml, int start) {
        char quote = 0;
        for (int i = start; i < xml.length(); i++) {
            char c = xml.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    /// Parses XML attributes from a tag tail without regex backtracking.
    private static Map<String, String> parseAttributes(String source) {
        var result = new LinkedHashMap<String, String>();
        int i = 0;
        int len = source.length();
        while (i < len) {
            while (i < len && Character.isWhitespace(source.charAt(i))) i++;
            int keyStart = i;
            while (i < len && source.charAt(i) != '=' && !Character.isWhitespace(source.charAt(i))) i++;
            if (i == keyStart) break;
            String key = source.substring(keyStart, i).toLowerCase(Locale.ROOT);
            while (i < len && Character.isWhitespace(source.charAt(i))) i++;
            if (i >= len || source.charAt(i) != '=') continue;
            i++;
            while (i < len && Character.isWhitespace(source.charAt(i))) i++;
            if (i >= len) break;
            char quote = source.charAt(i);
            if (quote == '"' || quote == '\'') {
                i++;
                int valStart = i;
                while (i < len && source.charAt(i) != quote) i++;
                String val = decodeEntities(source.substring(valStart, i));
                result.put(key, val);
                if (i < len) i++;
            } else {
                int valStart = i;
                while (i < len && !Character.isWhitespace(source.charAt(i))) i++;
                result.put(key, decodeEntities(source.substring(valStart, i)));
            }
        }
        return result;
    }

    /// Decodes standard XML entities and numeric character references.
    private static String decodeEntities(String input) {
        if (input.indexOf('&') < 0) return input;
        var out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c != '&') {
                out.append(c);
                continue;
            }
            int semi = input.indexOf(';', i + 1);
            if (semi < 0) {
                out.append(c);
                continue;
            }
            String entity = input.substring(i + 1, semi);
            switch (entity) {
                case "amp" -> out.append('&');
                case "lt" -> out.append('<');
                case "gt" -> out.append('>');
                case "quot" -> out.append('"');
                case "apos" -> out.append('\'');
                default -> {
                    if (entity.startsWith("#x") || entity.startsWith("#X")) {
                        try {
                            out.appendCodePoint(Integer.parseInt(entity.substring(2), 16));
                        } catch (IllegalArgumentException ignored) {
                            out.append('&').append(entity).append(';');
                        }
                    } else if (entity.startsWith("#")) {
                        try {
                            out.appendCodePoint(Integer.parseInt(entity.substring(1)));
                        } catch (IllegalArgumentException ignored) {
                            out.append('&').append(entity).append(';');
                        }
                    } else {
                        out.append('&').append(entity).append(';');
                    }
                }
            }
            i = semi;
        }
        return out.toString();
    }

    /// Resolves an alias chain to its target family while guarding against cycles.
    private static @Nullable List<SystemFontDescriptor> resolveAliasFamily(
            AliasSpec alias, List<AliasSpec> allAliases, Map<String, List<SystemFontDescriptor>> namedFaces) {
        String current = normalizeKey(alias.target());
        var seen = new LinkedHashSet<String>();
        seen.add(normalizeKey(alias.name()));
        while (seen.add(current)) {
            @Nullable var direct = namedFaces.get(current);
            if (direct != null) return direct;
            @Nullable String next = null;
            for (var candidate : allAliases) {
                if (normalizeKey(candidate.name()).equals(current)) {
                    next = normalizeKey(candidate.target());
                    break;
                }
            }
            if (next == null) return null;
            current = next;
        }
        return null;
    }

    /// Computes ordered BCP 47 preference tags for [locale].
    private static @Unmodifiable List<String> preferredLangTags(Locale locale) {
        var tags = new ArrayList<String>();
        String lang = locale.getLanguage().toLowerCase(Locale.ROOT);
        String script = locale.getScript().toLowerCase(Locale.ROOT);
        String country = locale.getCountry().toUpperCase(Locale.ROOT);
        if (lang.equals("zh")) {
            if (script.equals("hant") || script.isEmpty() && TRADITIONAL_ZH_REGIONS.contains(country)) {
                tags.add("zh-hant");
            } else {
                tags.add("zh-hans");
            }
        }
        if (!lang.isEmpty() && !script.isEmpty()) tags.add(lang + "-" + script);
        if (!lang.isEmpty() && !country.isEmpty()) tags.add(lang + "-" + country.toLowerCase(Locale.ROOT));
        if (!lang.isEmpty()) tags.add(lang);
        return List.copyOf(tags);
    }

    /// Checks whether a `fonts.xml` `lang` entry matches a requested tag.
    private static boolean matchesLangTag(String declared, String requested) {
        String d = declared.toLowerCase(Locale.ROOT);
        String r = requested.toLowerCase(Locale.ROOT);
        return d.equals(r) || d.startsWith(r + "-") || r.startsWith(d + "-");
    }

    /// Derives a human-readable family name for unnamed fallback blocks.
    private static String deriveFamilyName(FamilySpec family) {
        if (family.name() != null && !family.name().isBlank()) return family.name().strip();
        if (!family.fonts().isEmpty()) return inferFamilyFromFile(stripExtension(family.fonts().getFirst().fileName()));
        return "sans-serif";
    }

    /// Normalizes a family or alias key consistently.
    private static String normalizeKey(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    /// Parses an integer attribute or returns [fallback].
    private static int parseIntOrDefault(@Nullable String text, int fallback) {
        if (text == null || text.isBlank()) return fallback;
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /// Removes a font filename extension.
    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    /// Infers a clean family name from a font filename stem.
    private static String inferFamilyFromFile(String stem) {
        int dash = stem.indexOf('-');
        String base = dash > 0 ? stem.substring(0, dash) : stem;
        return base.isBlank() ? stem : base;
    }

    /// Infers a nominal CSS weight from a font filename stem.
    private static int inferWeight(String stem) {
        String lower = stem.toLowerCase(Locale.ROOT);
        if (lower.contains("thin")) return 100;
        if (lower.contains("extralight") || lower.contains("ultralight")) return 200;
        if (lower.contains("light")) return 300;
        if (lower.contains("medium")) return 500;
        if (lower.contains("semibold") || lower.contains("demibold")) return 600;
        if (lower.contains("extrabold") || lower.contains("ultrabold")) return 800;
        if (lower.contains("black") || lower.contains("heavy")) return 900;
        if (lower.contains("bold")) return 700;
        return 400;
    }

    /// Derives a readable family alias from well-known Android system font filenames.
    private static @Nullable String readableFamilyAlias(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.startsWith("robotomono")) return "Roboto Mono";
        if (lower.startsWith("roboto")) return "Roboto";
        if (lower.startsWith("notoserif")) return "Noto Serif";
        if (lower.startsWith("droidsansmono")) return "Droid Sans Mono";
        if (lower.startsWith("notosanscjk")) return "Noto Sans CJK";
        if (lower.startsWith("notocoloremoji")) return "Noto Color Emoji";
        return null;
    }

    /// Detects monospace families.
    private static boolean isMonospace(@Nullable String familyName, List<FontSpec> fonts) {
        if (familyName != null && familyName.toLowerCase(Locale.ROOT).contains("mono")) return true;
        return fonts.stream().anyMatch(f -> isMonospaceFile(f.fileName()));
    }

    /// Detects monospace font filenames.
    private static boolean isMonospaceFile(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).contains("mono");
    }

    /// Detects emoji families.
    private static boolean isEmoji(@Nullable String familyName, List<FontSpec> fonts) {
        if (familyName != null && familyName.toLowerCase(Locale.ROOT).contains("emoji")) return true;
        return fonts.stream().anyMatch(f -> isEmojiFile(f.fileName()));
    }

    /// Detects emoji font filenames.
    private static boolean isEmojiFile(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).contains("emoji");
    }
}
