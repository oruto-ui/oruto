package org.glavo.oruto.example.gallery;
import org.glavo.oruto.core.font.WebFontFaceSource;
import org.glavo.oruto.font.FontStyle;
import org.glavo.oruto.font.UnicodeRangeSet;
import java.io.IOException;
import java.io.UncheckedIOException;

import org.glavo.oruto.core.font.SvgGlyphRendererProvider;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.host.DirectorySystemFontProvider;
import org.glavo.oruto.font.FontCollection;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.font.SystemFontDescriptor;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Window-local typography shared with popup and mirror presenters.
@NotNullByDefault
public final class DemoFonts implements AutoCloseable {
    /// Default specimen stack used before the user selects an explicit sample family.
    private static final @Unmodifiable List<String> DEFAULT_SPECIMEN_STACK =
            List.of("Segoe UI Variable", "Inter Variable", "system-ui");
    /// Default code editor monospace stack preferring popular coding ligature fonts.
    private static final @Unmodifiable List<String> DEFAULT_EDITOR_STACK =
            List.of("JetBrains Mono", "Cascadia Code", "Fira Code", "Consolas", "monospace", "system-ui");
    /// Known symbol and icon fonts whose ASCII code points map to dingbats or private-use glyphs.
    private static final @Unmodifiable Set<String> SYMBOL_FONT_PREFIXES = Set.of(
            "wingdings", "webdings", "symbol", "marlett", "mt extra", "hololens mdl2",
            "segoe mdl2", "segoe fluent icons", "bookshelf symbol", "ms outlook", "ms reference specialty");

    /// Source of a family in the font picker.
    @NotNullByDefault
    public enum FontOrigin {
        /// Supplied by the application.
        BUNDLED,
        /// Discovered through the host.
        SYSTEM,
        /// Imported by the user.
        CUSTOM
    }

    /// Aggregated entry for one discoverable family.
    @NotNullByDefault
    public record FontFamilyEntry(long id, String name, boolean variable, boolean color, FontOrigin origin, int faceCount) {
        /// Describes a system family or a user import.
        public FontFamilyEntry(long id, String name, boolean variable, boolean color, boolean custom, int faceCount) {
            this(id, name, variable, color, custom ? FontOrigin.CUSTOM : FontOrigin.SYSTEM, faceCount);
        }

        /// Whether the user imported this family.
        public boolean custom() { return origin == FontOrigin.CUSTOM; }

        /// Whether the application supplies this family.
        public boolean bundled() { return origin == FontOrigin.BUNDLED; }
    }

    /// Mutable accumulator used while merging individual faces into one family descriptor.
    @NotNullByDefault
    private static final class FamilyAccumulator {
        /// Canonical display family name.
        private final String name;
        /// Whether any face in the family exposes variable axes.
        private boolean variable;
        /// Whether any face in the family carries color outlines or bitmap strikes.
        private boolean color;
        /// Total number of discovered faces in this family.
        private int faceCount;

        /// Starts an empty accumulator for the given family name.
        private FamilyAccumulator(String name) {
            this.name = name;
        }

        /// Incorporates capability flags from one font face.
        private void merge(boolean faceVariable, boolean faceColor) {
            variable |= faceVariable;
            color |= faceColor;
            faceCount++;
        }

        /// Freezes the accumulated metadata into an immutable entry.
        private FontFamilyEntry toEntry(long id, FontOrigin origin) {
            return new FontFamilyEntry(id, name, variable, color, origin, faceCount);
        }
    }

    /// Keeps the initial faces behind locale-specific matches as more fonts become available.
    @NotNullByDefault
    private record MemoryFonts(@Unmodifiable List<String> names) implements SystemFontProvider {
        /// Browser fonts have no filesystem descriptors.
        @Override public @Unmodifiable List<SystemFontDescriptor> availableFonts() { return List.of(); }

        /// Only faces registered in memory participate in matching.
        @Override public @Nullable SystemFontDescriptor match(String familyName, int weight, boolean italic) {
            return null;
        }

        /// In-memory fallbacks are addressed by family name.
        @Override public @Unmodifiable List<SystemFontDescriptor> defaultFallbackChain(Locale locale) {
            return List.of();
        }

