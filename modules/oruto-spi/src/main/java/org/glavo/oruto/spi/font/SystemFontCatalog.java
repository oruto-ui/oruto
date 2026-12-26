package org.glavo.oruto.spi.font;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A detached font snapshot searchable by canonical or localized family names.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SystemFontCatalog implements SystemFontProvider {
    /// All faces, in discovery order.
    private final @Unmodifiable List<SystemFontDescriptor> fonts;
    /// Canonical and localized names share the same slant and weight matching rules.
    private final @Unmodifiable Map<String, @Unmodifiable List<SystemFontDescriptor>> families;
    /// Regions using Traditional Chinese script by default.
    private static final @Unmodifiable Set<String> TRADITIONAL_ZH_REGIONS = Set.of("TW", "HK", "MO");
    /// Host fallback links preserving caller-supplied key casing.
    private final @Unmodifiable Map<String, @Unmodifiable List<String>> links;
    /// Normalized lookup index over host fallback links.
    private final @Unmodifiable Map<String, @Unmodifiable List<String>> normalizedLinks;

    /// Copies metadata and links without opening font files.
    public SystemFontCatalog(List<SystemFontDescriptor> fonts, Map<String, List<String>> links) {
        this.fonts = List.copyOf(fonts);
        var index = new LinkedHashMap<String, List<SystemFontDescriptor>>();
        for (var font : this.fonts) {
            var canonical = key(font.familyName());
            index.computeIfAbsent(canonical, ignored -> new ArrayList<>()).add(font);
            for (var alias : font.aliases()) {
                var normalized = key(alias);
                if (!normalized.isEmpty() && !canonical.equals(normalized)) {
                    index.computeIfAbsent(normalized, ignored -> new ArrayList<>()).add(font);
                }
            }
        }
        index.replaceAll((k, v) -> List.copyOf(v));
        families = Collections.unmodifiableMap(index);
        var copy = new LinkedHashMap<String, List<String>>();
        var normLinks = new LinkedHashMap<String, List<String>>();
        links.forEach((k, v) -> {
            var immutable = List.copyOf(v);
            copy.put(k, immutable);
            normLinks.putIfAbsent(key(k), immutable);
        });
        this.links = Collections.unmodifiableMap(copy);
        this.normalizedLinks = Collections.unmodifiableMap(normLinks);
    }

    /// Windows font roots shared by registry-backed and directory-only discovery.
    public static @Unmodifiable List<Path> windowsDirectories() {
        var roots = new ArrayList<Path>();
        @Nullable String system = System.getenv("WINDIR");
        if (system == null || system.isBlank()) system = System.getenv("SystemRoot");
        @Nullable String user = System.getenv("LOCALAPPDATA");
        if (system != null && !system.isBlank()) roots.add(Path.of(system, "Fonts"));
        if (user != null && !user.isBlank()) roots.add(Path.of(user, "Microsoft", "Windows", "Fonts"));
        return List.copyOf(roots);
    }

    /// All faces, in discovery order.
    @Override public @Unmodifiable List<SystemFontDescriptor> availableFonts() { return fonts; }

    /// Locale-independent normalized family key.
    private static String key(String name) {
        return Normalizer.normalize(name.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /// Prefers exact slant, then nearest weight.
    @Override public @Nullable SystemFontDescriptor match(String familyName, int weight, boolean italic) {
        var candidates = families.get(key(familyName));
        if (candidates == null || candidates.isEmpty()) return null;
        SystemFontDescriptor best = candidates.getFirst();
        int bestSlant = best.italic() == italic ? 0 : 1;
        long bestDiff = Math.abs((long) best.weight() - weight);
        for (int i = 1; i < candidates.size(); i++) {
            var f = candidates.get(i);
            int slant = f.italic() == italic ? 0 : 1;
            long diff = Math.abs((long) f.weight() - weight);
            if (slant < bestSlant || slant == bestSlant && diff < bestDiff) {
                best = f;
                bestSlant = slant;
                bestDiff = diff;
            }
        }
        return best;
    }

    /// Host-specific fallback links, preserving preference order.
    @Override public @Unmodifiable Map<String, @Unmodifiable List<String>> familyFallbackLinks() { return links; }

    /// Selects regional CJK forms before the generic default, honoring explicit script tags.
    private static @Unmodifiable List<String> regional(Locale locale) {
        return switch (locale.getLanguage()) {
            case "zh" -> locale.getScript().equals("Hant") || locale.getScript().isEmpty()
                    && TRADITIONAL_ZH_REGIONS.contains(locale.getCountry())
                    ? List.of("Microsoft JhengHei UI", "Microsoft JhengHei", "PingFang TC", "PingFang HK",
                            "Noto Sans CJK TC", "Source Han Sans TC", "MingLiU")
                    : List.of("Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC", "Noto Sans CJK SC",
                            "Source Han Sans SC", "WenQuanYi Micro Hei", "SimSun");
            case "ja" -> List.of("Yu Gothic UI", "Meiryo", "Hiragino Sans", "Noto Sans CJK JP", "Yu Gothic");
            case "mn" -> locale.getScript().equals("Mong")
                    ? List.of("Mongolian Baiti", "Noto Sans Mongolian", "Mongolian White") : List.of();
            case "ko" -> List.of("Malgun Gothic", "Apple SD Gothic Neo", "Noto Sans CJK KR");
            default -> List.of();
        };
    }

    /// Built-in preferences for a CSS generic family.
    public static @Unmodifiable List<String> genericFamilies(String genericFamily, Locale locale) {
        var names = new ArrayList<String>();
        switch (key(genericFamily)) {
            case "system-ui", "sans-serif" -> {
                names.addAll(regional(locale));
                names.addAll(List.of("Segoe UI Variable", "Segoe UI Variable Text", "Segoe UI", "SF Pro",
                        "Helvetica Neue", "Cantarell", "Noto Sans", "Arial", "DejaVu Sans", "Liberation Sans"));
            }
            case "serif" -> names.addAll(List.of("Times New Roman", "Times", "Noto Serif", "DejaVu Serif", "Liberation Serif"));
            case "monospace" -> names.addAll(List.of("Consolas", "Menlo", "Noto Sans Mono", "DejaVu Sans Mono", "Liberation Mono"));
            case "emoji" -> names.addAll(List.of("Segoe UI Emoji", "Apple Color Emoji", "Noto Color Emoji", "Twemoji Mozilla"));
            default -> { return List.of(); }
        }
        return List.copyOf(names);
    }

    /// Host aliases take priority over built-in generic fallbacks.
    @Override public @Unmodifiable List<String> genericFamilyFallbacks(String genericFamily, Locale locale) {
        var names = new LinkedHashSet<>(normalizedLinks.getOrDefault(key(genericFamily), List.of()));
        names.addAll(genericFamilies(genericFamily, locale));
        return List.copyOf(names);
    }

    /// Prefers locale defaults, then one regular face per remaining family with emoji last.
    @Override public @Unmodifiable List<SystemFontDescriptor> defaultFallbackChain(Locale locale) {
        var order = new LinkedHashSet<>(genericFamilyFallbacks("system-ui", locale));
        order.addAll(genericFamilyFallbacks("sans-serif", locale));
        var emoji = new LinkedHashSet<>(genericFamilyFallbacks("emoji", locale));
        for (var font : fonts) {
            var name = font.familyName();
            if (key(name).contains("emoji")) emoji.add(name);
            else order.add(name);
        }
        order.addAll(emoji);
        var result = new LinkedHashSet<SystemFontDescriptor>();
        for (var name : order) {
            @Nullable var font = match(name, 400, false);
            if (font != null) result.add(font);
        }
        return List.copyOf(result);
    }
}
