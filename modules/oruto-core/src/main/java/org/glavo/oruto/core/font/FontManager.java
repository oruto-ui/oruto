package org.glavo.oruto.core.font;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.GlyphColorResolver;
import org.glavo.oruto.spi.font.*;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.core.host.DirectorySystemFontProvider;
import org.glavo.oruto.text.*;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntConsumer;

/// Shared application and system font catalog. Close after the last layout and render
/// consumers finish using its borrowed faces, fallback chains and glyph resolvers.
@NotNullByDefault
public final class FontManager implements AutoCloseable {
    /// Identities remain unique across window and renderer caches.
    static final AtomicLong NEXT_ID = new AtomicLong(1L << 40);

    /// A collection shares one mapping across all its indexed faces.
    @NotNullByDefault
    private record Location(Path file, int index) {}

    /// A registered design includes its stable scene identity.
    @NotNullByDefault
    private record Loaded(FontResourceId id, FontFace face) {}

    /// Discovery data usable before opening the face.
    @NotNullByDefault
    private record Candidate(String family, int weight, boolean italic, boolean variable, boolean color,
                             long low, long high, @Nullable Location location, @Nullable Loaded bundled) {}

    /// Rounded CSS matching inputs.
    @NotNullByDefault
    private record Request(@Unmodifiable List<String> families, int weight, FontSlant slant,
                           FontSynthesis synthesis, Locale locale, float stretch, float opticalSize) {}

    /// System rules for the current host.
    private final SystemFontProvider provider;
    /// Optional owner of scene and in-flight leases.
    private final @Nullable ResourceLifecycleTracker tracker;
    /// Created on first file mapping so in-memory catalogs need no native storage.
    private @Nullable Arena arena;
    /// Lifecycle independent of whether any files were mapped.
    private boolean closed;
    /// Shared directory views of mapped collections.
    private final Map<Path, FontCollection> files = new HashMap<>();
    /// Parsed designs, including failed lookups after a file disappears.
    private final Map<Location, @Nullable Loaded> parsed = new HashMap<>();
    /// Ordered last-resort search space.
    private final List<Candidate> catalog = new ArrayList<>();
    /// Localized names share the same candidates.
    private final Map<String, List<Candidate>> families = new HashMap<>();
    /// Normalized family links supplied by the host.
    private final Map<String, @Unmodifiable List<String>> links = new HashMap<>();
    /// Recently used family, style and language combinations.
    private final LinkedHashMap<Request, FontFallbackChain> chains = new LinkedHashMap<>(32, .75f, true);
    /// Renderer-facing resources for loaded faces.
    private final FontArtwork artwork = new FontArtwork();
    /// Opened slices never enter unrestricted system fallback.
    private final Map<String, List<WebFontFaceSource>> web = new LinkedHashMap<>();
    private final Map<WebFontFaceSource, Loaded> slices = new IdentityHashMap<>();
    /// Blank line metrics when the catalog contains only CSS slices.
    private @Nullable FontEntry missing;
    /// Receives uncached misses after synchronous fallback is exhausted.
    private @Nullable IntConsumer missingGlyphListener;

    /// Revision of inputs that determine fallback chains.
    private long revision;

    /// Identifies the current font selection rules for retained layouts.
    /// A new revision takes effect on the next measurement.
    public synchronized long revision() {
        return revision;
    }

    /// Discards resolved chains when their inputs change.
    private void invalidateChains() {
        chains.clear();
        revision++;
    }

    /// Reports missing code points synchronously during layout. Pass `null` to stop reporting.
    /// Schedule font loading for later. The listener must not resolve fonts or modify this manager.
    /// Existing chains retain their cached misses. Resolve a new chain after registering a face.
    public synchronized void onMissingGlyph(@Nullable IntConsumer listener) {
        ensureOpen();
        if (missingGlyphListener == listener) return;
        missingGlyphListener = listener;
        invalidateChains();
    }

    /// Registers metadata only. A matching character opens the source at most once.
    public synchronized void registerWebFont(WebFontFaceSource source) {
        ensureOpen();
        web.computeIfAbsent(key(source.familyName()), ignored -> new ArrayList<>()).addFirst(source);
        invalidateChains();
    }

    /// Preserves CSS family order when multiple lazy families precede the same installed face.
    @NotNullByDefault
    private record Slice(WebFontFaceSource source, int precedingFaces) {}