        /// Preserves the application fallback order for generic text families.
        @Override public @Unmodifiable List<String> genericFamilyFallbacks(String family, Locale locale) {
            var preferred = SystemFontCatalog.genericFamilies(family, locale);
            if (preferred.isEmpty()) return preferred;
            var all = new ArrayList<>(preferred);
            // Cluster matching needs the whole face, even when the first character is an ordinary digit.
            if (family.equals("emoji")) {
                all.add("Noto Emoji");
                all.add("Gallery Emoji");
            } else {
                all.addAll(names);
            }
            return List.copyOf(all);
        }
    }

    /// Backing font catalog provider retained for lazy family enumeration.
    private final SystemFontProvider provider;
    /// Lifetime of the window's mapped fonts and bitmap strikes.
    private final FontManager manager;
    /// Default chain for controls that shape text directly.
    private final FontFallbackChain chain;
    /// Monotonic identifier allocator for stable VirtualList keys.
    private long nextFamilyId;
    /// Cached deduplicated system font family catalog.
    private @Nullable @Unmodifiable List<FontFamilyEntry> systemFamilies;
    /// Application families in case-insensitive display order, including deferred assets.
    private final Map<String, FontFamilyEntry> bundledFamilies = new TreeMap<>();
    /// Runtime-loaded custom font families keyed by normalized family name.
    private final LinkedHashMap<String, FontFamilyEntry> customFamilies = new LinkedHashMap<>();

    /// Uses the standard directory catalog.
    public DemoFonts(ResourceLifecycleTracker tracker) { this(tracker, null); }

    /// Prefers the host's native family links when available.
    DemoFonts(ResourceLifecycleTracker tracker, @Nullable SystemFontProvider provider) {
        this.provider = provider == null ? DirectorySystemFontProvider.systemDefault() : provider;
        manager = new FontManager(this.provider, tracker);
        java.util.ServiceLoader.load(SvgGlyphRendererProvider.class).findFirst()
                .ifPresent(svgProvider -> manager.setSvgGlyphRenderer(svgProvider.create()));
        try {
            ensurePrimaryFace();
            manager.registerWebFont(new WebFontFaceSource("Noto Sans Mongolian",
                    new FontStyle(400, 5, false, false, false), UnicodeRangeSet.of(0x1800, 0x18af), 0,
                    DemoFonts::mongolianFont));
            chain = manager.resolveChain(List.of("system-ui"), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.getDefault());
        } catch (RuntimeException | Error failure) {
            manager.close();
            throw failure;
        }
    }

    /// Registers bundled faces in fallback order and lists them in the picker.
    public DemoFonts(@Unmodifiable List<FontFace> faces, ResourceLifecycleTracker tracker) {
        this(faces.stream().map(face -> Objects.requireNonNull(face.familyName())).toList(), faces, tracker);
        var grouped = new LinkedHashMap<String, FamilyAccumulator>();
        for (var face : faces) {
            collect(grouped, Objects.requireNonNull(face.familyName()), face.isVariable(),
                    face.hasColorArtwork());
        }
        addBundled(grouped);
    }

    /// Keeps a browser-selected primary face under the family name used by the local catalog.
    public DemoFonts(String family, FontFace face, ResourceLifecycleTracker tracker) {
        this(List.of(family), List.of(face), tracker);
    }

    /// Registers initial faces in fallback order, independent of later asynchronous reads.
    private DemoFonts(@Unmodifiable List<String> names, @Unmodifiable List<FontFace> faces,
                      ResourceLifecycleTracker tracker) {
        provider = new MemoryFonts(names);
        manager = new FontManager(provider, tracker);
        java.util.ServiceLoader.load(SvgGlyphRendererProvider.class).findFirst()
                .ifPresent(svgProvider -> manager.setSvgGlyphRenderer(svgProvider.create()));
        try {
            for (int i = 0; i < faces.size(); i++) manager.registerFace(names.get(i), faces.get(i));
            chain = manager.resolveChain(List.of("system-ui"), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.ROOT);
        } catch (RuntimeException | Error failure) {
            manager.close();
            throw failure;
        }
    }

    /// Builds a CSS-like UI family stack retaining system-ui fallback for multilingual coverage.
    static @Unmodifiable List<String> familyStack(@Nullable String primary) {
        if (primary == null || primary.isBlank() || "system-ui".equals(primary)) {
            return List.of("system-ui");
        }
        return List.of(primary, "system-ui");
    }

