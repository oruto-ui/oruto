package org.glavo.oruto.core.host;

import org.glavo.oruto.core.font.FontconfigParser;
import org.glavo.oruto.font.FontIndexCache;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.font.SystemFontDescriptor;
import org.glavo.oruto.spi.font.SystemFontProvider;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Recursively indexes directory fonts without retaining native handles.
@NotNullByDefault
public final class DirectorySystemFontProvider implements SystemFontProvider {
    /// Immutable face and alias snapshot.
    private final SystemFontCatalog catalog;

    /// Indexes caller-supplied roots without persistent state.
    public DirectorySystemFontProvider(Path... paths) {
        this(new FontIndexCache(null), paths);
    }

    /// Reuses the caller's cache, retaining only detached metadata.
    public DirectorySystemFontProvider(FontIndexCache cache, Path... paths) {
        this(cache, Map.of(), paths);
    }

    /// Excludes the last-resort diagnostic glyphs offered by macOS.
    private DirectorySystemFontProvider(FontIndexCache cache, Map<String, List<String>> links, Path... paths) {
        var fonts = cache.scan(paths).stream()
                .filter(e -> !e.familyName().replace(" ", "").equalsIgnoreCase("LastResort"))
                .map(e -> new SystemFontDescriptor(e.familyName(), Math.clamp(e.style().weightClass(), 1, 1000),
                        e.style().italic() || e.style().oblique(), e.style().monospace(), e.filePath(), e.faceIndex(),
                        e.unicodeRangeLo(), e.unicodeRangeHi(), e.codePageRange(), e.variable(), e.colorOutlines(),
                        e.colorBitmaps(), e.localizedFamilies())).toList();
        catalog = new SystemFontCatalog(fonts, links);
    }

    /// Discovers machine and user fonts with the default persistent index.
    public static DirectorySystemFontProvider systemDefault() {
        var cache = FontIndexCache.systemDefault();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        @Nullable String home = System.getProperty("user.home");
        var roots = defaultFontRoots(os, home).toArray(Path[]::new);
        if (os.startsWith("windows") || os.startsWith("mac") || os.contains("haiku")) {
            return new DirectorySystemFontProvider(cache, roots);
        }
        var config = new ArrayList<Path>();
        config.add(Path.of("/etc/fonts/fonts.conf"));
        config.add(Path.of("/etc/fonts/conf.d"));
        if (home != null) config.add(Path.of(home, ".config/fontconfig/fonts.conf"));
        return new DirectorySystemFontProvider(cache, FontconfigParser.parse(config.toArray(Path[]::new)), roots);
    }

    /// Returns the default system and user font directories without scanning their contents.
    public static @Unmodifiable List<Path> defaultFontRoots(String osName, @Nullable String home) {
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) return List.copyOf(SystemFontCatalog.windowsDirectories());
        var roots = new LinkedHashSet<Path>();
        if (os.contains("haiku")) {
            roots.add(Path.of("/boot/system/data/fonts/ttfonts"));
            roots.add(Path.of("/boot/system/data/fonts/otfonts"));
            roots.add(Path.of("/boot/system/non-packaged/data/fonts"));
            roots.add(Path.of("/boot/home/config/non-packaged/data/fonts"));
            if (home != null) roots.add(Path.of(home, "config/non-packaged/data/fonts"));
        } else if (os.startsWith("mac")) {
            roots.add(Path.of("/System/Library/Fonts"));
            roots.add(Path.of("/Library/Fonts"));
            if (home != null) roots.add(Path.of(home, "Library", "Fonts"));
        } else {
            roots.add(Path.of("/usr/share/fonts"));
            roots.add(Path.of("/usr/local/share/fonts"));
            if (home != null) {
                roots.add(Path.of(home, ".local/share/fonts"));
                roots.add(Path.of(home, ".fonts"));
            }
        }
        return List.copyOf(roots);
    }

    /// All discovered faces.
    @Override public @Unmodifiable List<SystemFontDescriptor> availableFonts() { return catalog.availableFonts(); }

    /// Finds canonical and localized family names.
    @Override public @Nullable SystemFontDescriptor match(String family, int weight, boolean italic) {
        return catalog.match(family, weight, italic);
    }

    /// Regional CJK preferences precede other CJK variants.
    @Override public @Unmodifiable List<SystemFontDescriptor> defaultFallbackChain(Locale locale) {
        return catalog.defaultFallbackChain(locale);
    }

    /// Ordered preferences collected from fontconfig aliases.
    @Override public @Unmodifiable Map<String, @Unmodifiable List<String>> familyFallbackLinks() {
        return catalog.familyFallbackLinks();
    }

    /// Local alias preferences followed by built-in defaults.
    @Override public @Unmodifiable List<String> genericFamilyFallbacks(String genericFamily, Locale locale) {
        return catalog.genericFamilyFallbacks(genericFamily, locale);
    }
}