    /// Checks coverage before opening any source and shares instances across adjacent clusters.
    private synchronized @Nullable FontEntry slice(List<Slice> sources, List<FontEntry> fixed, Request request,
            Map<FontResourceId, FontEntry> entries, int cp) {
        ensureOpen();
        int checked = 0;
        for (var slice : sources) {
            var source = slice.source;
            var range = source.unicodeRange();
            if (range != null && !range.contains(cp)) continue;
            while (checked < slice.precedingFaces)
                if (fixed.get(checked++).face().glyphId(cp) != 0) return null;
            var loaded = slices.computeIfAbsent(source, s -> own(FontFace.parse(s.supplier().get(), s.faceIndex())));
            if (loaded.face.glyphId(cp) != 0)
                return entries.computeIfAbsent(loaded.id, ignored -> instance(loaded, request));
        }
        return null;
    }

    /// Uses the platform's conventional font directories.
    public static FontManager systemDefault() {
        return new FontManager(DirectorySystemFontProvider.systemDefault());
    }

    /// Builds the catalog without opening face data.
    public FontManager(SystemFontProvider provider) { this(provider, null); }

    /// Keeps registered resources pinned through this manager's lifetime.
    public FontManager(SystemFontProvider provider, @Nullable ResourceLifecycleTracker tracker) {
        this.provider = Objects.requireNonNull(provider);
        this.tracker = tracker;
        provider.familyFallbackLinks().forEach((name, list) -> links.put(key(name), List.copyOf(list)));
        for (var d : provider.availableFonts()) {
            var location = new Location(d.filePath().toAbsolutePath().normalize(), d.faceIndex());
            index(new Candidate(d.familyName(), d.weight(), d.italic(), d.variable(), d.isColor(),
                    d.unicodeRangeLo(), d.unicodeRangeHi(), location, null), d.aliases());
        }
    }