    /// Builds a specimen family stack preserving the default variable-font preference when unset.
    static @Unmodifiable List<String> specimenFamilyStack(@Nullable String primary) {
        if (primary == null || primary.isBlank()) {
            return DEFAULT_SPECIMEN_STACK;
        }
        return List.of(primary, "system-ui");
    }

    /// Builds a code editor stack preserving preferred monospace coding fonts when unset or generic.
    static @Unmodifiable List<String> editorFamilyStack(@Nullable String primary) {
        if (primary == null || primary.isBlank() || "monospace".equals(primary)) {
            return DEFAULT_EDITOR_STACK;
        }
        return List.of(primary, "monospace", "system-ui");
    }

    /// Returns whether a family name denotes a symbol/icon font that should be rendered in the UI font instead.
    static boolean isSymbolFont(@Nullable String familyName) {
        if (familyName == null || familyName.isBlank()) return false;
        String lower = familyName.strip().toLowerCase(Locale.ROOT);
        for (String prefix : SYMBOL_FONT_PREFIXES) {
            if (lower.startsWith(prefix)) return true;
        }
        return false;
    }

    /// Normalizes a family name for case-insensitive deduplication.
    static String familyKey(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }

    /// Adds one discoverable face to a catalog snapshot.
    private static void collect(Map<String, FamilyAccumulator> families, String name, boolean variable, boolean color) {
        String key = familyKey(name);
        if (key.isEmpty() || key.replace(" ", "").equals("lastresort")) return;
        families.computeIfAbsent(key, ignored -> new FamilyAccumulator(name.strip())).merge(variable, color);
    }

    /// Gives each family a stable row key for the lifetime of the snapshot.
    private @Unmodifiable List<FontFamilyEntry> snapshot(Map<String, FamilyAccumulator> families) {
        var sorted = new ArrayList<>(families.values());
        sorted.sort(Comparator.comparing(acc -> acc.name, String.CASE_INSENSITIVE_ORDER));
        var list = new ArrayList<FontFamilyEntry>(sorted.size());
        for (var acc : sorted) list.add(acc.toEntry(++nextFamilyId, FontOrigin.SYSTEM));
        return List.copyOf(list);
    }

    /// Groups one name per face without opening the associated font files.
    private static Map<String, FamilyAccumulator> groupNames(Collection<String> names) {
        var grouped = new LinkedHashMap<String, FamilyAccumulator>();
        for (String name : names) collect(grouped, name, false, false);
        return grouped;
    }

    /// Adds deferred application families while retaining the metadata of loaded faces.
    public synchronized void installBundledFamilies(Collection<String> names) {
        addBundled(groupNames(names));
    }

    /// Repeated declarations keep each family's original row key.
    private void addBundled(Map<String, FamilyAccumulator> grouped) {
        grouped.forEach((key, family) -> bundledFamilies.computeIfAbsent(key,
                _ -> family.toEntry(++nextFamilyId, FontOrigin.BUNDLED)));
    }

    /// Publishes one name per local face without opening any font data.
    public synchronized void installLocalFamilies(Collection<String> names) {
        systemFamilies = snapshot(groupNames(names));
    }

    /// Explicitly imported fonts take precedence over local faces with the same family name.
    synchronized boolean isCustomFamily(String name) {
        return customFamilies.containsKey(familyKey(name));
    }

    /// Selects the requested face from a browser file, which may contain an entire collection.
    static FontFace localFace(String postScriptName, byte[] bytes) {
        var collection = FontCollection.parse(MemorySegment.ofArray(bytes).asReadOnly());
        for (int i = 0; i < collection.faceCount(); i++) {
            var face = collection.face(i);
            if (collection.faceCount() == 1 || postScriptName.equals(face.postScriptName())) return face;
        }
        throw new IllegalArgumentException("Font collection does not contain the requested face");
    }

    /// Registers a local face under its browser family. The caller must leave the font bytes unchanged.
    public synchronized void registerLocalFace(String family, String postScriptName, byte[] bytes) {
        var face = localFace(postScriptName, bytes);
        manager.registerFace(family, face);
        updateLocalMetadata(family, face);
    }

