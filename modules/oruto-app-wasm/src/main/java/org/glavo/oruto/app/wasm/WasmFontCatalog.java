package org.glavo.oruto.app.wasm;

import org.glavo.oruto.font.FontCollection;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmFontPolicy;
import org.glavo.oruto.platform.wasm.WasmLocalFonts;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.MemorySegment;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;

/// Browser and application faces shared by startup, layout and the font picker.
@SuppressWarnings("exports")
@NotNullByDefault
public final class WasmFontCatalog {
    /// Limits speculative reads when the system has no recognizable UI font.
    private static final int EXTRA_CANDIDATES = 4;
    /// Ordered application sources. Only the first is a startup fallback.
    private final @Unmodifiable List<Source> bundled;
    /// Resolves a named face within a standalone file or a collection.
    private final BiFunction<String, byte[], FontFace> parse;
    /// Excludes icon fonts from speculative UI selection.
    private final Predicate<String> exclude;

    /// A local handle or an application font URL.
    @NotNullByDefault
    public record Source(String family, String postScriptName, String url, WasmLocalFonts.@Nullable Face local) {
        /// Creates a deferred application source relative to the document.
        public Source(String family, String postScriptName, String url) {
            this(family, postScriptName, url, null);
        }

        /// Reads the file only after selection or a missing glyph request.
        public void load(Consumer<byte[]> ready, Runnable unavailable) {
            if (local != null) local.load(ready, unavailable);
            else WasmResources.fetch(url, ready, _ -> unavailable.run());
        }
    }

    /// Controls which sources may be opened.
    public final WasmFontPolicy policy;
    /// Preferred upright source per normalized family.
    private final Map<String, Source> faces = new LinkedHashMap<>();
    /// All authorized names including duplicate styles, without opening their files.
    private @Unmodifiable List<String> localFamilies = List.of();
    /// Families already read for automatic matching, including unusable candidates.
    private final Set<String> attempted = new HashSet<>();
    /// Successfully registered families.
    private final Set<String> loaded = new HashSet<>();

    /// Opens standard fonts or a matching PostScript face from a collection.
    public WasmFontCatalog(WasmFontPolicy policy, List<Source> applicationFonts) {
        this(policy, applicationFonts, (name, bytes) -> {
            var collection = FontCollection.parse(MemorySegment.ofArray(bytes).asReadOnly());
            for (int i = 0; i < collection.faceCount(); i++) {
                var face = collection.face(i);
                if (collection.faceCount() == 1 || name.equals(face.postScriptName())) return face;
            }
            throw new IllegalArgumentException("Font collection lacks " + name);
        }, _ -> false);
    }

    /// Makes application families discoverable before any bytes are read.
    public WasmFontCatalog(WasmFontPolicy policy, List<Source> applicationFonts,
                           BiFunction<String, byte[], FontFace> parse, Predicate<String> exclude) {
        this.policy = policy;
        this.parse = parse;
        this.exclude = exclude;
        bundled = policy.allowsBundledFonts() ? List.copyOf(applicationFonts) : List.of();
        if (policy.allowsBundledFonts() && bundled.isEmpty()) {
            throw new IllegalArgumentException("An application fallback font is required");
        }
        for (var source : bundled) {
            if (source.local() != null) throw new IllegalArgumentException("Expected an application URL");
            faces.put(key(source.family()), source);
        }
    }

    /// Normalizes a browser or application family name.
    private static String key(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }

    /// Names available for explicit selection without reading font files.
    public @Unmodifiable List<String> bundledFamilies() {
        return bundled.stream().map(Source::family).toList();
    }

    /// Authorized family names, including multiple faces per family.
    public @Unmodifiable List<String> localFamilies() { return localFamilies; }

    /// Marks a family for a single speculative read. Explicit selection may retry.
    public boolean beginAutomaticRead(String family) { return attempted.add(key(family)); }

    /// Whether the application has registered a usable face.
    public boolean isLoaded(String family) { return loaded.contains(key(family)); }

    /// Records successful registration by the application.
    public void markLoaded(String family) { loaded.add(key(family)); }