    /// Family names are matched independently of the display locale.
    private static String key(String name) {
        return Normalizer.normalize(name.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /// Adds each distinct spelling once, favoring application faces on ties.
    private void index(Candidate face, @Unmodifiable List<String> aliases) {
        if (key(face.family).replace(" ", "").equals("lastresort")) return;
        var names = new LinkedHashSet<String>();
        names.add(key(face.family));
        for (var alias : aliases) names.add(key(alias));
        if (face.bundled == null) catalog.add(face);
        else catalog.addFirst(face);
        for (String name : names) {
            var list = families.computeIfAbsent(name, ignored -> new ArrayList<>());
            if (face.bundled == null) list.add(face);
            else list.addFirst(face);
        }
        invalidateChains();
    }

    /// Registers a borrowed, immutable face using its typographic family.
    public FontResourceId registerFace(FontFace face) {
        return registerFace(Objects.requireNonNullElse(face.familyName(), "Application"), face);
    }

    /// Supplies an application family for fonts without a name table.
    public synchronized FontResourceId registerFace(String family, FontFace face) {
        ensureOpen();
        if (family.isBlank()) throw new IllegalArgumentException("Missing font family");
        return register(family, own(face));
    }

    /// Adds an already opened design to the application family index.
    private FontResourceId register(String family, Loaded loaded) {
        var face = loaded.face;
        var style = face.style();
        index(new Candidate(family, style.weightClass(), style.italic() || style.oblique(), face.isVariable(),
                face.hasColorArtwork(), face.unicodeRangeLo(), face.unicodeRangeHi(),
                null, loaded), face.localizedFamilies());
        return loaded.id;
    }

    /// Registers every face from an immutable copy of the supplied bytes.
    public synchronized @Unmodifiable List<FontResourceId> registerFontBytes(byte[] bytes) {
        ensureOpen();
        return register(FontCollection.parse(MemorySegment.ofArray(bytes.clone())));
    }

    /// Registers every face from a shared read-only file mapping.
    public synchronized @Unmodifiable List<FontResourceId> registerFontFile(Path file) throws IOException {
        ensureOpen();
        var path = file.toAbsolutePath().normalize();
        var collection = collection(path);
        var ids = new ArrayList<FontResourceId>();
        for (int i = 0; i < collection.faceCount(); i++) {
            var loaded = parsed.computeIfAbsent(new Location(path, i), location -> own(collection.face(location.index)));
            if (catalog.stream().noneMatch(candidate -> candidate.bundled == loaded)) {
                register(Objects.requireNonNullElse(loaded.face.familyName(), "Application"), loaded);
            }
            ids.add(loaded.id);
        }
        return List.copyOf(ids);
    }

    /// Returns application identities in directory order.
    private @Unmodifiable List<FontResourceId> register(FontCollection collection) {
        var ids = new ArrayList<FontResourceId>();
        for (int i = 0; i < collection.faceCount(); i++) ids.add(registerFace(collection.face(i)));
        return List.copyOf(ids);
    }

    /// Shares a mapping among all readers, including asynchronous mirror presenters.
    private FontCollection collection(Path file) throws IOException {
        @Nullable var cached = files.get(file);
        if (cached != null) return cached;
        MemorySegment data;
        try (var channel = FileChannel.open(file, StandardOpenOption.READ)) {
            if (arena == null) arena = Arena.ofShared();
            data = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size(), arena);
        } catch (UnsupportedOperationException unsupported) {
            data = MemorySegment.ofArray(Files.readAllBytes(file));
        }
        var result = FontCollection.parse(data);
        files.put(file, result);
        return result;
    }

    /// Assigns an id once, retaining a catalog pin across idle periods.
    private Loaded own(FontFace face) {
        var id = new FontResourceId(NEXT_ID.getAndIncrement());
        artwork.add(id, face);
        if (tracker != null) {
            var resource = ResourceKey.of(id);
            tracker.registerBorrowed(resource, () -> {});
            tracker.pin(resource);
        }
        return new Loaded(id, face);
    }

    /// Stale metadata and unsupported system fonts do not interrupt fallback.
    private @Nullable Loaded open(Candidate candidate) {
        if (candidate.bundled != null) return candidate.bundled;
        var location = Objects.requireNonNull(candidate.location);
        if (parsed.containsKey(location)) return parsed.get(location);
        try {
            var result = own(collection(location.file).face(location.index));
            parsed.put(location, result);
            return result;
        } catch (IOException | FontException | IndexOutOfBoundsException | SecurityException unavailable) {
            parsed.put(location, null);
            return null;
        }
    }

    /// Resolves a language-sensitive family stack with independently matched fallback designs.
    public synchronized FontFallbackChain resolveChain(List<String> names, float weight, FontSlant slant,
                                                        FontSynthesis synthesis, Locale locale) {
        return resolveChain(names, weight, slant, synthesis, locale, 100, 14, false);
    }

    /// Matches width before slant and weight, optionally binding the design size.
    public synchronized FontFallbackChain resolveChain(List<String> names, float weight, FontSlant slant,
            FontSynthesis synthesis, Locale locale, float stretch, float fontSize, boolean opticalSizing) {
        ensureOpen();
        if (!(stretch >= 50 && stretch <= 200 && fontSize > 0 && Float.isFinite(fontSize)))
            throw new IllegalArgumentException("Invalid font width or size");
        if (!Float.isFinite(weight)) throw new IllegalArgumentException("Invalid font weight");
        var request = new Request(List.copyOf(names), Math.clamp(Math.round(weight), 1, 1000),
                Objects.requireNonNull(slant), Objects.requireNonNull(synthesis), Objects.requireNonNull(locale),
                stretch, opticalSizing ? fontSize : 0);
        @Nullable var cached = chains.get(request);
        if (cached != null) return cached;
        var chain = resolve(request);
        if (chains.size() >= 128) chains.pollFirstEntry();
        chains.put(request, chain);
        return chain;
    }

    /// Uses portable generic lists for providers that only expose a filesystem catalog.
    private @Unmodifiable List<String> generic(String name, Locale locale) {
        var names = provider.genericFamilyFallbacks(name, locale);
        return names.isEmpty() ? SystemFontCatalog.genericFamilies(name, locale) : names;
    }

    /// Expands named links with cycle detection.
    private void expand(String name, Set<String> order) {
        String normalized = key(name);
        if (!order.add(normalized)) return;
        for (String link : links.getOrDefault(normalized, List.of())) expand(link, order);
    }

    /// Preserves CSS family priority and avoids opening unrelated catalog entries.
    private FontFallbackChain resolve(Request request) {
        var order = new LinkedHashSet<String>();
        for (String name : request.families) {
            expand(name, order);
            for (String fallback : generic(key(name), request.locale)) expand(fallback, order);
        }
        var entries = new LinkedHashMap<FontResourceId, FontEntry>();
        var preferred = new ArrayList<Slice>();
        var fallback = new ArrayList<Slice>();
        var ranked = new LinkedHashMap<String, List<WebFontFaceSource>>();
        web.forEach((family, group) -> {
            var sources = new ArrayList<>(group);
            sources.sort(Comparator.comparingLong(s -> rank(s.style(), request)));
            ranked.put(family, sources);
        });
        for (String name : order) {
            for (var source : ranked.getOrDefault(name, List.of()))
                preferred.add(new Slice(source, entries.size()));
            ranked.remove(name);
            addFamily(name, request, entries);
        }
        for (var group : ranked.values())
            for (var source : group) fallback.add(new Slice(source, 0));
        if (entries.isEmpty()) {
            for (var d : provider.defaultFallbackChain(request.locale)) {
                addFamily(key(d.familyName()), request, entries);
                if (!entries.isEmpty()) break;
            }
            for (var candidate : catalog) {
                if (!entries.isEmpty()) break;
                addFamily(key(candidate.family), request, entries);
            }
        }
        if (entries.isEmpty()) {
            if (web.isEmpty()) throw new IllegalStateException("No usable font found");
            if (missing == null) missing = new FontEntry(new FontResourceId(NEXT_ID.getAndIncrement()),
                    FontFace.missingGlyphFace());
            entries.put(missing.id(), missing);
        }
        for (String name : generic("emoji", request.locale)) {
            addFamily(key(name), request, entries);
            if (entries.values().stream().anyMatch(FontManager::color)) break;
        }
        if (entries.values().stream().noneMatch(FontManager::color)) {
            for (var c : catalog) {
                if (!c.color) continue;
                @Nullable var loaded = open(c);
                if (loaded == null) continue;
                entries.putIfAbsent(loaded.id, instance(loaded, request));
                break;
            }
        }
        // Reuse the same entry for adjacent discoveries so shaping can span the whole run.
        var fixed = List.copyOf(entries.values());
        return new FontFallbackChain(fixed, (cp, emoji) -> {
            var found = fallback.isEmpty() ? null : slice(fallback, fixed, request, entries, cp);
            return found != null ? found : discover(request, entries, fixed, cp, emoji);
        }, preferred.isEmpty() ? null : (cp, emoji) -> slice(preferred, fixed, request, entries, cp));
    }

    /// A font may contain both vector and bitmap color glyphs.
    private static boolean color(FontEntry entry) {
        return entry.face().hasColorArtwork();
    }

    /// Ranks width, slant and weight from catalog metadata before opening any face file.
    private void addFamily(String name, Request request, Map<FontResourceId, FontEntry> entries) {
        @Nullable var group = families.get(name);
        if (group == null) return;
        var sorted = new ArrayList<>(group);
        sorted.sort(Comparator.comparingLong(c -> rankMetadata(c, request)));
        @Nullable Loaded bestLoaded = null;
        long bestRank = Long.MAX_VALUE;
        for (var candidate : sorted) {
            long metaRank = rankMetadata(candidate, request);
            boolean alreadyOpen = candidate.bundled != null
                    || (candidate.location != null && parsed.containsKey(candidate.location));
            // Only probe variable or already-opened candidates when a metadata winner is not an exact match.
            if (bestLoaded != null && !candidate.variable && !alreadyOpen && metaRank >= bestRank) {
                continue;
            }
            if (bestLoaded != null && bestRank == 0L) {
                break;
            }
            @Nullable var loaded = open(candidate);
            if (loaded == null) continue;
            long actualRank = rankLoaded(loaded, candidate, request);
            if (actualRank < bestRank) {
                bestRank = actualRank;
                bestLoaded = loaded;
            }
            // Stop immediately once an exact static match is opened (unless a variable tie-break exists ahead).
            if (actualRank == 0L) break;
            if (!candidate.variable && metaRank == 1L && bestRank == 1L) {
                // Keep scanning only if a variable candidate could achieve an exact variable axis match.
                boolean hasVariable = false;
                for (var other : sorted) {
                    if (other.variable && other != candidate) {
                        hasVariable = true;
                        break;
                    }
                }
                if (!hasVariable) break;
            }
        }
        if (bestLoaded != null) {
            var chosen = bestLoaded;
            entries.computeIfAbsent(chosen.id, ignored -> instance(chosen, request));
        }
    }

    /// In the 400–500 interval CSS searches toward 500 first, then lighter, then heavier.
    private static int weightRank(int weight, int target) {
        if (target < 400) return weight <= target ? target - weight : 1000 + weight - target;
        if (target > 500) return weight >= target ? weight - target : 1000 + target - weight;
        if (weight >= target && weight <= 500) return weight - target;
        return weight < target ? 1000 + target - weight : 2000 + weight - target;
    }

    /// Ranks an alternate slanted design ahead of synthesizing a new one.
    private static int slantRank(FontSlant actual, FontSlant requested) {
        if (actual == requested) return 0;
        if (requested == FontSlant.NORMAL) return actual == FontSlant.OBLIQUE ? 1 : 2;
        return actual == FontSlant.NORMAL ? 2 : 1;
    }

    /// Ranks a candidate strictly from discovery metadata without opening or mapping its font file.
    private static long rankMetadata(Candidate c, Request request) {
        var slant = c.italic ? FontSlant.ITALIC : FontSlant.NORMAL;
        return distance(request, 100f, slant, c.weight, false);
    }

    /// Refines rank using parsed face style and variation axes for an already-opened candidate.
    private static long rankLoaded(Loaded loaded, Candidate c, Request request) {
        int weight = c.weight;
        var slant = c.italic ? FontSlant.ITALIC : FontSlant.NORMAL;
        boolean variableMatch = false;
        var face = loaded.face;
        float width = width(face.style());
        if (face.style().oblique()) slant = FontSlant.OBLIQUE;
        for (var axis : face.variationAxes()) {
            if (axis.tag().equals(VariationAxis.WDTH))
                width = Math.clamp(request.stretch, axis.minValue(), axis.maxValue());
            if (axis.tag().equals(VariationAxis.WGHT)) {
                weight = Math.round(Math.clamp((float) request.weight, axis.minValue(), axis.maxValue()));
                variableMatch = weight == request.weight;
            } else if (axis.tag().equals(VariationAxis.ITAL) && axis.maxValue() >= 1
                    && request.slant == FontSlant.ITALIC) slant = FontSlant.ITALIC;
            else if (axis.tag().equals(VariationAxis.SLNT) && request.slant != FontSlant.NORMAL
                    && slant != request.slant) slant = FontSlant.OBLIQUE;
        }
        return distance(request, width, slant, weight, variableMatch);
    }

    private static long rank(FontStyle style, Request request) {
        return distance(request, width(style), style.oblique() ? FontSlant.OBLIQUE
                : style.italic() ? FontSlant.ITALIC : FontSlant.NORMAL, style.weightClass(), false);
    }

    private static long distance(Request request, float width, FontSlant slant, int weight, boolean variableMatch) {
        boolean wrongSide = request.stretch <= 100 ? width > request.stretch : width < request.stretch;
        long distance = Math.round(Math.abs(width - request.stretch) * 100d);
        return (wrongSide ? 1_000_000_000L : 0L) + distance * 40_000L
                + 10_000L * slantRank(slant, request.slant) + 2L * weightRank(weight, request.weight)
                + (variableMatch ? 0L : 1L);
    }

    /// Resolves real variation axes before considering synthetic styling.
    private static FontEntry instance(Loaded loaded, Request request) {
        var face = loaded.face;
        boolean wght = false, ital = false, slnt = false;
        for (var axis : face.variationAxes()) {
            wght |= axis.tag().equals(VariationAxis.WGHT);
            ital |= axis.tag().equals(VariationAxis.ITAL);
            slnt |= axis.tag().equals(VariationAxis.SLNT);
        }
        if (!face.variationAxes().isEmpty()) {
            var settings = new ArrayList<VariationSetting>(3);
            for (var axis : face.variationAxes()) {
                if (axis.tag().equals(VariationAxis.WDTH) && request.stretch != 100)
                    settings.add(VariationSetting.width(Math.clamp(request.stretch, axis.minValue(), axis.maxValue())));
                if (axis.tag().equals(VariationAxis.OPSZ) && request.opticalSize > 0)
                    settings.add(VariationSetting.opticalSize(Math.clamp(request.opticalSize, axis.minValue(), axis.maxValue())));
            }
            if (wght) settings.add(VariationSetting.weight(request.weight));
            boolean italic = ital && (request.slant == FontSlant.ITALIC || !slnt && request.slant == FontSlant.OBLIQUE);
            if (ital) settings.add(new VariationSetting(VariationAxis.ITAL, italic ? 1 : 0));
            if (slnt) settings.add(VariationSetting.slant(!italic && request.slant != FontSlant.NORMAL ? -12 : 0));
            face = face.withVariations(settings);
        }
        boolean bold = request.synthesis.allowsWeight() && !wght && request.weight >= 600
                && face.style().weightClass() <= 500;
        boolean skew = request.synthesis.allowsStyle() && request.slant != FontSlant.NORMAL && !ital && !slnt
                && !face.style().italic() && !face.style().oblique();
        return new FontEntry(loaded.id, face, bold, skew ? 0.21255656f : 0f);
    }

    /// Uses only index data to order last-resort probes. The chain caches both hits and misses.
    private synchronized @Nullable FontEntry discover(Request request, Map<FontResourceId, FontEntry> instances,
                                                       @Unmodifiable List<FontEntry> fixed, int cp, boolean emoji) {
        ensureOpen();
        var order = new HashMap<String, Integer>();
        if (cp >= 0x1800 && cp <= 0x18af || request.locale.getScript().equals("Mong")) {
            order.put(key("Mongolian Baiti"), 0);
            order.put(key("Noto Sans Mongolian"), 1);
        }
        for (String name : generic("system-ui", request.locale)) order.putIfAbsent(key(name), order.size());
        var candidates = new ArrayList<Candidate>();
        for (var c : catalog) if (UnicodeRangeBits.mayCover(c.low, c.high, cp)) candidates.add(c);
        candidates.sort(Comparator.comparingInt((Candidate c) -> c.color == emoji ? 0 : 1)
                .thenComparingInt(c -> order.getOrDefault(key(c.family), order.size()))
                .thenComparingInt(c -> slantRank(c.italic ? FontSlant.ITALIC : FontSlant.NORMAL, request.slant))
                .thenComparingInt(c -> weightRank(c.variable ? request.weight : c.weight, request.weight)));
        for (var c : candidates) {
            @Nullable var loaded = open(c);
            if (loaded != null && loaded.face.glyphId(cp) != 0) {
                return instances.computeIfAbsent(loaded.id, ignored -> instance(loaded, request));
            }
        }
        if (missingGlyphListener != null) {
            // A color probe can follow a monochrome hit even when the catalog omits its range.
            if (emoji) {
                for (var entry : fixed) if (entry.face().glyphId(cp) != 0) return null;
            }
            missingGlyphListener.accept(cp);
        }
        return null;
    }

    /// Number of opened designs, excluding variation instances.
    public synchronized int loadedFaceCount() { return artwork.count(); }

    /// Supplies screen-oriented paths. Synthetic shear is applied at the run baseline during projection.
    public GlyphOutlineResolver outlineResolver() { return artwork; }

    /// Looks up a loaded font face by resource identifier for vector export backends.
    public @Nullable FontFace resolveFace(FontResourceId id) { return artwork.resolve(id); }

    /// Installs an OpenType SVG compiler, or disables SVG artwork when null.
    public void setSVGGlyphRenderer(@Nullable SVGGlyphRenderer renderer) {
        artwork.setSVGGlyphRenderer(renderer);
    }

    /// Supplies baseline-relative COLR, SVG and bitmap display lists.
    public GlyphColorResolver colorResolver() { return artwork; }

    /// Resolves embedded bitmap glyphs.
    public ImageResourceResolver imageResolver() { return artwork::image; }

    /// Routes unrelated ids to the application's existing image resolver.
    public ImageResourceResolver composeImageResolver(@Nullable ImageResourceResolver delegate) {
        if (delegate == null) return imageResolver();
        return id -> {
            @Nullable var image = artwork.image(id);
            return image != null ? image : delegate.resolve(id);
        };
    }

    /// Prevents access after releasing mapped data.
    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Font manager is closed");
    }

    /// Releases all catalog pins, caches and file mappings.
    @Override public synchronized void close() {
        if (closed) return;
        if (tracker != null) {
            for (var id : artwork.ids()) tracker.unpin(ResourceKey.of(id));
            tracker.collectReclaimable();
        }
        artwork.close();
        parsed.clear();
        files.clear();
        web.clear();
        slices.clear();
        catalog.clear();
        families.clear();
        invalidateChains();
        missingGlyphListener = null;
        closed = true;
        if (arena != null) arena.close();
    }

    private static float width(FontStyle style) {
        return switch (style.widthClass()) {
            case 1 -> 50;
            case 2 -> 62.5f;
            case 3 -> 75;
            case 4 -> 87.5f;
            case 6 -> 112.5f;
            case 7 -> 125;
            case 8 -> 150;
            case 9 -> 200;
            default -> 100;
        };
    }
}