    /// Adds capability flags that are unavailable until the file has been read.
    synchronized void updateLocalMetadata(String family, FontFace face) {
        boolean color = face.hasColorArtwork();
        if (systemFamilies != null && (face.isVariable() || color)) {
            systemFamilies = systemFamilies.stream().map(entry -> entry.name().equalsIgnoreCase(family)
                    ? new FontFamilyEntry(entry.id(), entry.name(), face.isVariable(), color, false, entry.faceCount())
                    : entry).toList();
        }
    }

    /// Imports take precedence over system families, which in turn shadow bundled names.
    public synchronized @Unmodifiable List<FontFamilyEntry> catalog() {
        @Nullable var cached = systemFamilies;
        if (cached == null) {
            var grouped = new LinkedHashMap<String, FamilyAccumulator>();
            for (var font : provider.availableFonts()) {
                collect(grouped, font.familyName(), font.variable(), font.isColor());
            }
            cached = snapshot(grouped);
            systemFamilies = cached;
        }
        if (customFamilies.isEmpty() && bundledFamilies.isEmpty()) return cached;
        var merged = new LinkedHashMap<>(customFamilies);
        for (var entry : cached) merged.putIfAbsent(familyKey(entry.name()), entry);
        bundledFamilies.forEach(merged::putIfAbsent);
        return List.copyOf(merged.values());
    }

    /// Reads and registers a local font file (TTF, OTF, TTC, OTC, WOFF, or WOFF2) without locking it on disk.
    @Unmodifiable List<String> loadFontFile(Path file) throws IOException {
        @Nullable var fileName = file.getFileName();
        return loadFontBytes(Files.readAllBytes(file), fileName == null ? "Custom Font" : fileName.toString());
    }

    /// Registers the faces and makes them available in the window's picker.
    public @Unmodifiable List<String> loadFontBytes(byte[] bytes, String fallbackName) {
        var collection = FontCollection.parse(MemorySegment.ofArray(bytes));
        var discovered = new LinkedHashMap<String, FamilyAccumulator>();
        for (int i = 0; i < collection.faceCount(); i++) {
            var face = collection.face(i);
            @Nullable String rawName = face.familyName();
            String family = rawName == null || rawName.isBlank() ? fallbackName : rawName.strip();
            var acc = discovered.computeIfAbsent(family, FamilyAccumulator::new);
            acc.merge(face.isVariable(), face.hasColorArtwork());
        }
        manager.registerFontBytes(bytes);
        synchronized (this) {
            for (var entry : discovered.entrySet()) {
                String key = familyKey(entry.getKey());
                @Nullable var existing = customFamilies.get(key);
                var acc = entry.getValue();
                if (existing != null) {
                    customFamilies.put(key, new FontFamilyEntry(existing.id(), acc.name,
                            existing.variable() || acc.variable, existing.color() || acc.color,
                            true, existing.faceCount() + acc.faceCount));
                } else {
                    customFamilies.put(key, acc.toEntry(++nextFamilyId, FontOrigin.CUSTOM));
                }
            }
        }
        return List.copyOf(discovered.keySet());
    }