    /// Enumerates only when permitted. Prompting requires a browser user gesture.
    public void query(boolean prompt, Consumer<Boolean> done) {
        if (!policy.allowsSystemFonts() || !WasmLocalFonts.isSupported()) {
            done.accept(false);
            return;
        }
        WasmLocalFonts.query(prompt, entries -> {
            if (!entries.isEmpty()) install(entries);
            done.accept(!entries.isEmpty());
        });
    }

    /// Adds an authorized snapshot, preferring local designs over packaged names.
    private void install(@Unmodifiable List<WasmLocalFonts.Face> entries) {
        if (!policy.allowsSystemFonts()) throw new IllegalStateException("System fonts disabled");
        localFamilies = entries.stream().map(WasmLocalFonts.Face::family).toList();
        for (var face : entries) {
            String family = face.family().strip();
            var source = new Source(family, face.postScriptName(), "", face);
            faces.merge(key(family), source, (a, b) ->
                    a.local() != null && rank(a.local()) <= rank(face) ? a : b);
        }
    }

    /// Whether a picker can offer to enable system fonts without blocking startup.
    public boolean canRequestAccess() {
        return policy == WasmFontPolicy.SYSTEM_PREFERRED && localFamilies.isEmpty() && WasmLocalFonts.isSupported();
    }

    /// Prefers a regular upright face even when the browser lists bold or italic first.
    private static int rank(WasmLocalFonts.Face face) {
        return switch (face.style().strip().toLowerCase(Locale.ROOT)) {
            case "regular", "normal", "roman" -> 0;
            case "book", "medium", "standard" -> 1;
            default -> face.postScriptName().toLowerCase(Locale.ROOT).endsWith("-regular") ? 0 : 2;
        };
    }

    /// Looks up a system or bundled family by normalized key.
    public @Nullable Source face(String family) {
        return faces.get(key(family));
    }

    /// Tries locale defaults first. Bound the last-resort search on machines with unfamiliar families.
    public void loadPrimary(Locale locale, String required, BiConsumer<String, FontFace> ready, Runnable unavailable) {
        var candidates = new LinkedHashSet<Source>();
        if (!localFamilies.isEmpty()) {
            var defaults = new LinkedHashSet<>(SystemFontCatalog.genericFamilies("system-ui", locale));
            defaults.addAll(List.of("Roboto", "Ubuntu", "Open Sans", "Helvetica", "Tahoma", "Verdana"));
            for (var family : defaults) {
                @Nullable var source = face(family);
                if (source != null && source.local() != null) candidates.add(source);
            }
            int additional = 0;
            for (var entry : faces.entrySet()) {
                var key = entry.getKey();
                if (entry.getValue().local() == null || key.isBlank() || key.replace(" ", "").equals("lastresort")
                        || key.contains("emoji") || exclude.test(key)) continue;
                if (candidates.add(entry.getValue()) && ++additional == EXTRA_CANDIDATES) break;
            }
        }
        if (!bundled.isEmpty()) candidates.add(bundled.getFirst());
        loadNext(candidates.iterator(), required, ready, unavailable);
    }

    /// Opens one file at a time and stops as soon as basic UI labels can be rendered.
    private void loadNext(Iterator<Source> candidates, String required, BiConsumer<String, FontFace> ready, Runnable unavailable) {
        if (!candidates.hasNext()) {
            unavailable.run();
            return;
        }
        var source = candidates.next();
        String key = key(source.family());
        attempted.add(key);
        Runnable next = () -> loadNext(candidates, required, ready, unavailable);
        source.load(bytes -> {
            FontFace face;
            boolean readable;
            try {
                face = parse.apply(source.postScriptName(), bytes);
                readable = required.codePoints().allMatch(cp -> face.glyphId(cp) != 0);
            } catch (RuntimeException _) {
                next.run();
                return;
            }
            if (!readable) {
                next.run();
                return;
            }
            loaded.add(key);
            ready.accept(source.family().strip(), face);
        }, next);
    }
}