    /// Loads the OFL fallback only on a matching character missing from earlier families.
    private static MemorySegment mongolianFont() {
        try (var stream = DemoFonts.class.getResourceAsStream("fonts/NotoSansMongolian-Regular.ttf")) {
            if (stream == null) throw new IllegalStateException("Missing Mongolian font resource");
            return MemorySegment.ofArray(stream.readAllBytes()).asReadOnly();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Keeps the demo usable on systems without any readable fonts.
    private void ensurePrimaryFace() {
        try {
            manager.resolveChain(List.of("system-ui"), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.getDefault());
        } catch (IllegalStateException unavailable) {
            manager.registerFace("Oruto Placeholder", fallback());
        }
    }

    /// Reuses the emergency face on machines without an installed system font.
    public FontFallbackChain chain(Locale locale) {
        return chain(locale, null);
    }

    /// Resolves a UI fallback chain preferring the selected family while preserving system-ui fallback.
    FontFallbackChain chain(Locale locale, @Nullable String primaryFamily) {
        try {
            return manager.resolveChain(familyStack(primaryFamily), 400, FontSlant.NORMAL, FontSynthesis.ALL, locale);
        } catch (IllegalStateException unavailable) {
            if (primaryFamily != null && !primaryFamily.isBlank() && !"system-ui".equals(primaryFamily)) {
                try {
                    return manager.resolveChain(List.of("system-ui"), 400, FontSlant.NORMAL, FontSynthesis.ALL, locale);
                } catch (IllegalStateException ignored) {
                    return chain;
                }
            }
            return chain;
        }
    }

    /// Resolves a code editor fallback chain preferring the selected family or default coding monospace fonts.
    FontFallbackChain editorChain(Locale locale, @Nullable String primaryFamily) {
        try {
            return manager.resolveChain(editorFamilyStack(primaryFamily), 400, FontSlant.NORMAL, FontSynthesis.ALL, locale);
        } catch (IllegalStateException unavailable) {
            return chain(locale);
        }
    }

    /// Style-aware family and glyph resolver.
    public FontManager manager() { return manager; }

    /// Font stack for legacy controls.
    public FontFallbackChain chain() { return chain; }

    /// Composes ordinary application images with color emoji.
    public SceneRenderResources resources(ImageResourceResolver images) {
        return new SceneRenderResources(manager.composeImageResolver(images), manager.outlineResolver(), manager.colorResolver());
    }

    /// Called after the last presenter stops.
    @Override public void close() { manager.close(); }

    /// Small built-in block alphabet for systems with no accessible UI font.
    public static FontFace fallback() {
        String alphabet = "? ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789:-./";
        String[] rows = {
                "72102", "00000", "25755", "65656", "34443", "65556", "74647", "74644",
                "34553", "55755", "72227", "11152", "55655", "44447", "57755", "57775",
                "25552", "65644", "25573", "65655", "34216", "72222", "55557", "55552",
                "55775", "55255", "55222", "71247", "75557", "26227", "71247", "71217",
                "55711", "74617", "24757", "71122", "75757", "75712", "02020", "00700",
                "00002", "11244"
        };
        int n = rows.length;
        var cmap = ByteBuffer.allocate(274).putInt(1).putInt(0x10000).putInt(12).putInt(262);
        var cff = ByteBuffer.allocate(8192);
        cff.put(new byte[] {1,0,4,1,0,1,1,1,2,65,0,1,1,1,3,(byte)160,17,0,0,0,0});
        cff.putShort((short)n).put((byte)2);
        int offsets = cff.position(), start = offsets+2*(n+1);
        cff.position(start);
        for (int i = 0; i < n; i++) {
            char ch = alphabet.charAt(i);
            cmap.put(18+ch,(byte)i).put(18+Character.toLowerCase(ch),(byte)i);
            cff.putShort(offsets+2*i,(short)(cff.position()-start+1));
            int x = 0, y = 0;
            for (int row = 0; row < 5; row++) for (int col = 0; col < 3; col++) {
                if (((rows[i].charAt(row)-'0') & (4 >> col)) == 0) continue;
                int left = 50+col*150, bottom = (4-row)*150;
                cff.put((byte)28).putShort((short)(left-x)).put((byte)28).putShort((short)(bottom-y)).put((byte)21);
                cff.put(new byte[] {(byte)247,42,(byte)247,42,(byte)251,42,6});
                x = left;
                y = bottom+150;
            }
            cff.put((byte)14);
        }
        cff.putShort(offsets+2*n,(short)(cff.position()-start+1));
        var tables = new TreeMap<String,byte[]>();
        tables.put("CFF ", Arrays.copyOf(cff.array(),cff.position()));
        tables.put("cmap", cmap.array());
        tables.put("head", ByteBuffer.allocate(54).putShort(18,(short)1000).putInt(40,500<<16|750).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(4,800<<16|0xff38).putShort(34,(short)1).array());
        tables.put("hmtx", ByteBuffer.allocate(2*n+2).putInt(600<<16).array());
        tables.put("maxp", ByteBuffer.allocate(6).putInt(0x5000).putShort((short)n).array());
        var b = ByteBuffer.allocate(10000).putInt(0x4f54544f).putShort((short)6).position(12);
        int offset = 108;
        for (var entry : tables.entrySet()) {
            b.putInt(TableTag.of(entry.getKey()).value()).putInt(0).putInt(offset).putInt(entry.getValue().length);
            b.put(offset,entry.getValue());
            offset += (entry.getValue().length+3)&~3;
        }
        return FontFace.parse(MemorySegment.ofArray(b.array()));
    }
}
